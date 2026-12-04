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

import { strict as assert } from 'node:assert';
import { execFileSync, spawnSync } from 'node:child_process';
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, beforeEach, describe, it } from 'node:test';
import {
  editorBinary,
  helperArgs,
  helperShimSource,
  knownHostsLine,
  parseSshHostEntryParams,
  posixProxyCommand,
  probeRuntime,
  ProxyRuntime,
  ProxyTarget,
  resolveProxyRuntime,
  sshHostEntry,
  windowsProxyCommand,
  windowsProxyWrapper,
} from '../proxyLaunch';

const HELPER_SCRIPT = join(__dirname, '..', 'sshProxy.js');

function hasOpenSsh(): boolean {
  return spawnSync('ssh', ['-V']).status === 0;
}

const edgeTarget: ProxyTarget = { runId: 42, host: '10.0.0.5', port: 22, edgeHost: 'edge.cp.example', edgePort: 443 };
const directTarget: ProxyTarget = { runId: 42, host: '10.0.0.5', port: 22 };

describe('helperArgs', () => {
  it('names the run, its pod IP and port, and the EDGE', () => {
    assert.deepEqual(helperArgs(edgeTarget), [
      '--run', '42', '--host', '10.0.0.5', '--port', '22', '--edge-host', 'edge.cp.example', '--edge-port', '443',
    ]);
  });

  it('has no EDGE on a direct route', () => {
    assert.deepEqual(helperArgs(directTarget), ['--run', '42', '--host', '10.0.0.5', '--port', '22']);
  });
});

describe('posixProxyCommand', () => {
  it('runs the editor binary as Node, with the flag VS Code passes for it', () => {
    const runtime: ProxyRuntime = {
      exe: '/Applications/Visual Studio Code.app/Contents/MacOS/Electron',
      script: '/Users/a/.vscode/extensions/cp/out/sshProxy.js',
      electron: true,
    };
    assert.equal(
      posixProxyCommand(runtime, directTarget),
      "env ELECTRON_RUN_AS_NODE=1 '/Applications/Visual Studio Code.app/Contents/MacOS/Electron' " +
        "'/Users/a/.vscode/extensions/cp/out/sshProxy.js' '--ms-enable-electron-run-as-node' " +
        "'--run' '42' '--host' '10.0.0.5' '--port' '22'"
    );
  });

  it('runs a Node binary as it is', () => {
    const runtime: ProxyRuntime = { exe: '/usr/bin/node', script: '/ext/out/sshProxy.js', electron: false };
    assert.equal(
      posixProxyCommand(runtime, directTarget),
      "'/usr/bin/node' '/ext/out/sshProxy.js' '--run' '42' '--host' '10.0.0.5' '--port' '22'"
    );
  });

  it("quotes a ' in a path, and escapes % from ssh", () => {
    const runtime: ProxyRuntime = { exe: "/opt/o'brien/node", script: '/ext/100%/sshProxy.js', electron: false };
    assert.equal(
      posixProxyCommand(runtime, directTarget),
      "'/opt/o'\\''brien/node' '/ext/100%%/sshProxy.js' '--run' '42' '--host' '10.0.0.5' '--port' '22'"
    );
  });
});

describe('windowsProxyWrapper', () => {
  const runtime: ProxyRuntime = {
    exe: 'C:\\Users\\John Smith\\AppData\\Local\\Programs\\Microsoft VS Code\\Code.exe',
    script: 'C:\\Users\\John Smith\\.vscode\\extensions\\cp\\out\\sshProxy.js',
    electron: true,
  };

  it('sets ELECTRON_RUN_AS_NODE, then starts the helper, with CRLF line ends', () => {
    assert.equal(
      windowsProxyWrapper(runtime, edgeTarget),
      '@echo off\r\n' +
        'set ELECTRON_RUN_AS_NODE=1\r\n' +
        '"C:\\Users\\John Smith\\AppData\\Local\\Programs\\Microsoft VS Code\\Code.exe" ' +
        '"C:\\Users\\John Smith\\.vscode\\extensions\\cp\\out\\sshProxy.js" "--ms-enable-electron-run-as-node" ' +
        '"--run" "42" "--host" "10.0.0.5" "--port" "22" "--edge-host" "edge.cp.example" "--edge-port" "443"\r\n'
    );
  });

  it('does not set the variable for a Node binary', () => {
    const lines = windowsProxyWrapper({ exe: 'C:\\node\\node.exe', script: 'C:\\x\\sshProxy.js', electron: false }, directTarget);
    assert.equal(lines.includes('ELECTRON_RUN_AS_NODE'), false);
  });

  it('doubles % in the batch file', () => {
    const lines = windowsProxyWrapper({ exe: 'C:\\100%\\node.exe', script: 'C:\\x\\sshProxy.js', electron: false }, directTarget);
    assert.match(lines, /"C:\\100%%\\node\.exe"/);
  });

  it('switches cmd.exe to UTF-8 for a path that is not ASCII only', () => {
    const lines = windowsProxyWrapper({ ...runtime, exe: 'C:\\Users\\José\\Code.exe' }, directTarget).split('\r\n');
    assert.deepEqual(lines.slice(0, 3), ['@echo off', 'chcp 65001 >nul', 'set ELECTRON_RUN_AS_NODE=1']);
    assert.equal(windowsProxyWrapper(runtime, directTarget).includes('chcp'), false);
  });

  it('refuses a path with a double quote', () => {
    assert.throws(() => windowsProxyWrapper({ ...runtime, exe: 'C:\\a"b\\node.exe' }, directTarget));
  });
});

