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

import base64
import gzip
import io
import os
import subprocess
import tarfile

import pytest

from autoscaler.instance import aws
from autoscaler.instance.aws import AwsProvider


class FakeEc2:

    def __init__(self, images=None, describe_images_error=None):
        self.images = images if images is not None else [{'RootDeviceName': '/dev/xvda'}]
        self.describe_images_error = describe_images_error
        self.run_instances_kwargs = None

    def describe_images(self, ImageIds):
        if self.describe_images_error:
            raise self.describe_images_error
        return {'Images': self.images}

    def run_instances(self, **kwargs):
        self.run_instances_kwargs = kwargs
        return {'Instances': [{'InstanceId': 'i-1', 'PrivateIpAddress': '10.0.0.30'}]}

    def describe_instance_status(self, InstanceIds):
        return {'InstanceStatuses': [{'InstanceState': {'Code': 16}}]}


@pytest.fixture
def provider_factory(configuration, monkeypatch):
    monkeypatch.setattr('time.sleep', lambda seconds: None)

    def _factory(ec2):
        monkeypatch.setattr(aws.boto3, 'client', lambda *args, **kwargs: ec2)
        return AwsProvider(configuration)
    return _factory


def _user_data_texts(user_data):
    """
    Returns the texts in the user data: the wrapping script and the scripts packed into it.
    """
    texts = [user_data]
    for chunk in user_data.split():
        try:
            raw = base64.b64decode(chunk, validate=True)
        except Exception:
            continue
        for unpack in (lambda data: gzip.decompress(data), lambda data: data):
            try:
                with tarfile.open(fileobj=io.BytesIO(unpack(raw))) as archive:
                    for member in archive.getmembers():
                        texts.append(archive.extractfile(member).read().decode())
                break
            except Exception:
                continue
    return '\n'.join(texts)


def test_root_volume_uses_the_image_root_device_name(provider_factory):
    ec2 = FakeEc2(images=[{'RootDeviceName': '/dev/xvda'}])
    provider_factory(ec2).launch_instance()
    assert ec2.run_instances_kwargs['BlockDeviceMappings'] == [{'DeviceName': '/dev/xvda',
                                                                 'Ebs': {'VolumeSize': 100}}]


@pytest.mark.parametrize('ec2', [FakeEc2(images=[]), FakeEc2(describe_images_error=RuntimeError('denied'))])
def test_root_volume_falls_back_to_sda1(provider_factory, ec2):
    provider_factory(ec2).launch_instance()
    assert ec2.run_instances_kwargs['BlockDeviceMappings'][0]['DeviceName'] == '/dev/sda1'


def test_user_data_gets_labels_taints_and_mount_point(provider_factory):
    ec2 = FakeEc2()
    provider_factory(ec2).launch_instance()
    user_data = _user_data_texts(ec2.run_instances_kwargs['UserData'])
    assert 'export KUBE_LABELS="my-app/app=true,cloud-pipeline/persistence=transient"' in user_data
    assert 'export KUBE_TAINTS="my-app/app=true:NoSchedule"' in user_data
    assert 'export AWS_FS_URL="10.0.0.20@tcp:/fsname"' in user_data
    assert 'export FS_MOUNT_POINT="/opt"' in user_data
    assert 'GLOBAL_DISTRIBUTION_URL="https://cloud-pipeline-oss-builds.s3.us-east-1.amazonaws.com/"' in user_data
    assert '@' + 'KUBE_TAINTS@' not in user_data


def test_instance_profile_is_set_if_configured(provider_factory):
    ec2 = FakeEc2()
    provider_factory(ec2).launch_instance()
    assert ec2.run_instances_kwargs['IamInstanceProfile'] == {
        'Arn': 'arn:aws:iam::000000000000:instance-profile/role'}


def test_instance_profile_is_omitted_if_not_configured(configuration_factory, monkeypatch):
    monkeypatch.setattr('time.sleep', lambda seconds: None)
    ec2 = FakeEc2()
    monkeypatch.setattr(aws.boto3, 'client', lambda *args, **kwargs: ec2)
    AwsProvider(configuration_factory(remove=['instance.instance_role'])).launch_instance()
    assert 'IamInstanceProfile' not in ec2.run_instances_kwargs


