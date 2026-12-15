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

import './support/registerVscodeStub';
import { strict as assert } from 'node:assert';
import { afterEach, describe, it } from 'node:test';
import { remoteServerDirName } from '../remoteSshExtension';
import { env } from './support/vscode';

describe('remoteServerDirName', () => {
  afterEach(() => {
    env.appName = 'Visual Studio Code';
    env.uriScheme = 'vscode';
  });

  it('is .vscode-server in VS Code', () => {
    assert.equal(remoteServerDirName(), '.vscode-server');
  });

  it('is .vscode-server-insiders in VS Code Insiders', () => {
    env.appName = 'Visual Studio Code - Insiders';
    env.uriScheme = 'vscode-insiders';
    assert.equal(remoteServerDirName(), '.vscode-server-insiders');
  });

  it('is .cursor-server in Cursor', () => {
    env.appName = 'Cursor';
    env.uriScheme = 'cursor';
    assert.equal(remoteServerDirName(), '.cursor-server');
  });
});
