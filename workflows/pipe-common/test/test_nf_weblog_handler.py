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

# Covers nf-weblog-handler of the Nextflow tool image (deploy/docker/cp-tools/base/nextflow/nf-weblog-handler): the
# task events it makes of the Nextflow weblog events and of a trace file, the batches it sends, the task lookup file
# the task file sync reads, and its HTTP endpoints. The handler runs with the Python of the platform, as these tests
# do. The API client is a mock; the HTTP tests start the server on a free port of the loopback interface.

import json
import logging
import os
import sys
import threading
from datetime import datetime
from urllib.error import HTTPError
from urllib.request import Request, urlopen

import pytest
from mock import MagicMock

HANDLER_DIR = os.path.join(
    os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))),
    'deploy', 'docker', 'cp-tools', 'base', 'nextflow', 'nf-weblog-handler')
sys.path.insert(0, HANDLER_DIR)

from app.cp_api_client import CloudPipelineApi  # noqa: E402
from app.nextflow_event_handler import NextflowEventHandler  # noqa: E402
from app.server import create_server  # noqa: E402
from app.util import parse  # noqa: E402

RUN_ID = '42'
SUBMIT_MS = 1735689600000
COMPLETE_MS = 1735689660000
LOGGER = logging.getLogger('test-nf-weblog-handler')


def _event(task_id, status, event='process_completed', **trace):
    trace = dict({'task_id': task_id, 'hash': '3f/1a2b{}'.format(task_id), 'process': 'ALIGN',
                  'name': 'ALIGN ({})'.format(task_id), 'tag': 'sample{}'.format(task_id), 'status': status,
                  'submit': SUBMIT_MS, 'complete': COMPLETE_MS}, **trace)
    return {'event': event, 'trace': trace}


def _handler(api_client=None, lookup_file=None, batch_size=10):
    api_client = api_client or MagicMock()
    return NextflowEventHandler(LOGGER, api_client, lookup_file, RUN_ID, batch_size, 60), api_client


def _sent(api_client):
    return [[task.to_dict() for task in call.args[0]]
            for call in api_client.log_pipeline_run_engine_task_events.call_args_list]


def test_a_weblog_event_becomes_a_task_of_the_run():
    handler, api_client = _handler()

    handler.put_event(_event(1, 'COMPLETED'))
    handler.flush_events()

    task = _sent(api_client)[0][0]
    assert task['runId'] == RUN_ID
    assert task['engineType'] == 'NEXTFLOW'
    assert task['taskId'] == '1'
    assert task['taskKey'] == '3f/1a2b1'
    assert task['taskGroup'] == 'ALIGN'
    assert task['taskName'] == 'ALIGN (1)'
    assert task['taskTag'] == 'sample1'
    assert task['status'] == 'COMPLETED'
    expected_start = datetime.fromtimestamp(SUBMIT_MS / 1000).strftime('%Y-%m-%d %H:%M:%S.000Z')
    assert task['startDateTime'] == expected_start
    assert json.loads(task['attributes'])['hash'] == '3f/1a2b1'


def test_new_nextflow_status_is_created():
    handler, api_client = _handler()

    handler.put_event(_event(1, 'NEW', event='process_submitted'))
    handler.flush_events()

    assert _sent(api_client)[0][0]['status'] == 'CREATED'


def test_other_events_are_skipped():
    handler, api_client = _handler()

    handler.put_event({'event': 'started', 'runName': 'test'})
    handler.put_event(None)
    handler.put_event({'event': 'process_started'})
    handler.flush_events()

    assert _sent(api_client) == [[]]


def test_a_batch_keeps_the_latest_status_of_each_task():
    handler, api_client = _handler()

    for event in (_event(1, 'SUBMITTED', event='process_submitted'), _event(1, 'RUNNING', event='process_started'),
                  _event(2, 'RUNNING', event='process_started'), _event(1, 'COMPLETED')):
        handler.put_event(event)
    handler.flush_events()

    assert sorted((task['taskId'], task['status']) for task in _sent(api_client)[0]) == \
        [('1', 'COMPLETED'), ('2', 'RUNNING')]


