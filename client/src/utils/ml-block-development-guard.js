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

// Shared by the model, which refuses the request, and the form, which explains why.
export const ML_BLOCK_DEVELOPMENT_MODE_ERROR = 'ML Block creation is disabled in development mode';

// `npm start` sets 'development' (scripts/start.js) and the unit suite sets 'test'
// (test/setup/env.js); a production build sets 'production' (scripts/build.js).
const DEVELOPMENT_ENVIRONMENTS = ['development', 'test'];

export function mlBlockCreationDisabledInDevelopment () {
  return DEVELOPMENT_ENVIRONMENTS.indexOf(process.env.NODE_ENV) >= 0;
}

// The backend `CapacityReservationType` value, repeated rather than imported from the pool
// form's constants, so this guard does not depend on a component.
const RESERVATION_TYPE_CAPACITY_BLOCK = 'CAPACITY_BLOCK';

// `buildPoolPayload` attaches `capacityReservationRequest` on create only. An offering id
// counts on its own: no other kind of reservation carries one.
export function isMlBlockCreationPayload (body) {
  const request = (body || {}).capacityReservationRequest || {};
  return request.reservationType === RESERVATION_TYPE_CAPACITY_BLOCK ||
    Boolean(request.capacityBlockOfferingId);
}
