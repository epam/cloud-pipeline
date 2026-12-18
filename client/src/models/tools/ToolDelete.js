/*
 * Copyright 2017-2026 EPAM Systems, Inc. (https://www.epam.com/)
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

export default class ToolDelete extends Remote {

  /**
   * @param {string|number} image
   * @param {string} [registry]
   * @param {string} [version]
   * @param {string} [mode] what a version deletion removes from a registry:
   * 'TAG' - only the version tag, 'DIGEST' - the image, and with it every version
   * that points to it. The API deletes by 'DIGEST' if omitted
   */
  constructor (image, registry, version, mode) {
    super();
    this.constructor.fetchOptions = {
      headers: {
        'Content-type': 'application/json; charset=UTF-8'
      },
      mode: 'cors',
      credentials: 'include',
      method: 'DELETE'
    };
    const queryParameters = [{
      key: 'image',
      value: image
    }];
    if (registry) {
      queryParameters.push({
        key: 'registry',
        value: registry
      });
    }
    if (version) {
      queryParameters.push({
        key: 'version',
        value: version
      });
    }
    if (version && mode) {
      queryParameters.push({
        key: 'mode',
        value: mode
      });
    }
    this.url = `/tool/delete?${queryParameters.map(p => `${p.key}=${p.value}`).join('&')}`;
  }
}