def test_a_failed_batch_is_kept_and_more_events_are_accepted():
    # The batch is copied as it is sent: a failed one stays in the handler, and the next events join it
    batches = []
    results = iter([False, True])

    def _send(events):
        batches.append(sorted(task.taskId for task in events))
        return next(results)

    api_client = MagicMock()
    api_client.log_pipeline_run_engine_task_events.side_effect = _send
    handler, _ = _handler(api_client)

    handler.put_event(_event(1, 'RUNNING', event='process_started'))
    handler.flush_events()
    handler.put_event(_event(2, 'RUNNING', event='process_started'))
    handler.flush_events()

    assert batches == [['1'], ['1', '2']]


def test_a_full_batch_is_sent_without_waiting_for_the_timeout():
    handler, api_client = _handler(batch_size=2)

    handler.put_event(_event(1, 'RUNNING', event='process_started'))
    handler._send_events_if_needed()
    assert _sent(api_client) == []

    handler.put_event(_event(2, 'RUNNING', event='process_started'))
    handler._send_events_if_needed()
    assert len(_sent(api_client)) == 1


def test_the_lookup_file_holds_each_task_once_with_its_latest_status(tmpdir):
    lookup_file = str(tmpdir.join('trace.txt'))
    handler, _ = _handler(lookup_file=lookup_file)

    handler.put_event(_event(1, 'RUNNING', event='process_started'))
    handler.put_event(_event(2, 'RUNNING', event='process_started'))
    handler.flush_events()
    handler.put_event(_event(1, 'COMPLETED'))
    handler.flush_events()

    with open(lookup_file) as f:
        lines = [line.rstrip('\n').split('\t') for line in f]
    assert lines[0] == ['task_id', 'hash', 'process', 'tag', 'name', 'status']
    # The task file sync reads the hash from the second column and the status from the line
    assert sorted(lines[1:]) == [['1', '3f/1a2b1', 'ALIGN', 'sample1', 'ALIGN (1)', 'COMPLETED'],
                                 ['2', '3f/1a2b2', 'ALIGN', 'sample2', 'ALIGN (2)', 'RUNNING']]


def test_the_tasks_of_a_trace_file_are_sent(tmpdir):
    trace_file = tmpdir.join('trace.txt')
    trace_file.write('task_id\thash\tnative_id\tname\tstatus\texit\tprocess\ttag\tsubmit\tcomplete\tduration\t'
                     'realtime\t%cpu\tpeak_rss\n'
                     '1\t3f/1a2b1\t11\tALIGN (1)\tCOMPLETED\t0\tALIGN\tsample1\t{}\t{}\t60000\t1m 30s\t'
                     '95.5%\t1.5 GB\n'
                     '2\t3a/9c8d2\t12\tALIGN (2)\tFAILED\t1\tALIGN\tsample2\t{}\t-\t-\t-\t-\t-\n'
                     .format(SUBMIT_MS, COMPLETE_MS, SUBMIT_MS))
    handler, api_client = _handler()

    handler.sync_events_from_trace_file(str(trace_file), 1)

    tasks = {task['taskId']: task for task in _sent(api_client)[0]}
    assert tasks['1']['status'] == 'COMPLETED'
    assert tasks['2']['status'] == 'FAILED'
    assert tasks['2']['endDateTime'] is None
    attributes = json.loads(tasks['1']['attributes'])
    assert attributes['native_id'] == '11'
    assert attributes['realtime'] == 90000
    assert attributes['%cpu'] == '95.5'
    assert attributes['peak_rss'] == int(1.5 * 1024 * 1024 * 1024)


def test_a_missing_trace_file_sends_nothing(tmpdir):
    handler, api_client = _handler()

    handler.sync_events_from_trace_file(str(tmpdir.join('missing.txt')), 1)

    assert _sent(api_client) == []


@pytest.fixture
def api_token(monkeypatch):
    monkeypatch.setenv('API_TOKEN', 'token')


