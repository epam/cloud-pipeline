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

import pytest
from mock import patch, ANY, MagicMock

from src.utilities.pipeline_run_operations import PipelineRunOperations
from src.utilities.printing.print_service import create_print_service

TOOL_ID = 1
IMAGE = 'library/ubuntu'
TAGS = ['latest', '18.04']
DEFAULT_VERSION = '20.04'
POOL_ID = 5
POOL_NAME = 'reserved-pool'
POOL_INSTANCE_TYPE = 'm5.large'
POOL_REGION_ID = 1
OTHER_REGION_ID = 2


class _Stop(Exception):
    pass


class TestGetImageTag:

    @pytest.mark.parametrize('docker_image, expected_tag', [
        ('library/ubuntu', 'latest'),
        ('library/ubuntu:18.04', '18.04'),
        ('registry:5000/library/ubuntu', 'latest'),
        ('registry:5000/library/ubuntu:18.04', '18.04'),
    ])
    def test_get_image_tag(self, docker_image, expected_tag):
        assert PipelineRunOperations._get_image_tag(docker_image) == expected_tag

    @pytest.mark.parametrize('docker_image, expected_tag', [
        ('library/ubuntu', DEFAULT_VERSION),
        ('library/ubuntu:18.04', '18.04'),
        ('registry:5000/library/ubuntu', DEFAULT_VERSION),
        ('registry:5000/library/ubuntu:latest', 'latest'),
    ])
    def test_image_without_tag_stands_for_default_version(self, docker_image, expected_tag):
        tool = {'id': TOOL_ID, 'defaultVersion': DEFAULT_VERSION}
        assert PipelineRunOperations._get_image_tag(docker_image, tool) == expected_tag

    def test_image_without_tag_stands_for_latest_version_without_default_version(self):
        assert PipelineRunOperations._get_image_tag(IMAGE, {'id': TOOL_ID}) == 'latest'
        assert PipelineRunOperations._get_image_tag(IMAGE, {'id': TOOL_ID, 'defaultVersion': None}) == 'latest'


@patch('src.utilities.pipeline_run_operations.Tool')
class TestCheckDockerImageTag:

    @staticmethod
    def _mocks(tool_mock):
        return tool_mock.return_value.find_tool_by_name, tool_mock.return_value.load_tags

    def test_existing_tag_passes(self, tool_mock):
        find_mock, tags_mock = self._mocks(tool_mock)
        find_mock.return_value = {'id': TOOL_ID}
        tags_mock.return_value = TAGS
        PipelineRunOperations._check_docker_image_tag(IMAGE + ':18.04', False, create_print_service(None))
        tags_mock.assert_called_once_with(TOOL_ID)

    def test_missing_tag_defaults_to_latest(self, tool_mock):
        find_mock, tags_mock = self._mocks(tool_mock)
        find_mock.return_value = {'id': TOOL_ID}
        tags_mock.return_value = TAGS
        PipelineRunOperations._check_docker_image_tag(IMAGE, False, create_print_service(None))

    def test_missing_tag_defaults_to_default_version(self, tool_mock):
        find_mock, tags_mock = self._mocks(tool_mock)
        find_mock.return_value = {'id': TOOL_ID, 'defaultVersion': '18.04'}
        tags_mock.return_value = ['18.04']
        PipelineRunOperations._check_docker_image_tag(IMAGE, False, create_print_service(None))

    def test_missing_default_version_exits(self, tool_mock, capsys):
        find_mock, tags_mock = self._mocks(tool_mock)
        find_mock.return_value = {'id': TOOL_ID, 'defaultVersion': DEFAULT_VERSION}
        tags_mock.return_value = TAGS
        with pytest.raises(SystemExit) as exc_info:
            PipelineRunOperations._check_docker_image_tag(IMAGE, False, create_print_service(None))
        assert exc_info.value.code == 1
        _, err = capsys.readouterr()
        assert '"%s"' % DEFAULT_VERSION in err

    def test_unknown_tag_exits(self, tool_mock, capsys):
        find_mock, tags_mock = self._mocks(tool_mock)
        find_mock.return_value = {'id': TOOL_ID}
        tags_mock.return_value = TAGS
        with pytest.raises(SystemExit) as exc_info:
            PipelineRunOperations._check_docker_image_tag(IMAGE + ':latet', False, create_print_service(None))
        assert exc_info.value.code == 1
        _, err = capsys.readouterr()
        assert '"latet"' in err
        assert '18.04, latest' in err

    def test_unknown_tag_exits_in_quiet_mode(self, tool_mock):
        find_mock, tags_mock = self._mocks(tool_mock)
        find_mock.return_value = {'id': TOOL_ID}
        tags_mock.return_value = TAGS
        with pytest.raises(SystemExit) as exc_info:
            PipelineRunOperations._check_docker_image_tag(IMAGE + ':latet', True, create_print_service('json'))
        assert exc_info.value.code == 1

    def test_empty_tags_are_not_checked(self, tool_mock):
        find_mock, tags_mock = self._mocks(tool_mock)
        find_mock.return_value = {'id': TOOL_ID}
        tags_mock.return_value = []
        PipelineRunOperations._check_docker_image_tag(IMAGE + ':latet', False, create_print_service(None))

    def test_tool_without_id_is_not_checked(self, tool_mock):
        find_mock, tags_mock = self._mocks(tool_mock)
        find_mock.return_value = {}
        PipelineRunOperations._check_docker_image_tag(IMAGE + ':latet', False, create_print_service(None))
        tags_mock.assert_not_called()

    def test_tool_load_failure_warns_and_continues(self, tool_mock, capsys):
        find_mock, tags_mock = self._mocks(tool_mock)
        find_mock.side_effect = RuntimeError('Access is denied')
        PipelineRunOperations._check_docker_image_tag(IMAGE + ':latet', False, create_print_service(None))
        _, err = capsys.readouterr()
        assert 'Access is denied' in err
        tags_mock.assert_not_called()

    def test_tags_load_failure_warns_and_continues(self, tool_mock, capsys):
        find_mock, tags_mock = self._mocks(tool_mock)
        find_mock.return_value = {'id': TOOL_ID}
        tags_mock.side_effect = RuntimeError('Registry is unavailable')
        PipelineRunOperations._check_docker_image_tag(IMAGE + ':latet', False, create_print_service(None))
        _, err = capsys.readouterr()
        assert 'Registry is unavailable' in err

    def test_load_failure_is_silent_in_quiet_mode(self, tool_mock, capsys):
        find_mock, tags_mock = self._mocks(tool_mock)
        find_mock.side_effect = RuntimeError('Access is denied')
        PipelineRunOperations._check_docker_image_tag(IMAGE + ':latet', True, create_print_service('json'))
        _, err = capsys.readouterr()
        assert err == ''