describe('windowsProxyCommand', () => {
  it('quotes the wrapper path, and escapes % from ssh', () => {
    assert.equal(
      windowsProxyCommand('C:\\Users\\John Smith\\.ssh\\config.d\\cloud-pipeline-42-proxy.cmd'),
      '"C:\\Users\\John Smith\\.ssh\\config.d\\cloud-pipeline-42-proxy.cmd"'
    );
    assert.equal(windowsProxyCommand('C:\\Users\\a%b\\x.cmd'), '"C:\\Users\\a%%b\\x.cmd"');
  });
});

describe('sshHostEntry', () => {
  const params = {
    hostAlias: 'cp-run-42',
    target: directTarget,
    user: 'alice',
    identityFile: '/home/a/.pipe/.keys/vscode-cp-42',
    knownHostsFile: '/home/a/.ssh/known_hosts.cp.42',
  };

  it('checks the host key against the host alias, not a local port, and keeps what it was written from', () => {
    assert.equal(
      sshHostEntry({ ...params, proxyCommand: "'/usr/bin/node' '/ext/out/sshProxy.js' '--run' '42'" }),
      [
        `# cloud-pipeline-remote: ${JSON.stringify(params)}`,
        'Host cp-run-42',
        "    ProxyCommand '/usr/bin/node' '/ext/out/sshProxy.js' '--run' '42'",
        '    HostKeyAlias cp-run-42',
        '    User alice',
        '    IdentityFile /home/a/.pipe/.keys/vscode-cp-42',
        '    UserKnownHostsFile /home/a/.ssh/known_hosts.cp.42',
        '    StrictHostKeyChecking yes',
        '',
      ].join('\n')
    );
  });

  it('quotes a path with a space or a quote, and escapes % from ssh', () => {
    const entry = sshHostEntry({
      ...params,
      proxyCommand: '"C:\\x.cmd"',
      identityFile: 'C:\\Users\\John Smith\\.pipe\\.keys\\vscode-cp-42',
      knownHostsFile: "/home/o'brien/a%b/known_hosts.cp.42",
    });
    assert.match(entry, /^ {4}IdentityFile "C:\\Users\\John Smith\\\.pipe\\\.keys\\vscode-cp-42"$/m);
    assert.match(entry, /^ {4}UserKnownHostsFile "\/home\/o'brien\/a%%b\/known_hosts\.cp\.42"$/m);
  });

  it('is read by OpenSSH as written, paths with a space and a quote included', { skip: !hasOpenSsh() }, () => {
    const dir = mkdtempSync(join(tmpdir(), "cp-o'brien "));
    try {
      const config = join(dir, 'config');
      writeFileSync(
        config,
        sshHostEntry({
          ...params,
          proxyCommand: posixProxyCommand({ exe: '/usr/bin/node', script: join(dir, 'sshProxy.js'), electron: true }, edgeTarget),
          identityFile: join(dir, 'key'),
          knownHostsFile: join(dir, 'known_hosts'),
        })
      );
      const resolved = execFileSync('ssh', ['-G', '-F', config, 'cp-run-42'], { encoding: 'utf8' });
      const value = (key: string) => resolved.split('\n').find((l) => l.startsWith(`${key} `))?.slice(key.length + 1);
      assert.equal(value('identityfile'), join(dir, 'key'));
      assert.equal(value('userknownhostsfile'), join(dir, 'known_hosts'));
      assert.equal(value('hostkeyalias'), 'cp-run-42');
      assert.match(value('proxycommand') ?? '', /ELECTRON_RUN_AS_NODE=1 '\/usr\/bin\/node'/);
    } finally {
      rmSync(dir, { recursive: true, force: true });
    }
  });

  it('refuses a value that would break the config', () => {
    assert.throws(() => sshHostEntry({ ...params, proxyCommand: 'x', user: 'a\nHost *' }));
  });
});