def test_the_api_client_succeeds_when_the_api_stores_no_tasks(api_token):
    # The API answers the number of tasks it stored: 0 for an empty batch is not a failure
    client = CloudPipelineApi('https://api.example.com/pipeline/restapi', RUN_ID, LOGGER)
    client.api_client = MagicMock()
    client.api_client.log_pipeline_run_engine_task_events.return_value = 0

    assert client.log_pipeline_run_engine_task_events([]) is True
    client.api_client.log_pipeline_run_engine_task_events.assert_called_once_with(RUN_ID, [])


def test_the_api_client_fails_when_the_api_call_fails(api_token):
    client = CloudPipelineApi('https://api.example.com/pipeline/restapi', RUN_ID, LOGGER)
    client.api_client = MagicMock()
    client.api_client.log_pipeline_run_engine_task_events.side_effect = RuntimeError('500')

    assert client.log_pipeline_run_engine_task_events([]) is False


@pytest.fixture
def server():
    event_handler = MagicMock()
    http_server = create_server(event_handler, LOGGER, '127.0.0.1', 0)
    thread = threading.Thread(target=http_server.serve_forever)
    thread.daemon = True
    thread.start()
    yield 'http://127.0.0.1:{}'.format(http_server.server_address[1]), event_handler
    http_server.shutdown()
    http_server.server_close()


def _request(url, method='GET', body=None):
    data = json.dumps(body).encode('utf-8') if body is not None else None
    request = Request(url, data=data, method=method, headers={'Content-Type': 'application/json'})
    with urlopen(request, timeout=10) as response:
        return response.status, response.read().decode('utf-8')


def test_server_passes_a_posted_event_on(server):
    url, event_handler = server

    assert _request(url + '/nextflow/event', 'POST', _event(1, 'RUNNING')) == (200, 'True')

    event_handler.put_event.assert_called_once_with(_event(1, 'RUNNING'))


def test_server_answers_an_event_it_cannot_process(server):
    url, event_handler = server
    event_handler.put_event.side_effect = ValueError('broken event')

    assert _request(url + '/nextflow/event', 'POST', {'event': 'process_started'}) == (200, 'True')


def test_server_flushes_the_events(server):
    url, event_handler = server

    assert _request(url + '/nextflow/event/flush', 'POST', {}) == (200, 'True')

    event_handler.flush_events.assert_called_once_with()


def test_server_syncs_the_events_of_a_trace_file(server):
    url, event_handler = server

    assert _request(url + '/nextflow/event/tracefile?path=/common/work/trace.txt') == (200, 'True')

    event_handler.sync_events_from_trace_file.assert_called_once_with('/common/work/trace.txt', 5)


def test_server_answers_not_found_for_other_paths(server):
    url, _ = server

    with pytest.raises(HTTPError) as error:
        _request(url + '/other')

    assert error.value.code == 404


def test_a_zero_default_of_a_setting_is_used(monkeypatch):
    # app.py reads CP_NF_WEBLOG_HANDLER_VERBOSE with the default 0
    monkeypatch.delenv('CP_NF_WEBLOG_HANDLER_VERBOSE', raising=False)

    assert parse.get_required_env('CP_NF_WEBLOG_HANDLER_VERBOSE', 0) == 0


def test_a_setting_without_a_default_is_required(monkeypatch):
    monkeypatch.delenv('API', raising=False)

    with pytest.raises(RuntimeError):
        parse.get_required_env('API')


def test_a_failed_sync_cycle_keeps_the_events_and_backs_off():
    # E.g. the lookup file cannot be written: the thread goes on, and does not retry the batch every cycle
    handler, api_client = _handler(batch_size=1)
    handler._update_nf_lookup_file_with_events = MagicMock(side_effect=OSError('No space left on device'))

    handler.put_event(_event(1, 'RUNNING', event='process_started'))
    handler._sync_cycle()
    handler._sync_cycle()

    assert handler._update_nf_lookup_file_with_events.call_count == 1
    assert handler.failed_sync_timestamp > 0
    with handler.events as event_list:
        assert [event.taskId for event in event_list] == ['1']
    assert _sent(api_client) == []