def test_installer_beside_the_init_script_is_packed(configuration_factory, monkeypatch, tmp_path):
    monkeypatch.setattr('time.sleep', lambda seconds: None)
    init_script = tmp_path / 'init_multicloud.sh'
    init_script.write_text('echo "init @KUBE_IP@"\n')
    (tmp_path / 'init_multicloud_install_docker.sh').write_text('echo "installer"\n')
    (tmp_path / 'other.sh').write_text('echo "not packed"\n')
    ec2 = FakeEc2()
    monkeypatch.setattr(aws.boto3, 'client', lambda *args, **kwargs: ec2)
    AwsProvider(configuration_factory(update={'instance.instance_init_script': str(init_script)})).launch_instance()
    user_data = _user_data_texts(ec2.run_instances_kwargs['UserData'])
    assert 'echo "init 10.0.0.10"' in user_data
    assert 'echo "installer"' in user_data
    assert 'not packed' not in user_data


def test_init_script_without_installer_is_packed_alone(provider_factory):
    ec2 = FakeEc2()
    provider_factory(ec2).launch_instance()
    assert 'echo "installer"' not in _user_data_texts(ec2.run_instances_kwargs['UserData'])


CERT = '-----BEGIN CERTIFICATE-----\nMIIB\n-----END CERTIFICATE-----\n'
CERT_BEGIN_LINE = '-----BEGIN CERTIFICATE-----\n'


def _unpack_user_data(user_data, directory):
    """
    Unpacks the user data as its wrapping script does on the instance: base64 -d | tar -xzf -.
    """
    payload = user_data.split('<< EOF\n', 1)[1].split('\nEOF\n', 1)[0]
    subprocess.run(['tar', '-xzf', '-', '-C', str(directory)], input=base64.b64decode(payload), check=True)


def test_well_known_hosts_and_registry_certs_are_packed_as_files(configuration_factory, monkeypatch, tmp_path):
    monkeypatch.setattr('time.sleep', lambda seconds: None)
    cert_path = tmp_path / 'registry.crt'
    cert_path.write_text(CERT)
    configuration = configuration_factory(update={
        'node.well_known_hosts': [{'host': 'registry.example.com', 'ip': '10.0.0.5'},
                                  {'host': 'api.example.com', 'ip': '10.0.0.6'}],
        'node.docker_registry_certs': {'registry.example.com:443': str(cert_path)}})
    ec2 = FakeEc2()
    monkeypatch.setattr(aws.boto3, 'client', lambda *args, **kwargs: ec2)
    AwsProvider(configuration).launch_instance()
    unpacked = tmp_path / 'unpacked'
    unpacked.mkdir()
    _unpack_user_data(ec2.run_instances_kwargs['UserData'], unpacked)
    assert (unpacked / 'well_known_hosts').read_text() == '10.0.0.5 registry.example.com\n10.0.0.6 api.example.com\n'
    assert (unpacked / 'docker-certs' / 'registry.example.com:443' / 'ca.crt').read_text() == CERT
    assert (unpacked / 'init.sh').exists()


def test_nothing_is_packed_without_hosts_and_certs(provider_factory, tmp_path):
    ec2 = FakeEc2()
    provider_factory(ec2).launch_instance()
    unpacked = tmp_path / 'unpacked'
    unpacked.mkdir()
    _unpack_user_data(ec2.run_instances_kwargs['UserData'], unpacked)
    assert sorted(path.name for path in unpacked.iterdir()) == ['init.sh']


def test_a_file_which_is_not_a_certificate_raises(configuration_factory, monkeypatch, tmp_path):
    monkeypatch.setattr('time.sleep', lambda seconds: None)
    not_cert = tmp_path / 'registry.crt'
    not_cert.write_text('echo "not a certificate"\n')
    configuration = configuration_factory(update={'node.docker_registry_certs': {'registry.example.com': str(not_cert)}})
    ec2 = FakeEc2()
    monkeypatch.setattr(aws.boto3, 'client', lambda *args, **kwargs: ec2)
    with pytest.raises(aws.InvalidDockerRegistryCertificateError):
        AwsProvider(configuration).launch_instance()
    assert ec2.run_instances_kwargs is None