describe('parseSshHostEntryParams', () => {
  const params = {
    hostAlias: 'cp-run-42',
    target: edgeTarget,
    user: 'alice',
    identityFile: '/k',
    knownHostsFile: '/h',
  };

  it('reads back what a host entry was written from', () => {
    assert.deepEqual(parseSshHostEntryParams(sshHostEntry({ ...params, proxyCommand: 'x' })), params);
  });

  it('has nothing for a host entry of an older version, or a broken one', () => {
    assert.equal(parseSshHostEntryParams('Host cp-run-42\n    HostName 127.0.0.1\n    Port 40000\n'), undefined);
    assert.equal(parseSshHostEntryParams('# cloud-pipeline-remote: {not json\n'), undefined);
    assert.equal(parseSshHostEntryParams('# cloud-pipeline-remote: {"hostAlias":"cp-run-42"}\n'), undefined);
  });
});

describe('knownHostsLine', () => {
  it('is the host alias and the key', () => {
    assert.equal(knownHostsLine('cp-run-42', 'ssh-rsa AAAAB3'), 'cp-run-42 ssh-rsa AAAAB3\n');
  });
});

describe('editorBinary', () => {
  const macAppRoot = '/Applications/Cursor.app/Contents/Resources/app';
  const macHelper = '/Applications/Cursor.app/Contents/Frameworks/Cursor Helper (Plugin).app/Contents/MacOS/Cursor Helper (Plugin)';

  it('is the one file in Contents/MacOS on macOS', () => {
    const readdir = (dir: string) => {
      assert.equal(dir, '/Applications/Cursor.app/Contents/MacOS');
      return ['.DS_Store', 'Cursor'];
    };
    assert.equal(editorBinary('darwin', macHelper, macAppRoot, readdir), '/Applications/Cursor.app/Contents/MacOS/Cursor');
  });

  it('is the extension host binary on macOS when Contents/MacOS cannot be read, or holds several files', () => {
    const fails = () => {
      throw new Error('ENOENT');
    };
    assert.equal(editorBinary('darwin', macHelper, macAppRoot, fails), macHelper);
    assert.equal(editorBinary('darwin', macHelper, macAppRoot, () => ['A', 'B']), macHelper);
  });

  it('is the AppImage on Linux, not its mount that changes at each start', () => {
    const env = { APPIMAGE: '/home/a/Apps/Cursor.AppImage', APPDIR: '/tmp/.mount_CursorAb12' };
    assert.equal(editorBinary('linux', '/tmp/.mount_CursorAb12/cursor', '/tmp/.mount_CursorAb12/resources/app', undefined, env), '/home/a/Apps/Cursor.AppImage');
  });

  it('is not an AppImage the editor only inherited from the program that started it', () => {
    const env = { APPIMAGE: '/home/a/Apps/Cursor.AppImage', APPDIR: '/tmp/.mount_CursorAb12' };
    assert.equal(editorBinary('linux', '/usr/share/code/code', '/usr/share/code/resources/app', undefined, env), '/usr/share/code/code');
  });

  it("is under the Snap's current link on Linux, not its revision folder", () => {
    const env = { SNAP: '/snap/code/180', SNAP_NAME: 'code' };
    assert.equal(
      editorBinary('linux', '/snap/code/180/usr/share/code/code', '/snap/code/180/usr/share/code/resources/app', undefined, env),
      '/snap/code/current/usr/share/code/code'
    );
  });

  it('is the extension host binary on Linux and Windows', () => {
    const readdir = () => assert.fail('not read');
    assert.equal(editorBinary('linux', '/usr/share/code/code', '/usr/share/code/resources/app', readdir, {}), '/usr/share/code/code');
    assert.equal(editorBinary('win32', 'C:\\VS Code\\Code.exe', 'C:\\VS Code\\resources\\app', readdir), 'C:\\VS Code\\Code.exe');
  });
});

