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

import type { CloudPipelineApi } from './api';

/** The user metadata attribute that holds the user's launch profiles, as a JSON array. */
export const LAUNCH_PROFILES_ATTRIBUTE = 'launch_profiles';

export interface LaunchProfilePayload {
  instanceType?: string;
  hddSize?: number;
  timeout?: number;
  cmdTemplate?: string;
  params?: Record<string, { type: string; value: unknown }>;
  isSpot?: boolean;
  cloudRegionId?: number;
  nodeCount?: number;
  [key: string]: unknown;
}

/** A named set of launch settings the user saved, applied over the tool's own settings. */
export interface LaunchProfile {
  id: number;
  name: string;
  payload: LaunchProfilePayload;
}

/**
 * The launch profiles in the value of the `launch_profiles` attribute, skipping an entry with no name or
 * no payload; none, if the value is empty, is not a JSON array or holds no profile.
 */
export function parseLaunchProfiles(raw: string | undefined): LaunchProfile[] | undefined {
  if (!raw) {
    return undefined;
  }
  try {
    const parsed: unknown = JSON.parse(raw);
    if (!Array.isArray(parsed) || parsed.length === 0) {
      return undefined;
    }
    const profiles = parsed.filter(
      (p): p is LaunchProfile =>
        p !== null &&
        typeof p === 'object' &&
        typeof (p as Record<string, unknown>).name === 'string' &&
        typeof (p as Record<string, unknown>).payload === 'object' &&
        (p as Record<string, unknown>).payload !== null
    );
    return profiles.length > 0 ? profiles : undefined;
  } catch {
    return undefined;
  }
}

/** The current user's launch profiles, from the user's metadata; none, if they cannot be read. */
export async function fetchLaunchProfiles(
  api: Pick<CloudPipelineApi, 'whoami' | 'loadUserMetadata'>
): Promise<LaunchProfile[] | undefined> {
  const user = await api.whoami();
  if (!user?.id) {
    return undefined;
  }
  const meta = await api.loadUserMetadata(user.id);
  return parseLaunchProfiles(meta?.data?.[LAUNCH_PROFILES_ATTRIBUTE]?.value);
}

/**
 * Overrides the launch `payload` with every value the profile sets, except its docker image: the user
 * picked the tool. The profile's parameters are added to the payload's, and replace those of the same name.
 */
export function applyProfileOverlay(payload: Record<string, unknown>, profile: LaunchProfile): void {
  const { params: profileParams, ...rest } = profile.payload;
  for (const [key, value] of Object.entries(rest)) {
    if (key === 'dockerImage') {
      continue;
    }
    if (value !== undefined && value !== null) {
      payload[key] = value;
    }
  }
  if (profileParams && typeof profileParams === 'object') {
    const existingParams = (payload.params as Record<string, unknown> | undefined) ?? {};
    payload.params = { ...existingParams, ...profileParams };
  }
}