@patch('src.utilities.pipeline_run_operations.Pipeline.get', side_effect=_Stop)
@patch('src.utilities.pipeline_run_operations.UserOperationsManager')
@patch.object(PipelineRunOperations, '_check_docker_image_tag', side_effect=_Stop)
class TestRunChecksDockerImageTag:

    @staticmethod
    def _run(pipeline, parameters, docker_image):
        with pytest.raises(_Stop):
            PipelineRunOperations.run(pipeline, None, parameters, True, [], None, None, docker_image,
                                      None, None, False, None, None, False)

    def _mock_admin(self, user_manager_mock):
        user_manager_mock.return_value.get_all_user_roles.return_value = ['ROLE_ADMIN']

    def test_tool_run_checks_tag(self, check_mock, user_manager_mock, pipeline_mock):
        self._mock_admin(user_manager_mock)
        self._run(None, False, IMAGE + ':latet')
        check_mock.assert_called_once_with(IMAGE + ':latet', False, ANY)

    def test_pipeline_run_with_docker_image_checks_tag(self, check_mock, user_manager_mock, pipeline_mock):
        self._mock_admin(user_manager_mock)
        self._run('pipeline', False, IMAGE + ':latet')
        check_mock.assert_called_once_with(IMAGE + ':latet', False, ANY)
        pipeline_mock.assert_not_called()

    def test_pipeline_parameters_listing_skips_check(self, check_mock, user_manager_mock, pipeline_mock):
        self._mock_admin(user_manager_mock)
        self._run('pipeline', True, IMAGE + ':latet')
        check_mock.assert_not_called()

    def test_pipeline_run_without_docker_image_skips_check(self, check_mock, user_manager_mock, pipeline_mock):
        self._mock_admin(user_manager_mock)
        self._run('pipeline', False, None)
        check_mock.assert_not_called()


class _VersionScan(object):

    def __init__(self, cuda_available):
        self.cuda_available = cuda_available


class _ToolScan(object):

    def __init__(self, results):
        self.results = results


