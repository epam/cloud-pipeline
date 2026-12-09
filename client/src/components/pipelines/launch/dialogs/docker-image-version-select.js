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

import React from 'react';
import {Icon, Select} from 'antd';

/**
 * The version (tag) picker of the tool selected in the docker image browser.
 * A tool without versions gets a note instead of an empty list to choose from.
 */
export default function DockerImageVersionSelect (
  {
    pending,
    error,
    tags = [],
    value,
    onSelect
  }
) {
  if (pending) {
    return <Icon type="loading" />;
  }
  if (error) {
    return <i>Error loading tags</i>;
  }
  if (!tags.length) {
    return <i>No versions</i>;
  }
  return (
    <Select
      onSelect={onSelect}
      value={value}
      style={{width: '100%'}}
      size="small">
      {
        tags.map(tag => {
          return (
            <Select.Option key={tag} data={tag}>{tag}</Select.Option>
          );
        })
      }
    </Select>
  );
}
