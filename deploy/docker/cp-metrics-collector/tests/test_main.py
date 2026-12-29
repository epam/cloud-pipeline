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

import base64
import logging
import threading
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from types import SimpleNamespace

import pytest
import requests

from metrics_collector import config, main
from metrics_collector.collector import BatchResult
from metrics_collector.elastic import ElasticError


@pytest.mark.parametrize('now, batch, at', [(1000.0, 1020, 1025), (1019.9, 1020, 1025), (1020.0, 1040, 1045)])
def test_next_batch_is_the_window_end_plus_the_offset(now, batch, at):
    assert main.next_batch(now, 20, 5) == (batch, at)


def test_health():
    now = [1000.0]
    health = main.Health(30, clock=lambda: now[0])
    now[0] = 1180
    assert health.status() == (True, 'ok, nothing written yet')
    now[0] = 1181
    healthy, message = health.status()
    assert not healthy and message == 'no batch for 181 seconds, nothing written yet'
    health.batch_done(written=True)
    now[0] = 1191
    assert health.status() == (True, 'ok, last written 10 seconds ago')
    health = main.Health(120, clock=lambda: now[0])
    now[0] += 360
    assert health.status()[0]


def test_a_batch_that_could_not_write_still_counts_as_alive():
    now = [1000.0]
    health = main.Health(30, clock=lambda: now[0])
    health.batch_done(written=True)
    now[0] = 1500
    health.batch_done(written=False)
    assert health.status() == (True, 'ok, last written 500 seconds ago')


class Clock:
    """A clock that `wait` advances, so the loop runs at once."""

    def __init__(self, start):
        self.now = start

    def __call__(self):
        return self.now


class Stop:
    def __init__(self, clock, batches):
        self.clock = clock
        self.left = batches

    def is_set(self):
        return self.left <= 0

    def wait(self, seconds):
        self.clock.now += seconds
        return self.left <= 0


class RecordingCollector:
    def __init__(self, stop, fail_on=None):
        self.stop = stop
        self.fail_on = fail_on or {}
        self.batches = []

    def collect(self, epoch):
        self.batches.append((epoch, self.stop.clock.now))
        self.stop.left -= 1
        self.stop.clock.now += 3
        if epoch in self.fail_on:
            raise self.fail_on[epoch]
        return BatchResult(nodes=1, scraped=1, documents=4, rejected=0)


def _config():
    return config.from_env({'KUBERNETES_SERVICE_HOST': 'h', 'CP_METRICS_COLLECTOR_RESOLUTION': '30s'})


def test_run_collects_each_window_after_its_end():
    clock = Clock(1000.0)
    stop = Stop(clock, 3)
    collector = RecordingCollector(stop)
    health = main.Health(30, clock=clock)
    main.run(_config(), collector, health, stop, clock=clock)
    assert collector.batches == [(1020, 1025), (1050, 1055), (1080, 1085)]


@pytest.mark.parametrize('error', [ElasticError('es down'), requests.ConnectionError('refused'),
                                   FileNotFoundError('token'), RuntimeError('a bug')])
def test_a_failed_batch_does_not_stop_the_loop(error, caplog):
    clock = Clock(1000.0)
    stop = Stop(clock, 3)
    collector = RecordingCollector(stop, fail_on={1050: error})
    health = main.Health(30, clock=clock)
    main.run(_config(), collector, health, stop, clock=clock)
    assert [epoch for epoch, _ in collector.batches] == [1020, 1050, 1080]
    assert (health._last_batch, health._last_written) == (1088, 1088)
    failures = [r for r in caplog.records if 'The batch of 1050 failed' in r.getMessage()]
    assert len(failures) == 1
    # A stack trace only for what nobody expected.
    assert (failures[0].exc_info is not None) == isinstance(error, RuntimeError)


def test_a_failed_last_batch_leaves_the_last_written_time():
    clock = Clock(1000.0)
    stop = Stop(clock, 2)
    collector = RecordingCollector(stop, fail_on={1050: ElasticError('es down')})
    health = main.Health(30, clock=clock)
    main.run(_config(), collector, health, stop, clock=clock)
    assert (health._last_batch, health._last_written) == (1058, 1028)


