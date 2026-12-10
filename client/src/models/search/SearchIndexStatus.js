/*
 * Copyright 2026 EPAM Systems, Inc. (https://www.epam.com/)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

import Remote from '../basic/Remote';

/**
 * The search indexing status of the platform, admins only: the search services,
 * the coverage of each sync type, the last pass of each type, the count of storages
 * per index status and the failed entities.
 */
export default class SearchIndexStatus extends Remote {
  constructor () {
    super();
    this.url = '/search/index/status';
  }
}
