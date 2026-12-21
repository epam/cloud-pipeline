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

# The HTTP endpoints of the handler, on the standard library only: the handler runs with the Python of the
# platform (CP_PYTHON_PATH), which is installed at every run start and has pipe-common and nothing else.

import json
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

EVENT_PATH = '/nextflow/event'
TRACE_FILE_PATH = '/nextflow/event/tracefile'
FLUSH_PATH = '/nextflow/event/flush'
TRACE_FILE_SYNC_ATTEMPTS = 5


def create_server(event_handler, logger, host, port):
    """
    Answers 'True' to every request on a known path, as the callers - Nextflow and nf-weblog-handler.sh - only
    check that the handler is there. A failure to process a request is logged rather than answered.
    """

    class _RequestHandler(BaseHTTPRequestHandler):

        def do_POST(self):
            path = urlparse(self.path).path
            if path == EVENT_PATH:
                self._handle(lambda: event_handler.put_event(self._read_json()), "Can't process event")
            elif path == FLUSH_PATH:
                self._handle(event_handler.flush_events, "Can't flush events")
            else:
                self._answer(404, 'Not Found')

        def do_GET(self):
            url = urlparse(self.path)
            if url.path == TRACE_FILE_PATH:
                trace_file_path = parse_qs(url.query).get('path', [None])[0]
                if trace_file_path:
                    self._handle(lambda: event_handler.sync_events_from_trace_file(trace_file_path,
                                                                                   TRACE_FILE_SYNC_ATTEMPTS),
                                 "Can't sync events from trace file")
                else:
                    self._answer()
            else:
                self._answer(404, 'Not Found')

        def _read_json(self):
            length = int(self.headers.get('Content-Length') or 0)
            body = self.rfile.read(length) if length else b''
            return json.loads(body.decode('utf-8')) if body else None

        def _handle(self, action, error_message):
            try:
                action()
            except Exception:
                logger.exception(error_message)
            self._answer()

        def _answer(self, code=200, text='True'):
            content = text.encode('utf-8')
            self.send_response(code)
            self.send_header('Content-Type', 'text/plain; charset=utf-8')
            self.send_header('Content-Length', str(len(content)))
            self.end_headers()
            self.wfile.write(content)

        def log_message(self, format, *args):
            logger.debug('%s - %s', self.address_string(), format % args)

    server = ThreadingHTTPServer((host, port), _RequestHandler)
    server.daemon_threads = True
    return server