@patch('src.utilities.pipeline_run_operations.Tool')
class TestDefaultVersionOfImageWithoutTag:

    def test_settings_of_default_version_are_loaded(self, tool_mock):
        tool_mock.return_value.find_tool_by_name.return_value = {'id': TOOL_ID, 'defaultVersion': DEFAULT_VERSION}
        tool_mock.return_value.load_settings.return_value = [
            {'settings': [{'configuration': {'instance_disk': 50, 'instance_size': 'm5.large', 'cmd_template': 'cmd'}}]}
        ]
        assert PipelineRunOperations.load_missing_args(IMAGE, None, None, None) == (50, 'm5.large', 'cmd')
        tool_mock.return_value.load_settings.assert_called_once_with(TOOL_ID, DEFAULT_VERSION)

    def test_settings_of_image_tag_are_loaded(self, tool_mock):
        tool_mock.return_value.find_tool_by_name.return_value = {'id': TOOL_ID, 'defaultVersion': DEFAULT_VERSION}
        tool_mock.return_value.load_settings.return_value = []
        PipelineRunOperations.load_missing_args(IMAGE + ':18.04', None, None, None)
        tool_mock.return_value.load_settings.assert_called_once_with(TOOL_ID, '18.04')

    def test_cuda_of_default_version_is_checked(self, tool_mock):
        tool_mock.return_value.find_tool_by_name.return_value = {'id': TOOL_ID, 'defaultVersion': DEFAULT_VERSION}
        tool_mock.return_value.load_tool_scan.return_value = _ToolScan({
            'latest': _VersionScan(False),
            DEFAULT_VERSION: _VersionScan(True)
        })
        assert PipelineRunOperations._is_cuda_available_for_tool(IMAGE) is True
        assert PipelineRunOperations._is_cuda_available_for_tool(IMAGE + ':latest') is False

    def test_cuda_of_latest_version_is_checked_if_tool_cannot_be_loaded(self, tool_mock):
        tool_mock.return_value.find_tool_by_name.side_effect = RuntimeError('Access is denied')
        tool_mock.return_value.load_tool_scan.return_value = _ToolScan({
            'latest': _VersionScan(True),
            DEFAULT_VERSION: _VersionScan(False)
        })
        assert PipelineRunOperations._is_cuda_available_for_tool(IMAGE) is True


def _pool_model(pool_id=POOL_ID, name=POOL_NAME, instance_type=POOL_INSTANCE_TYPE, region_id=POOL_REGION_ID):
    model = MagicMock()
    model.id = pool_id
    model.name = name
    model.instance_type = instance_type
    model.region_id = region_id
    return model


@patch('src.utilities.pipeline_run_operations.NodePoolAPI')
class TestResolvePool:

    def test_neither_option_given_skips_the_lookup(self, pool_api_mock):
        assert PipelineRunOperations._resolve_pool(None, None, create_print_service(None)) is None
        pool_api_mock.find.assert_not_called()

    def test_both_options_given_exits_without_a_lookup(self, pool_api_mock, capsys):
        with pytest.raises(SystemExit) as exc_info:
            PipelineRunOperations._resolve_pool(POOL_NAME, POOL_ID, create_print_service(None))
        assert exc_info.value.code == 1
        pool_api_mock.find.assert_not_called()
        _, err = capsys.readouterr()
        assert '--pool and --pool-id are mutually exclusive' in err

    def test_pool_id_resolves_by_id(self, pool_api_mock):
        pool_api_mock.find.return_value = _pool_model()
        resolved = PipelineRunOperations._resolve_pool(None, POOL_ID, create_print_service(None))
        pool_api_mock.find.assert_called_once_with(POOL_ID)
        assert resolved.id == POOL_ID

    def test_pool_name_resolves_when_the_server_agrees_on_the_name(self, pool_api_mock):
        pool_api_mock.find.return_value = _pool_model()
        resolved = PipelineRunOperations._resolve_pool(POOL_NAME, None, create_print_service(None))
        pool_api_mock.find.assert_called_once_with(POOL_NAME)
        assert resolved.name == POOL_NAME

    def test_pool_name_the_server_resolved_as_a_different_pools_id_is_rejected(self, pool_api_mock, capsys):
        # An all-digit --pool value is resolved as an id by the server, so it can come back as the
        # pool whose *id*, not name, matches - the CLI has to catch that itself.
        pool_api_mock.find.return_value = _pool_model(name='some-other-pool')
        with pytest.raises(SystemExit) as exc_info:
            PipelineRunOperations._resolve_pool('123', None, create_print_service(None))
        assert exc_info.value.code == 1
        _, err = capsys.readouterr()
        assert '"123"' in err

    def test_a_lookup_failure_exits_with_the_servers_message(self, pool_api_mock, capsys):
        pool_api_mock.find.side_effect = RuntimeError('Failed to find node pool 999.')
        with pytest.raises(SystemExit) as exc_info:
            PipelineRunOperations._resolve_pool(None, 999, create_print_service(None))
        assert exc_info.value.code == 1
        _, err = capsys.readouterr()
        assert 'Failed to find node pool 999.' in err


