# Copyright 2017-2026 EPAM Systems, Inc. (https://www.epam.com/)
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#    http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.


import time

import boto3
import collections
import logging
import os
from botocore.config import Config

from autoscaler.exception import ForbiddenInstanceTerminationError
from autoscaler.instance.provider import InstanceProvider, pack_script_contents
from autoscaler.config import AutoscalingConfiguration
from autoscaler.model import Persistence, Instance


class InstanceScaleUpTimeoutError(RuntimeError):
    pass


class InvalidDockerRegistryCertificateError(RuntimeError):
    pass


class UnsafeInitScriptValueError(RuntimeError):
    pass


class UserDataTooLargeError(RuntimeError):
    pass


# The characters which end or expand inside a double-quoted shell string, or start a new line
UNSAFE_INIT_SCRIPT_CHARS = ['"', '$', '`', '\\', '\n', '\r']
# The cloud's limit of the instance user data, before its base64 encoding
USER_DATA_MAX_SIZE = 16 * 1024


# The platform's docker and kubernetes installer, which the init script runs on an image without them
EMBEDDED_SCRIPTS = ['init_multicloud_install_docker.sh']
WELL_KNOWN_HOSTS_FILE = 'well_known_hosts'
DOCKER_CERTS_DIR = 'docker-certs'
CERTIFICATE_BEGIN = '-----BEGIN CERTIFICATE-----'


