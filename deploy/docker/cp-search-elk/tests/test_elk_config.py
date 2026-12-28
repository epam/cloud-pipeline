# Copyright 2026 EPAM Systems, Inc. (https://www.epam.com/)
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

# Tests of elk-config.sh, the configuration steps of the cp-search-elk init.sh (issue #5225): the keystore
# step keeps ES_JAVA_OPTS, the heap options are taken out of ES_JAVA_OPTS, and elasticsearch.yml gets the
# CPUs of the container as processors. Each test sources elk-config.sh in bash, with nproc, the keystore tool
# and get-aws-profile.sh stubbed. Run with `python3 -m unittest discover -s .` (or under pytest) from inside
# deploy/docker/cp-search-elk/tests.

import os
import shutil
import stat
import subprocess
import tempfile
import unittest

THIS_DIR = os.path.dirname(os.path.abspath(__file__))
ELK_CONFIG = os.path.join(os.path.dirname(THIS_DIR), 'elk-config.sh')
INIT_SH = os.path.join(os.path.dirname(THIS_DIR), 'init.sh')

EXAMPLE_JAVA_OPTS = ('-Xms40g -Xmx40g -XX:+UseConcMarkSweepGC -XX:CMSInitiatingOccupancyFraction=75 '
                       '-Dhttp.nonProxyHosts="example.com|*.example.com|localhost"')


