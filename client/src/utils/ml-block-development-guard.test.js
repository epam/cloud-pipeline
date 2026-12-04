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

import {isMlBlockCreationPayload} from './ml-block-development-guard';

test('isMlBlockCreationPayload is true for a capacity-block reservation request', () => {
  const body = {capacityReservationRequest: {reservationType: 'CAPACITY_BLOCK'}};

  expect(isMlBlockCreationPayload(body)).toBe(true);
});

test('isMlBlockCreationPayload is false for a FUTURE_DATED reservation request', () => {
  const body = {capacityReservationRequest: {reservationType: 'FUTURE_DATED'}};

  expect(isMlBlockCreationPayload(body)).toBe(false);
});

test('isMlBlockCreationPayload is true for an offering id with no reservation type', () => {
  const body = {capacityReservationRequest: {capacityBlockOfferingId: 'cbr-0123456789abcdef0'}};

  expect(isMlBlockCreationPayload(body)).toBe(true);
});

test('isMlBlockCreationPayload is false with no reservation request at all', () => {
  const body = {id: 1, name: 'pool'};

  expect(isMlBlockCreationPayload(body)).toBe(false);
});

test('isMlBlockCreationPayload is false for undefined', () => {
  expect(isMlBlockCreationPayload(undefined)).toBe(false);
});