describe('resolveProxyRuntime', () => {
  it('is the editor binary run as Node when the probe answers', async () => {
    const probed: ProxyRuntime[] = [];
    const runtime = await resolveProxyRuntime('/opt/code/code', '/ext/out/sshProxy.js', async (r) => {
      probed.push(r);
      return '/opt/code/code';
    });
    assert.deepEqual(runtime, { exe: '/opt/code/code', script: '/ext/out/sshProxy.js', electron: true });
    assert.equal(probed.length, 1);
  });

  it('is node from PATH, by the absolute path it reports, when the editor binary does not run the helper', async () => {
    const runtime = await resolveProxyRuntime('/opt/code/code', '/ext/out/sshProxy.js', async (r) =>
      r.electron ? undefined : '/usr/local/bin/node'
    );
    assert.deepEqual(runtime, { exe: '/usr/local/bin/node', script: '/ext/out/sshProxy.js', electron: false });
  });

  it('fails, naming the editor binary, when neither runs the helper', async () => {
    await assert.rejects(resolveProxyRuntime('/opt/code/code', '/ext/out/sshProxy.js', async () => undefined), /\/opt\/code\/code/);
  });
});

describe('probeRuntime', () => {
  it('reports the binary the helper runs on, set up as for the editor binary', async () => {
    // Node ignores ELECTRON_RUN_AS_NODE and takes the editor flag as an argument of the helper.
    assert.equal(await probeRuntime({ exe: process.execPath, script: HELPER_SCRIPT, electron: true }), process.execPath);
  });

  it('reports the binary the helper runs on, for a Node binary', async () => {
    assert.equal(await probeRuntime({ exe: process.execPath, script: HELPER_SCRIPT, electron: false }), process.execPath);
  });

  it('has no answer for a binary that does not exist', async () => {
    assert.equal(await probeRuntime({ exe: '/nonexistent/node', script: HELPER_SCRIPT, electron: false }), undefined);
  });

  describe('with a script that is not the helper', () => {
    const dir = mkdtempSync(join(tmpdir(), 'cp-probe-'));
    const silent = join(dir, 'silent.js');
    const hangs = join(dir, 'hangs.js');
    writeFileSync(silent, 'process.exit(0);\n');
    writeFileSync(hangs, 'setInterval(() => undefined, 1000);\n');

    it('has no answer when the marker is not printed', async () => {
      assert.equal(await probeRuntime({ exe: process.execPath, script: silent, electron: false }), undefined);
    });

    it('has no answer, and stops the process, when it does not answer in time', async () => {
      assert.equal(await probeRuntime({ exe: process.execPath, script: hangs, electron: false }, 300), undefined);
      rmSync(dir, { recursive: true, force: true });
    });
  });
});

describe('helperShimSource', () => {
  let root: string;
  const id = 'cloud-pipeline.cloud-pipeline-remote';

  /** An installed version whose helper prints its folder: enough to see which one the shim starts. */
  function install(version: string): string {
    const dir = join(root, 'extensions', `${id}-${version}`);
    mkdirSync(join(dir, 'out'), { recursive: true });
    writeFileSync(join(dir, 'out', 'sshProxy.js'), 'exports.main = () => process.stdout.write(__dirname);\n');
    return dir;
  }

  function runShim(writtenBy: string): { status: number | null; stdout: string; stderr: string } {
    const shim = join(root, 'shim.js');
    writeFileSync(shim, helperShimSource(writtenBy, join(root, 'extensions'), id));
    const result = spawnSync(process.execPath, [shim, '--probe'], { encoding: 'utf8' });
    return { status: result.status, stdout: result.stdout, stderr: result.stderr };
  }

  beforeEach(() => {
    root = mkdtempSync(join(tmpdir(), 'cp-shim-'));
    mkdirSync(join(root, 'extensions'));
  });

  afterEach(() => {
    rmSync(root, { recursive: true, force: true });
  });

  it('starts the helper of the version that wrote it, while it is installed', () => {
    const written = install('0.2.24');
    install('0.2.30');
    assert.equal(runShim(written).stdout, join(written, 'out'));
  });

  it('starts the helper of the newest version once an update has removed that one', () => {
    install('0.2.9');
    const newest = install('0.2.10');
    install('0.1.99-darwin-arm64');
    assert.equal(runShim(join(root, 'extensions', `${id}-0.2.8`)).stdout, join(newest, 'out'));
  });

  it('fails, and says why, when the extension is not installed at all', () => {
    const result = runShim(join(root, 'extensions', `${id}-0.2.8`));
    assert.equal(result.status, 1);
    assert.match(result.stderr, /extension is not installed/);
  });

  it('starts the real helper', () => {
    const result = runShim(join(__dirname, '..', '..'));
    assert.match(result.stdout, /^cp-ssh-proxy-ok /);
  });
});