class TestApplyPool:

    def test_no_pool_passes_everything_through_unchanged(self):
        params = {'existing': 'value'}
        result = PipelineRunOperations._apply_pool(
            None, params, 'c5.large', OTHER_REGION_ID, create_print_service(None))
        assert result == (params, 'c5.large', OTHER_REGION_ID)

    def test_pool_supplies_instance_type_and_region_when_neither_was_given(self):
        result_params, instance_type, region_id = PipelineRunOperations._apply_pool(
            _pool_model(), {}, None, None, create_print_service(None))
        assert instance_type == POOL_INSTANCE_TYPE
        assert region_id == POOL_REGION_ID
        assert result_params['CP_CAP_POOL_ID'] == str(POOL_ID)

    def test_a_matching_instance_type_and_region_are_accepted(self):
        result_params, instance_type, region_id = PipelineRunOperations._apply_pool(
            _pool_model(), {}, POOL_INSTANCE_TYPE, POOL_REGION_ID, create_print_service(None))
        assert instance_type == POOL_INSTANCE_TYPE
        assert region_id == POOL_REGION_ID
        assert result_params['CP_CAP_POOL_ID'] == str(POOL_ID)

    def test_an_instance_type_differing_only_by_case_is_accepted(self):
        # the pool's own canonical casing wins regardless, so the comparison itself only has to
        # avoid rejecting a user who typed a different case of the same instance type
        result_params, instance_type, region_id = PipelineRunOperations._apply_pool(
            _pool_model(), {}, POOL_INSTANCE_TYPE.upper(), POOL_REGION_ID, create_print_service(None))
        assert instance_type == POOL_INSTANCE_TYPE
        assert result_params['CP_CAP_POOL_ID'] == str(POOL_ID)

    def test_a_differing_instance_type_is_rejected_before_any_launch(self, capsys):
        with pytest.raises(SystemExit) as exc_info:
            PipelineRunOperations._apply_pool(_pool_model(), {}, 'c5.large', None, create_print_service(None))
        assert exc_info.value.code == 1
        _, err = capsys.readouterr()
        assert 'c5.large' in err
        assert POOL_INSTANCE_TYPE in err
        assert POOL_NAME in err

    def test_a_differing_region_is_rejected(self, capsys):
        with pytest.raises(SystemExit) as exc_info:
            PipelineRunOperations._apply_pool(_pool_model(), {}, None, OTHER_REGION_ID, create_print_service(None))
        assert exc_info.value.code == 1
        _, err = capsys.readouterr()
        assert str(OTHER_REGION_ID) in err
        assert str(POOL_REGION_ID) in err


@patch('src.utilities.pipeline_run_operations.UserOperationsManager')
@patch.object(PipelineRunOperations, '_check_docker_image_tag')
@patch('src.utilities.pipeline_run_operations.Pipeline.launch_command', side_effect=_Stop)
class TestRunWiresThePoolIntoTheLaunch:

    def test_pool_resolution_feeds_the_launch_call(self, launch_mock, check_tag_mock, user_manager_mock):
        user_manager_mock.return_value.get_all_user_roles.return_value = ['ROLE_ADMIN']
        resolved_pool = _pool_model()
        pool_params = {'CP_CAP_POOL_ID': str(POOL_ID)}

        with patch.object(PipelineRunOperations, '_resolve_pool', return_value=resolved_pool) as resolve_mock, \
                patch.object(PipelineRunOperations, '_apply_pool',
                            return_value=(pool_params, POOL_INSTANCE_TYPE, POOL_REGION_ID)) as apply_mock:
            with pytest.raises(_Stop):
                PipelineRunOperations.run(None, None, False, True, [], 50, None, IMAGE, 'cmd', None, True,
                                          None, None, False, pool=POOL_NAME)

        resolve_mock.assert_called_once_with(POOL_NAME, None, ANY)
        apply_mock.assert_called_once_with(resolved_pool, {}, None, None, ANY)
        launch_mock.assert_called_once()
        args, kwargs = launch_mock.call_args
        assert args[1] == POOL_INSTANCE_TYPE
        assert args[4] == pool_params
        assert kwargs['region_id'] == POOL_REGION_ID
