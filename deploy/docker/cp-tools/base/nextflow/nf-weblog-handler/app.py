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

import logging
import os

from app.cp_api_client import CloudPipelineApi
from app.nextflow_event_handler import NextflowEventHandler
from app.server import create_server
from app.util import parse


def main():
    api = parse.get_required_env("API")
    run_id = parse.get_required_env("RUN_ID")
    nf_task_lookup_file = os.getenv("CP_NF_TASK_LOOKUP_FILE_PATH", None)
    # Nextflow sends the events from the same node, so the handler is not reachable from the others
    app_host = os.getenv("CP_NF_WEBLOG_HANDLER_HOST", "127.0.0.1")
    app_port = int(parse.get_required_env("CP_NF_WEBLOG_HANDLER_PORT", 8080))
    sync_batch_size = int(parse.get_required_env("CP_NF_WEBLOG_HANDLER_SYNC_BATCH_SIZE", 10))
    sync_batch_timeout = int(parse.get_required_env("CP_NF_WEBLOG_HANDLER_SYNC_BATCH_TIMEOUT", 60))
    verbose = int(parse.get_required_env("CP_NF_WEBLOG_HANDLER_VERBOSE", 0))

    logging.basicConfig(format='%(asctime)s [%(levelname)s] %(message)s')
    logger = logging.getLogger('nf-weblog-handler')
    logger.setLevel(logging.DEBUG if verbose == 1 else logging.INFO)

    api_client = CloudPipelineApi(api, run_id, logger)
    logger.info(
        "Configuring NextflowEventHandler with: NF_LOOKUP_FILE - {}, RUN_ID - {}, SYNC_BATCH_SIZE - {}, "
        "SYNC_BATCH_TIMEOUT - {}...".format(nf_task_lookup_file, run_id, sync_batch_size, sync_batch_timeout)
    )
    event_handler = NextflowEventHandler(logger, api_client, nf_task_lookup_file, run_id, sync_batch_size,
                                         sync_batch_timeout)
    event_handler.enable_sync()

    server = create_server(event_handler, logger, app_host, app_port)
    logger.info("Listening for Nextflow events at http://{}:{}...".format(app_host, app_port))
    server.serve_forever()


if __name__ == '__main__':
    main()