class ElkConfigTest(unittest.TestCase):

    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        self.bin = os.path.join(self.tmp, 'bin')
        os.mkdir(self.bin)
        self.cgroup = os.path.join(self.tmp, 'cgroup')
        os.mkdir(self.cgroup)
        self.nproc(8)
        self._script('get-aws-profile.sh', 'case "$1" in --key) echo AKIA-KEY ;; --secret) echo SECRET ;; esac\n')
        # The keystore stub records the ES_JAVA_OPTS it ran with, and the secret it read
        self.keystore_log = os.path.join(self.tmp, 'keystore.log')
        self._script('elasticsearch-keystore',
                     'echo "$2 opts=[$ES_JAVA_OPTS] value=[$(cat)]" >> "%s"\n' % self.keystore_log)

    def tearDown(self):
        shutil.rmtree(self.tmp)

    def _script(self, name, body):
        path = os.path.join(self.bin, name)
        with open(path, 'w') as script:
            script.write('#!/bin/bash\n' + body)
        os.chmod(path, os.stat(path).st_mode | stat.S_IXUSR | stat.S_IXGRP | stat.S_IXOTH)

    def nproc(self, count):
        self._script('nproc', 'echo %d\n' % count)

    def cgroup_file(self, name, content):
        path = os.path.join(self.cgroup, name)
        if not os.path.isdir(os.path.dirname(path)):
            os.makedirs(os.path.dirname(path))
        with open(path, 'w') as cgroup_file:
            cgroup_file.write(content + '\n')

    def bash(self, commands, env=None):
        """Sources elk-config.sh and runs the commands, in the temporary directory, with a clean environment."""
        environment = {
            'PATH': self.bin + os.pathsep + '/usr/bin' + os.pathsep + '/bin',
            'ELK_CGROUP_ROOT': self.cgroup,
            'ELK_KEYSTORE_BIN': os.path.join(self.bin, 'elasticsearch-keystore'),
        }
        environment.update(env or {})
        result = subprocess.run(['bash', '-c', 'source "%s"\n%s' % (ELK_CONFIG, commands)],
                                cwd=self.tmp, env=environment, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                                universal_newlines=True)
        self.assertEqual(0, result.returncode, result.stderr)
        return result.stdout

    def read_keystore_log(self):
        with open(self.keystore_log) as log:
            return log.read().splitlines()

    # The keystore step

    def test_aws_keystore_step_keeps_es_java_opts(self):
        out = self.bash('elk_add_keystore_secrets\necho "after=[$ES_JAVA_OPTS]"',
                        env={'CP_CLOUD_PLATFORM': 'aws', 'ES_JAVA_OPTS': '-XX:ActiveProcessorCount=8'})
        self.assertEqual('after=[-XX:ActiveProcessorCount=8]\n', out)
        self.assertEqual(['s3.client.default.access_key opts=[] value=[AKIA-KEY]',
                          's3.client.default.secret_key opts=[] value=[SECRET]'], self.read_keystore_log())

    def test_gcp_keystore_step_keeps_es_java_opts(self):
        out = self.bash('elk_add_keystore_secrets\necho "after=[$ES_JAVA_OPTS]"',
                        env={'CP_CLOUD_PLATFORM': 'gcp', 'ES_JAVA_OPTS': '-XX:+UseG1GC',
                             'CP_CLOUD_CREDENTIALS_LOCATION': '/root/.cloud/gcp.json'})
        self.assertEqual('after=[-XX:+UseG1GC]\n', out)
        self.assertEqual(['gcs.client.default.credentials_file opts=[] value=[/root/.cloud/gcp.json]'],
                         self.read_keystore_log())

    def test_azure_keystore_step_keeps_es_java_opts(self):
        out = self.bash('elk_add_keystore_secrets\necho "after=[$ES_JAVA_OPTS]"',
                        env={'CP_CLOUD_PLATFORM': 'az', 'ES_JAVA_OPTS': '-XX:+UseG1GC',
                             'CP_AZURE_STORAGE_ACCOUNT': 'account', 'CP_AZURE_STORAGE_KEY': 'key'})
        self.assertEqual('after=[-XX:+UseG1GC]\n', out)
        self.assertEqual(['azure.client.default.account opts=[] value=[account]',
                          'azure.client.default.key opts=[] value=[key]'], self.read_keystore_log())

    def test_no_cloud_platform_adds_no_secrets(self):
        self.bash('elk_add_keystore_secrets', env={'ES_JAVA_OPTS': '-XX:+UseG1GC'})
        self.assertFalse(os.path.exists(self.keystore_log))

    def test_init_sh_source_calls_the_keystore_step_of_elk_config(self):
        with open(INIT_SH) as init_sh:
            script = init_sh.read()
        self.assertIn('elk_add_keystore_secrets', script)
        self.assertNotIn('ES_JAVA_OPTS="";', script)

    # The heap options of ES_JAVA_OPTS

    def test_heap_options_are_removed(self):
        out = self.bash('elk_java_opts_without_heap "$ES_JAVA_OPTS"', env={'ES_JAVA_OPTS': EXAMPLE_JAVA_OPTS})
        self.assertEqual('-XX:+UseConcMarkSweepGC -XX:CMSInitiatingOccupancyFraction=75 '
                         '-Dhttp.nonProxyHosts="example.com|*.example.com|localhost"\n', out)

    def test_options_are_not_glob_expanded(self):
        # A file in the working directory of bash that the option, as a glob, would expand to
        open(os.path.join(self.tmp, '-Dhosts=GLOBBED'), 'w').close()
        out = self.bash('elk_java_opts_without_heap "$ES_JAVA_OPTS"\nelk_java_opts_have_heap "$ES_JAVA_OPTS"',
                        env={'ES_JAVA_OPTS': '-Dhosts=* -Xmx1g'})
        self.assertEqual('-Dhosts=*\n', out)

    def test_options_without_heap_are_kept(self):
        out = self.bash('elk_java_opts_without_heap "$ES_JAVA_OPTS"', env={'ES_JAVA_OPTS': '-XX:+UseG1GC -Xss1m'})
        self.assertEqual('-XX:+UseG1GC -Xss1m\n', out)

    def test_empty_options(self):
        self.assertEqual('\n', self.bash('elk_java_opts_without_heap ""'))

    def test_options_on_several_lines(self):
        # e.g. a YAML block value of ES_JAVA_OPTS: bin/elasticsearch splits it at the newlines as well
        out = self.bash('elk_java_opts_without_heap "$ES_JAVA_OPTS"',
                        env={'ES_JAVA_OPTS': '-Xmx4g\n-XX:+UseG1GC\n  -Xms4g -Xss1m\n'})
        self.assertEqual('-XX:+UseG1GC -Xss1m\n', out)

    def test_have_heap(self):
        out = self.bash('for o in "-Xms4g -XX:+UseG1GC" "-XX:+UseG1GC -Xmx4g" "-XX:+UseG1GC" "-Xss1m" "" \\\n'
                        '         $\'-XX:+UseG1GC\\n-Xmx40g\'; do\n'
                        '  elk_java_opts_have_heap "$o" && echo yes || echo no\n'
                        'done')
        self.assertEqual(['yes', 'yes', 'no', 'no', 'no', 'yes'], out.splitlines())

    # The processors of the JVM

    def test_jvm_gets_the_processors(self):
        out = self.bash('elk_java_opts_with_processors "$ES_JAVA_OPTS" 8', env={'ES_JAVA_OPTS': '-XX:+UseG1GC'})
        self.assertEqual('-XX:+UseG1GC -XX:ActiveProcessorCount=8\n', out)

    def test_jvm_gets_the_processors_without_other_options(self):
        self.assertEqual('-XX:ActiveProcessorCount=4\n', self.bash('elk_java_opts_with_processors "" 4'))

    def test_jvm_processors_of_es_java_opts_win(self):
        out = self.bash('elk_java_opts_with_processors "$ES_JAVA_OPTS" 8',
                        env={'ES_JAVA_OPTS': '-XX:ActiveProcessorCount=2 -XX:+UseG1GC'})
        self.assertEqual('-XX:ActiveProcessorCount=2 -XX:+UseG1GC\n', out)

    def test_jvm_options_unchanged_without_processors(self):
        out = self.bash('elk_java_opts_with_processors "$ES_JAVA_OPTS" ""', env={'ES_JAVA_OPTS': '-XX:+UseG1GC'})
        self.assertEqual('-XX:+UseG1GC\n', out)

    # The processors

    def test_processors_are_the_cpus_without_a_cgroup_limit(self):
        self.nproc(8)
        self.assertEqual('8\n', self.bash('elk_processors'))

    def test_processors_are_the_cgroup_v2_quota(self):
        self.cgroup_file('cpu.max', '250000 100000')
        self.assertEqual('3\n', self.bash('elk_processors'))

    def test_cgroup_v2_without_a_quota_uses_the_cpus(self):
        self.cgroup_file('cpu.max', 'max 100000')
        self.nproc(16)
        self.assertEqual('16\n', self.bash('elk_processors'))

    def test_processors_are_the_cgroup_v1_quota(self):
        self.cgroup_file('cpu/cpu.cfs_quota_us', '200000')
        self.cgroup_file('cpu/cpu.cfs_period_us', '100000')
        self.assertEqual('2\n', self.bash('elk_processors'))

    def test_cgroup_v1_without_a_quota_uses_the_cpus(self):
        self.cgroup_file('cpu/cpu.cfs_quota_us', '-1')
        self.cgroup_file('cpu/cpu.cfs_period_us', '100000')
        self.nproc(4)
        self.assertEqual('4\n', self.bash('elk_processors'))

    def test_a_quota_below_one_cpu_is_one_processor(self):
        self.cgroup_file('cpu.max', '50000 100000')
        self.assertEqual('1\n', self.bash('elk_processors'))

    def test_processors_setting_wins(self):
        self.cgroup_file('cpu.max', '250000 100000')
        self.assertEqual('6\n', self.bash('elk_processors', env={'CP_SEARCH_ELK_PROCESSORS': '6'}))

    def test_processors_env_of_the_entrypoint_writes_nothing(self):
        self.assertEqual('', self.bash('elk_processors', env={'processors': '8', 'CP_SEARCH_ELK_PROCESSORS': '6'}))

    def test_processors_follow_the_active_processor_count_of_es_java_opts(self):
        self.nproc(8)
        out = self.bash('elk_processors',
                        env={'ES_JAVA_OPTS': '-XX:ActiveProcessorCount=2 -XX:+UseG1GC -XX:ActiveProcessorCount=3'})
        self.assertEqual('3\n', out)

    def test_invalid_processors_setting_is_skipped(self):
        self.nproc(8)
        for value in ('2.5', '4c', '0', '-1'):
            out = self.bash('elk_processors 2>/dev/null', env={'CP_SEARCH_ELK_PROCESSORS': value})
            self.assertEqual('8\n', out, value)
        result = subprocess.run(['bash', '-c', 'source "%s"\nelk_processors >/dev/null' % ELK_CONFIG],
                                env={'PATH': self.bin + os.pathsep + '/usr/bin:/bin', 'ELK_CGROUP_ROOT': self.cgroup,
                                     'CP_SEARCH_ELK_PROCESSORS': '4c'},
                                stdout=subprocess.PIPE, stderr=subprocess.PIPE, universal_newlines=True)
        self.assertIn('Ignoring CP_SEARCH_ELK_PROCESSORS=4c', result.stderr)

    def test_invalid_active_processor_count_is_skipped(self):
        self.nproc(8)
        for value in ('-1', '0', 'x'):
            out = self.bash('elk_processors', env={'ES_JAVA_OPTS': '-XX:ActiveProcessorCount=%s' % value})
            self.assertEqual('8\n', out, value)

    def test_jvm_options_unchanged_with_invalid_processors(self):
        for value in ('abc', '0', '-1', '2.5'):
            out = self.bash('elk_java_opts_with_processors "$ES_JAVA_OPTS" "%s"' % value,
                            env={'ES_JAVA_OPTS': '-XX:+UseG1GC'})
            self.assertEqual('-XX:+UseG1GC\n', out, value)

    def test_processors_setting_wins_over_the_active_processor_count(self):
        out = self.bash('elk_processors',
                        env={'ES_JAVA_OPTS': '-XX:ActiveProcessorCount=2', 'CP_SEARCH_ELK_PROCESSORS': '6'})
        self.assertEqual('6\n', out)

    # elk_configure, the step of init.sh

    def _configure(self, env):
        config_dir = os.path.join(self.tmp, 'config')
        os.mkdir(config_dir)
        with open(os.path.join(config_dir, 'jvm.options'), 'w') as jvm_options:
            jvm_options.write('-Xms1g\n-Xmx1g\n-XX:+UseConcMarkSweepGC\n')
        defaults = {'ES_LOG_DIR': '/l', 'ES_DATA_DIR': '/d', 'ES_BACKUP_DIR': '/b'}
        defaults.update(env)
        out = self.bash('elk_configure "%s" 2>&1\nprintf "ES_JAVA_OPTS=[%%s]\\n" "$ES_JAVA_OPTS"\n'
                        'bash -c \'printf "exported=[%%s]\\n" "$ES_JAVA_OPTS"\'' % config_dir, env=defaults)
        files = {}
        for name in ('elasticsearch.yml', 'jvm.options'):
            with open(os.path.join(config_dir, name)) as config_file:
                files[name] = config_file.read()
        return out, files

    def test_configure_a_pod_without_a_cpu_limit(self):
        self.nproc(8)
        out, files = self._configure({'CP_SEARCH_ELK_HEAP_SIZE': '52g', 'ES_JAVA_OPTS': EXAMPLE_JAVA_OPTS})
        self.assertIn('\nprocessors: 8\n', files['elasticsearch.yml'])
        self.assertEqual('-Xms52g\n-Xmx52g\n-XX:+UseConcMarkSweepGC\n', files['jvm.options'])
        expected = ('-XX:+UseConcMarkSweepGC -XX:CMSInitiatingOccupancyFraction=75 '
                    '-Dhttp.nonProxyHosts="example.com|*.example.com|localhost" -XX:ActiveProcessorCount=8')
        self.assertEqual(['Elasticsearch processors: 8',
                          'Ignoring -Xms/-Xmx in ES_JAVA_OPTS, the heap is CP_SEARCH_ELK_HEAP_SIZE (52g)',
                          'ES_JAVA_OPTS=[%s]' % expected, 'exported=[%s]' % expected], out.splitlines())

    def test_configure_with_the_processors_env_of_the_entrypoint(self):
        self.nproc(2)
        out, files = self._configure({'processors': '8', 'ES_JAVA_OPTS': '-XX:+UseG1GC'})
        self.assertNotIn('processors', files['elasticsearch.yml'])
        self.assertEqual('-Xms4g\n-Xmx4g\n-XX:+UseConcMarkSweepGC\n', files['jvm.options'])
        self.assertEqual(['Elasticsearch processors: 8', 'ES_JAVA_OPTS=[-XX:+UseG1GC -XX:ActiveProcessorCount=8]',
                          'exported=[-XX:+UseG1GC -XX:ActiveProcessorCount=8]'], out.splitlines())

    def test_configure_with_the_active_processor_count_of_es_java_opts(self):
        self.nproc(8)
        out, files = self._configure({'ES_JAVA_OPTS': '-XX:ActiveProcessorCount=2'})
        self.assertIn('\nprocessors: 2\n', files['elasticsearch.yml'])
        self.assertEqual(['Elasticsearch processors: 2', 'ES_JAVA_OPTS=[-XX:ActiveProcessorCount=2]',
                          'exported=[-XX:ActiveProcessorCount=2]'], out.splitlines())

    def test_configure_with_an_invalid_processors_env_of_the_entrypoint(self):
        out, files = self._configure({'processors': 'abc', 'ES_JAVA_OPTS': '-XX:+UseG1GC'})
        self.assertNotIn('processors', files['elasticsearch.yml'])
        self.assertEqual(['Elasticsearch processors: the processors environment variable, abc, '
                          'is not a whole number from 1 to 9999',
                          'ES_JAVA_OPTS=[-XX:+UseG1GC]', 'exported=[-XX:+UseG1GC]'], out.splitlines())

    def test_configure_with_an_invalid_processors_setting(self):
        self.nproc(8)
        for value in ('4c', '99999999999999999999'):
            shutil.rmtree(os.path.join(self.tmp, 'config'), ignore_errors=True)
            out, files = self._configure({'CP_SEARCH_ELK_PROCESSORS': value})
            self.assertIn('\nprocessors: 8\n', files['elasticsearch.yml'], value)
            # logged once
            self.assertEqual(['Ignoring CP_SEARCH_ELK_PROCESSORS=%s, it is not a whole number from 1 to 9999' % value,
                              'Elasticsearch processors: 8', 'ES_JAVA_OPTS=[-XX:ActiveProcessorCount=8]',
                              'exported=[-XX:ActiveProcessorCount=8]'], out.splitlines(), value)

    def test_configure_without_es_java_opts(self):
        self.nproc(4)
        out, _ = self._configure({})
        self.assertEqual(['Elasticsearch processors: 4', 'ES_JAVA_OPTS=[-XX:ActiveProcessorCount=4]',
                          'exported=[-XX:ActiveProcessorCount=4]'], out.splitlines())

    def test_init_sh_source_configures_after_the_keystore_step(self):
        with open(INIT_SH) as init_sh:
            script = init_sh.read()
        self.assertIn('source "$(dirname "${BASH_SOURCE[0]}")/elk-config.sh"', script)
        keystore = script.index('\nelk_add_keystore_secrets\n')
        configure = script.index('\nelk_configure /usr/share/elasticsearch/config\n')
        launch = script.index('/usr/local/bin/docker-entrypoint.sh')
        self.assertLess(keystore, configure)
        self.assertLess(configure, launch)

    # elasticsearch.yml

    def _yml(self, env):
        config = os.path.join(self.tmp, 'elasticsearch.yml')
        self.bash('elk_write_elasticsearch_yml "%s"' % config, env=env)
        with open(config) as yml:
            return yml.read()

    def test_cluster_node_yml(self):
        self.nproc(8)
        yml = self._yml({'ES_NODE_NAME': 'cp-search-elk-1', 'ES_MASTER_NODE': 'false', 'ES_DATA_NODE': 'true',
                         'ES_INGEST_NODE': 'true', 'ES_LOG_DIR': '/var/log/elasticsearch/cp-search-elk-1',
                         'ES_DATA_DIR': '/usr/share/elasticsearch/data/cp-search-elk-1',
                         'ES_BACKUP_DIR': '/usr/share/elasticsearch/backup',
                         'CP_SEARCH_ELK_INTERNAL_HOST': 'cp-search-elk.default.svc.cluster.local',
                         'CP_SEARCH_ELK_TRANSPORT_INTERNAL_PORT': '30092'})
        self.assertEqual('cluster.name: "search-elk-cluster"\n'
                         'network.host: 0.0.0.0\n'
                         'node.name: "cp-search-elk-1"\n'
                         '\n'
                         'discovery.zen.minimum_master_nodes: 1\n'
                         'discovery.zen.ping.unicast.hosts: "cp-search-elk.default.svc.cluster.local:30092"\n'
                         '\n'
                         'node.master: "false"\n'
                         'node.data: "true"\n'
                         'node.ingest: "true"\n'
                         '\n'
                         'path.logs: "/var/log/elasticsearch/cp-search-elk-1"\n'
                         'path.data: "/usr/share/elasticsearch/data/cp-search-elk-1"\n'
                         'path.repo: ["/usr/share/elasticsearch/backup"]\n'
                         '\n'
                         'processors: 8\n', yml)

    def test_single_node_yml(self):
        self.nproc(4)
        yml = self._yml({'ES_LOG_DIR': '/var/log/elasticsearch', 'ES_DATA_DIR': '/usr/share/elasticsearch/data',
                         'ES_BACKUP_DIR': '/usr/share/elasticsearch/backup'})
        self.assertEqual('cluster.name: "docker-cluster"\n'
                         'network.host: 0.0.0.0\n'
                         '\n'
                         'path.logs: "/var/log/elasticsearch"\n'
                         'path.data: "/usr/share/elasticsearch/data"\n'
                         'path.repo: ["/usr/share/elasticsearch/backup"]\n'
                         '\n'
                         'processors: 4\n', yml)

    def test_yml_without_processors_when_the_entrypoint_sets_them(self):
        yml = self._yml({'processors': '8', 'ES_LOG_DIR': '/l', 'ES_DATA_DIR': '/d', 'ES_BACKUP_DIR': '/b'})
        self.assertNotIn('processors', yml)


if __name__ == '__main__':
    unittest.main()
