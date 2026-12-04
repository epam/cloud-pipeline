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

import {stubApi} from '@test';
import {ML_BLOCK_DEVELOPMENT_MODE_ERROR} from '../../utils/ml-block-development-guard';
import HotNodePoolUpdate from './HotNodePoolUpdate';

// The unit suite runs with NODE_ENV=test, so the guard is live here - this is the
// requirement that a UI unit test cannot create an ML Block pool, asserted directly.

test('HotNodePoolUpdate rejects an ML Block capacity-reservation payload and sends nothing',
  async () => {
    const api = stubApi();
    const model = new HotNodePoolUpdate();
    const body = {
      name: 'pool',
      capacityReservationRequest: {reservationType: 'CAPACITY_BLOCK'}
    };

    await expect(model.send(body)).rejects.toThrow(ML_BLOCK_DEVELOPMENT_MODE_ERROR);

    expect(api.calls).toHaveLength(0);
  });

test('HotNodePoolUpdate posts a Default pool payload to /cluster/pool', async () => {
  const api = stubApi({
    '/cluster/pool': {id: 1, name: 'pool'}
  });
  const model = new HotNodePoolUpdate();
  const body = {name: 'pool'};

  await model.send(body);

  expect(api.calls).toHaveLength(1);
  expect(api.calls[0]).toEqual(expect.objectContaining({
    method: 'POST',
    path: '/cluster/pool'
  }));
  expect(model.value).toEqual({id: 1, name: 'pool'});
});