def test_healthz_endpoint():
    health = main.Health(30)
    server = main.ThreadingHTTPServer(('127.0.0.1', 0), main._handler(health))
    threading.Thread(target=server.serve_forever, daemon=True).start()
    try:
        url = 'http://127.0.0.1:%d' % server.server_address[1]
        with urllib.request.urlopen(url + '/healthz') as response:
            assert response.status == 200 and response.read() == b'ok, nothing written yet\n'
        with pytest.raises(urllib.error.HTTPError) as error:
            urllib.request.urlopen(url + '/other')
        assert error.value.code == 404
    finally:
        server.shutdown()


def test_main_reports_a_configuration_error(capsys):
    assert main.main({}) == 2
    assert 'Configuration error' in capsys.readouterr().err


def test_main_gives_the_collector_its_rate_delay(monkeypatch):
    class Built(Exception):
        pass

    seen = {}

    def collector(**kwargs):
        seen.update(kwargs)
        raise Built()

    monkeypatch.setattr(main, 'Collector', collector)
    with pytest.raises(Built):
        main.main({'KUBERNETES_SERVICE_HOST': 'h', 'CP_METRICS_COLLECTOR_RATE_DELAY': '15s'})
    assert seen['rate_delay'] == 15


class _Unauthorized(BaseHTTPRequestHandler):
    def do_HEAD(self):
        self.server.credentials.append(self.headers.get('Authorization'))
        self.send_response(401)
        self.end_headers()

    def log_message(self, format, *args):
        pass


def test_main_signs_in_to_opensearch_and_never_logs_the_secret(monkeypatch, caplog, capsys):
    caplog.set_level(logging.DEBUG)
    server = ThreadingHTTPServer(('127.0.0.1', 0), _Unauthorized)
    server.credentials = []
    threading.Thread(target=server.serve_forever, daemon=True).start()
    seen = {}

    def collector(**kwargs):
        seen.update(kwargs)
        return SimpleNamespace(collect=lambda epoch: kwargs['writer'].write(epoch, [('cpu', {})]), close=lambda: None)

    def one_batch(config, collector, health, stop):
        monkeypatch.setattr(health, 'batch_done', lambda written: stop.set())
        run(config, collector, health, stop, clock=lambda: 1795177259.99)

    run = main.run
    monkeypatch.setattr(main, 'run', one_batch)
    monkeypatch.setattr(main, 'Collector', collector)
    monkeypatch.setattr(main.signal, 'signal', lambda *_: None)
    monkeypatch.setattr(main, 'ThreadingHTTPServer', lambda *_: SimpleNamespace(serve_forever=lambda: None,
                                                                              shutdown=lambda: None))
    try:
        assert main.main({'KUBERNETES_SERVICE_HOST': 'h', 'CP_METRICS_COLLECTOR_LOG_LEVEL': 'DEBUG',
                          'CP_METRICS_COLLECTOR_SCRAPE_OFFSET': '0s',
                          'CP_HEAPSTER_ELK_INTERNAL_HOST': '127.0.0.1',
                          'CP_HEAPSTER_ELK_INTERNAL_PORT': str(server.server_port),
                          'CP_HEAPSTER_ELK_TYPE': 'opensearch', 'CP_HEAPSTER_ELK_MAX_REPLICAS': '2',
                          'CP_HEAPSTER_ELK_AUTH_SECRET': 'user:pa55word'}) == 0
    finally:
        server.shutdown()
        server.server_close()
    encoded = base64.b64encode(b'user:pa55word').decode()
    assert server.credentials == ['Basic ' + encoded]
    assert (seen['writer']._opensearch, seen['writer']._max_replicas) == (True, 2)
    assert seen['kube']._session.auth is None and seen['kubelets']._session.auth is None
    assert 'Cannot check the index heapster-2026.11.20: 401' in caplog.text
    output = caplog.text + ''.join(capsys.readouterr())
    assert 'pa55word' not in output and encoded not in output
