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

/**
 * Whether fallback instance types can be used at all - they are a node-up retry of an on-demand
 * run on a plain node type. A run on a node pool takes a node of the pool's own instance type,
 * which no other type can substitute.
 * @param {Object} [options]
 * @param {number} [options.maximumCount] `cluster.fallback.instance.types.max.count`
 * @param {boolean} [options.isSpot]
 * @param {Object|number} [options.pool] the selected node pool, or its id
 * @returns {boolean}
 */
export function fallbackInstanceTypesAvailable (options = {}) {
  const {maximumCount, isSpot, pool} = options;
  // A run on no pool comes back from the API with `poolId: 0`, not `null`, so only a positive
  // id counts as a pool - the same check `isCapacityBlockRun` makes.
  const poolSelected = typeof pool === 'number'
    ? pool > 0
    : pool !== undefined && pool !== null;
  return (maximumCount || 0) > 0 && !isSpot && !poolSelected;
}