@pytest.mark.parametrize('parameter, value', [
    ('node.kube_token', 'abc"; reboot; "'),
    ('node.kube_ip', '10.0.0.10$(id)'),
    ('node.aws_fs_url', '10.0.0.20@tcp:/fs`id`'),
    ('node.http_proxy', 'http://proxy:3128\nreboot'),
    ('node.no_proxy', 'localhost\\'),
])
def test_unsafe_init_script_values_are_refused(configuration_factory, monkeypatch, parameter, value):
    monkeypatch.setattr('time.sleep', lambda seconds: None)
    ec2 = FakeEc2()
    monkeypatch.setattr(aws.boto3, 'client', lambda *args, **kwargs: ec2)
    with pytest.raises(aws.UnsafeInitScriptValueError):
        AwsProvider(configuration_factory(update={parameter: value})).launch_instance()
    assert ec2.run_instances_kwargs is None


def test_unsafe_label_is_refused(configuration_factory, monkeypatch):
    monkeypatch.setattr('time.sleep', lambda seconds: None)
    ec2 = FakeEc2()
    monkeypatch.setattr(aws.boto3, 'client', lambda *args, **kwargs: ec2)
    with pytest.raises(aws.UnsafeInitScriptValueError):
        AwsProvider(configuration_factory(update={'target.labels': {'my-app/app': 'x"$(id)"'}})).launch_instance()
    assert ec2.run_instances_kwargs is None


def test_user_data_beyond_the_cloud_limit_is_refused(configuration_factory, monkeypatch, tmp_path):
    monkeypatch.setattr('time.sleep', lambda seconds: None)
    certs = {}
    for i in range(12):
        # Random bytes do not compress, as real certificates hardly do
        cert_path = tmp_path / f'registry{i}.crt'
        cert_path.write_text(CERT_BEGIN_LINE + base64.b64encode(os.urandom(1500)).decode() + '\n')
        certs[f'registry{i}.example.com'] = str(cert_path)
    ec2 = FakeEc2()
    monkeypatch.setattr(aws.boto3, 'client', lambda *args, **kwargs: ec2)
    with pytest.raises(aws.UserDataTooLargeError):
        AwsProvider(configuration_factory(update={'node.docker_registry_certs': certs})).launch_instance()
    assert ec2.run_instances_kwargs is None


def test_user_data_with_the_installer_and_a_few_certificates_fits(configuration_factory, monkeypatch, tmp_path):
    monkeypatch.setattr('time.sleep', lambda seconds: None)
    installer = os.path.join(os.path.dirname(__file__), '..', '..', '..', '..', 'scripts', 'autoscaling',
                             'init_multicloud_install_docker.sh')
    init_dir = tmp_path / 'init'
    init_dir.mkdir()
    init_script = os.path.join(os.path.dirname(__file__), '..', 'init_multicloud.sh')
    (init_dir / 'init_multicloud.sh').write_text(open(init_script).read())
    (init_dir / 'init_multicloud_install_docker.sh').write_text(open(installer).read())
    certs = {}
    for i in range(3):
        cert_path = tmp_path / f'registry{i}.crt'
        cert_path.write_text(CERT_BEGIN_LINE + base64.b64encode(os.urandom(1300)).decode() + '\n')
        certs[f'registry{i}.example.com:443'] = str(cert_path)
    ec2 = FakeEc2()
    monkeypatch.setattr(aws.boto3, 'client', lambda *args, **kwargs: ec2)
    AwsProvider(configuration_factory(update={'instance.instance_init_script': str(init_dir / 'init_multicloud.sh'),
                                              'node.docker_registry_certs': certs})).launch_instance()
    assert len(ec2.run_instances_kwargs['UserData'].encode()) <= aws.USER_DATA_MAX_SIZE