class AwsProvider(InstanceProvider):

    def __init__(self, configuration):
        self._configuration: AutoscalingConfiguration = configuration
        os.environ['AWS_DEFAULT_REGION'] = self._configuration.instance.region
        self._ec2 = boto3.client('ec2', config=Config(retries={'max_attempts': self._configuration.misc.boto3_retry_count}))
        self._RUNNING = 16
        self._DEFAULT_ROOT_DEVICE_NAME = '/dev/sda1'
        self._PENDING = 0

    def launch_instance(self):
        logging.info('Launching instance...')
        with open(self._configuration.instance.init_script, 'r') as init_script_file:
            user_data_script = init_script_file.read()
            kube_labels = dict(self._configuration.target.labels)
            kube_labels.update(self._configuration.target.transient_labels)
            kube_labels_string = ','.join(f'{k}={v}' for k, v in kube_labels.items())
            kube_taints_string = ','.join(self._configuration.target.taints)
            self._check_init_script_values(kube_labels_string, kube_taints_string)
            user_data_script = user_data_script.replace('@KUBE_IP@', self._configuration.node.kube_ip) \
                                               .replace('@KUBE_PORT@', self._configuration.node.kube_port) \
                                               .replace('@KUBE_TOKEN@', self._configuration.node.kube_token) \
                                               .replace('@KUBE_DNS_IP@', self._configuration.node.kube_dns_ip) \
                                               .replace('@KUBE_LABELS@', kube_labels_string) \
                                               .replace('@KUBE_TAINTS@', kube_taints_string) \
                                               .replace('@AWS_FS_URL@', self._configuration.node.aws_fs_url) \
                                               .replace('@FS_MOUNT_POINT@', self._configuration.node.fs_mount_point) \
                                               .replace('@GLOBAL_DISTRIBUTION_URL@',
                                                        self._configuration.node.global_distribution_url) \
                                               .replace('@HTTP_PROXY@', self._configuration.node.http_proxy) \
                                               .replace('@HTTPS_PROXY@', self._configuration.node.https_proxy) \
                                               .replace('@NO_PROXY@', self._configuration.node.no_proxy)
            embedded_files = self._get_embedded_scripts()
            embedded_files.update(self._get_node_files())
            compressed_user_data_script = pack_script_contents(user_data_script, embedded_scripts=embedded_files)
            if len(compressed_user_data_script.encode('utf-8')) > USER_DATA_MAX_SIZE:
                raise UserDataTooLargeError(len(compressed_user_data_script.encode('utf-8')), USER_DATA_MAX_SIZE)
        raw_tags = self._merge_dicts({'Name': self._configuration.instance.name},
                                     self._configuration.target.tags,
                                     self._configuration.target.transient_tags)
        tags = [{'Key': key, 'Value': value} for key, value in raw_tags.items()]
        optional_kwargs = {}
        if self._configuration.instance.role:
            optional_kwargs['IamInstanceProfile'] = {'Arn': self._configuration.instance.role}
        response = self._ec2.run_instances(
            ImageId=self._configuration.instance.image,
            MinCount=1,
            MaxCount=1,
            KeyName=self._configuration.instance.sshkey,
            InstanceType=self._configuration.instance.type,
            UserData=compressed_user_data_script,
            BlockDeviceMappings=[{
                'DeviceName': self._get_root_device_name(),
                'Ebs': {'VolumeSize': self._configuration.instance.disk}
            }],
            TagSpecifications=[{
                'ResourceType': 'instance',
                'Tags': tags
            }],
            MetadataOptions={
                'HttpTokens': 'optional',
                'HttpPutResponseHopLimit': 2,
                'HttpEndpoint': 'enabled'
            },
            SubnetId=self._configuration.instance.subnet,
            SecurityGroupIds=self._configuration.instance.security_groups,
            **optional_kwargs
        )
        instances = response.get('Instances')
        instance_id = instances[0].get('InstanceId')
        instance_ip = instances[0].get('PrivateIpAddress')
        logging.info('Instance %s (%s) has been launched.', instance_id, instance_ip)

        logging.info('Initializing instance %s (%s)...', instance_id, instance_ip)
        try:
            timeout = self._configuration.timeout.scale_up_instance_timeout
            while timeout > 0:
                time.sleep(self._configuration.timeout.scale_up_instance_delay)
                timeout -= self._configuration.timeout.scale_up_instance_delay
                status_code = self._get_current_status(instance_id)
                if status_code == self._RUNNING:
                    break
            if timeout <= 0:
                logging.warning('Instance %s is not running after %s seconds.',
                                instance_id, self._configuration.timeout.scale_up_instance_timeout)
                raise InstanceScaleUpTimeoutError(instance_id)
            logging.info('Instance %s (%s) has been initialized.', instance_id, instance_ip)
            return instance_id, instance_ip
        except Exception:
            logging.warning('Instance %s (%s) initialization has failed. It will be terminated.',
                            instance_id, instance_ip)
            self.terminate_instance(Instance(name=instance_id, persistence=Persistence.TRANSIENT))
            raise

    def _get_embedded_scripts(self):
        """
        Returns the scripts which are packed beside the init script: the ones of its directory
        which are named in EMBEDDED_SCRIPTS, if they are there.
        """
        init_script_dir = os.path.dirname(os.path.abspath(self._configuration.instance.init_script))
        embedded_scripts = {}
        for name in EMBEDDED_SCRIPTS:
            path = os.path.join(init_script_dir, name)
            if os.path.isfile(path):
                with open(path, 'r') as script_file:
                    embedded_scripts[name] = script_file.read()
        return embedded_scripts

    def _check_init_script_values(self, *extra_values):
        """
        Checks the values which are pasted into the init script, as "@NAME@" placeholders in double quotes:
        none of them can end the quotes or expand there, so none runs as a command on the instance.
        """
        node = self._configuration.node
        values = {'node.kube_ip': node.kube_ip, 'node.kube_port': node.kube_port,
                  'node.kube_token': node.kube_token, 'node.kube_dns_ip': node.kube_dns_ip,
                  'node.aws_fs_url': node.aws_fs_url, 'node.fs_mount_point': node.fs_mount_point,
                  'node.global_distribution_url': node.global_distribution_url,
                  'node.http_proxy': node.http_proxy, 'node.https_proxy': node.https_proxy,
                  'node.no_proxy': node.no_proxy}
        values.update({f'target.labels/taints[{i}]': value for i, value in enumerate(extra_values)})
        for name, value in values.items():
            if any(char in str(value) for char in UNSAFE_INIT_SCRIPT_CHARS):
                raise UnsafeInitScriptValueError(name)

    def _get_node_files(self):
        """
        Returns the files which are packed beside the init script for the node's configuration:
        well_known_hosts (the lines the init script appends to /etc/hosts) and
        docker-certs/<registry>/ca.crt (the files it copies to /etc/docker/certs.d).
        They are files rather than commands, so no configuration value runs as a shell command.
        """
        files = {}
        hosts = self._configuration.node.well_known_hosts
        if hosts:
            files[WELL_KNOWN_HOSTS_FILE] = ''.join(f'{host["ip"]} {host["host"]}\n' for host in hosts)
        for registry, cert_path in self._configuration.node.docker_registry_certs.items():
            with open(cert_path, 'r') as cert_file:
                cert = cert_file.read()
            if CERTIFICATE_BEGIN not in cert:
                raise InvalidDockerRegistryCertificateError(registry, cert_path)
            files[f'{DOCKER_CERTS_DIR}/{registry}/ca.crt'] = cert
        return files

    def _get_root_device_name(self):
        """
        Returns the root device name of the instance image.

        The root volume size can be changed only with the image's own root device name:
        /dev/xvda on Amazon Linux 2 and 2023, /dev/sda1 on many others.
        A mapping of another name attaches one more volume instead.
        """
        image_id = self._configuration.instance.image
        try:
            images = self._ec2.describe_images(ImageIds=[image_id]).get('Images') or [{}]
            root_device_name = images[0].get('RootDeviceName')
        except Exception:
            logging.exception('Root device name of image %s cannot be resolved.', image_id)
            root_device_name = None
        if not root_device_name:
            logging.warning('Root device name of image %s is unknown. %s is used.',
                            image_id, self._DEFAULT_ROOT_DEVICE_NAME)
            return self._DEFAULT_ROOT_DEVICE_NAME
        return root_device_name

    def _get_current_status(self, instance_id):
        try:
            response = self._ec2.describe_instance_status(InstanceIds=[instance_id])
            statuses = response.get('InstanceStatuses') or [{}]
            return statuses[0].get('InstanceState', {}).get('Code')
        except Exception as e:
            if 'does not exist' in str(e):
                logging.info('Get status request for instance %s returned error %s.' % (instance_id, e))
                return -1
            else:
                raise e

    def terminate_instance(self, instance):
        instance_id = instance.name
        logging.info('Terminating instance %s...', instance_id)
        if instance_id in self._configuration.target.forbidden_instances:
            logging.warning('Instance %s is forbidden to be terminated.', instance_id)
            raise ForbiddenInstanceTerminationError(instance_id)
        self._ec2.terminate_instances(InstanceIds=[instance_id])
        logging.info('Terminated instance %s.', instance_id)

    def get_instances(self):
        raw_tags = self._merge_multidicts(self._configuration.target.tags)
        filters = [{'Name': 'tag:' + key, 'Values': values} for key, values in raw_tags.items()]
        filters.append({'Name': 'instance-state-name', 'Values': ['pending', 'running']})
        response = self._ec2.describe_instances(Filters=filters)
        reservations = response.get('Reservations', [])
        for reservation in reservations:
            instances = reservation.get('Instances', [])
            for instance in instances:
                instance_id = instance.get('InstanceId')
                tags = instance.get('Tags', [])
                persistence = Persistence.PERSISTENT
                for tag in tags:
                    key = tag.get('Key', '')
                    value = tag.get('Value', '')
                    if self._configuration.target.transient_tags.get(key, '') == value:
                        persistence = Persistence.TRANSIENT
                        break
                yield Instance(instance_id, persistence)

    def _merge_dicts(self, *dicts):
        merged = {}
        for batch in dicts:
            merged.update(batch)
        return merged

    def _merge_multidicts(self, *dicts):
        merged = collections.defaultdict(list)
        for batch in dicts:
            for key, value in batch.items():
                merged[key].append(value)
        return merged
