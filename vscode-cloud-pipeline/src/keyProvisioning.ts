import * as crypto from 'crypto';
import * as fs from 'fs';
import * as path from 'path';
import { Client, ConnectConfig } from 'ssh2';
import { getBrandName } from './extensionEnv';
import { applyRemoteMachineSettings, MachineSettingsRequest } from './remoteMachineSettings';
import { parseRunEnvProbe, RemoteRunEnv, RUN_ENV_PROBE_COMMAND, WORKSPACE_DIR_PARAMETER } from './remoteWorkspacePath';

/**
 * How long the probe of the run's environment may take. It checks a folder the run names, which may be
 * on a storage mount that does not answer; the connect then goes on with the default folder.
 */
export const RUN_ENV_PROBE_TIMEOUT_MS = 10_000;

function randomKeyName(runId: number): string {
  return `vscode-cp-${runId}-${Date.now()}-${crypto.randomBytes(4).toString('hex')}`;
}

export interface KeyProvisionResult {
  privateKeyPath: string;
  publicKeyPath: string;
  /** SSH User field for Remote-SSH (first configured user) */
  sshConfigUser: string;
  /** One line OpenSSH format for host key (key type + base64), without [host]:port prefix */
  hostRsaPubKeyBody: string;
  /** What the run's environment holds for picking the folder to open; undefined when it could not be read */
  runEnv?: RemoteRunEnv;
}

function execCommand(client: Client, cmd: string): Promise<{ code: number; stdout: string; stderr: string }> {
  return new Promise((resolve, reject) => {
    client.exec(cmd, (err, stream) => {
      if (err) {
        reject(err);
        return;
      }
      let stdout = '';
      let stderr = '';
      stream
        .on('close', (code: number) => resolve({ code: code ?? 0, stdout, stderr }))
        .on('data', (d: Buffer) => (stdout += d.toString()))
        .stderr.on('data', (d: Buffer) => (stderr += d.toString()));
    });
  });
}

function sftpReadFile(client: Client, remotePath: string): Promise<Buffer> {
  return new Promise((resolve, reject) => {
    client.sftp((err, sftp) => {
      if (err) {
        reject(err);
        return;
      }
      sftp.readFile(remotePath, (e, buf) => {
        if (e) {
          reject(e);
        } else {
          resolve(buf);
        }
      });
    });
  });
}

function withTimeout<T>(promise: Promise<T>, timeoutMs: number): Promise<T> {
  let timer: NodeJS.Timeout | undefined;
  const timeout = new Promise<never>((_resolve, reject) => {
    timer = setTimeout(() => reject(new Error(`no answer in ${timeoutMs} ms`)), timeoutMs);
  });
  return Promise.race([promise, timeout]).finally(() => clearTimeout(timer));
}

/**
 * Reads `$OWNER`, `$OWNER_HOME` and `$CP_VSCODE_WORKSPACE_DIR` in the SSH user's session; undefined, and
 * logged, on any failure, or if there is no answer in `timeoutMs`.
 */
export async function readRunEnv(
  client: Client,
  runId: number,
  timeoutMs: number = RUN_ENV_PROBE_TIMEOUT_MS
): Promise<RemoteRunEnv | undefined> {
  try {
    const { code, stdout, stderr } = await withTimeout(execCommand(client, RUN_ENV_PROBE_COMMAND), timeoutMs);
    if (code !== 0) {
      throw new Error(`exit ${code}: ${stderr || stdout}`);
    }
    return parseRunEnvProbe(stdout);
  } catch (e) {
    console.warn(
      `[${getBrandName()}] Could not read OWNER_HOME and ${WORKSPACE_DIR_PARAMETER} of run ${runId}, ` +
        `the default home folder opens: ` +
        (e instanceof Error ? e.message : String(e))
    );
    return undefined;
  }
}

/** Safe for embedding in a double-quoted remote shell fragment. */
function shellEscapeDoubleQuoted(s: string): string {
  return s.replace(/\\/g, '\\\\').replace(/"/g, '\\"').replace(/\$/g, '\\$').replace(/`/g, '\\`');
}

/**
 * The folder on the run that holds an `authorized_keys` file per user, `<dir>/<user>/authorized_keys`,
 * out of the home folders. The run's sshd reads it besides `~/.ssh/authorized_keys`, so a key works
 * even where the home folder is on an NFS share that squashes root or fails sshd's StrictModes.
 */
export const LOCAL_AUTHORIZED_KEYS_DIR = '/var/run/cp_auth_keys';

/**
 * The remote script that generates the key pair at `remotePrivate` / `remotePublic` and authorizes the
 * public key for each of `users`: in `localKeysDir`, if the run has a store for that user, and in the
 * user's `~/.ssh/authorized_keys`. Only the key generation may fail the script: either place may not be
 * writable, e.g. a home folder on NFS with root squash, and the other place still lets the user in.
 */
export function authorizeKeyScript(
  remotePrivate: string,
  remotePublic: string,
  users: string[],
  localKeysDir: string = LOCAL_AUTHORIZED_KEYS_DIR
): string {
  const qRemotePrivate = `"${shellEscapeDoubleQuoted(remotePrivate)}"`;
  const qRemotePublic = `"${shellEscapeDoubleQuoted(remotePublic)}"`;
  const qLocalKeysDir = `"${shellEscapeDoubleQuoted(localKeysDir)}"`;
  return `
set -e
mkdir -p "$(dirname ${qRemotePrivate})"
ssh-keygen -t rsa -f ${qRemotePrivate} -N "" -q
for authorized_user in ${users.map((u) => `"${shellEscapeDoubleQuoted(u)}"`).join(' ')}; do
  (
    set -e
    _cp_local_keys=${qLocalKeysDir}"/$authorized_user/authorized_keys"
    touch "$_cp_local_keys"
    chmod 600 "$_cp_local_keys"
    cat ${qRemotePublic} >> "$_cp_local_keys"
  ) || true
  user_home_path="$(getent passwd "$authorized_user" | cut -d: -f6)"
  user_openssh_path="$user_home_path/.ssh"
  user_authorized_keys_path="$user_openssh_path/authorized_keys"
  (
    set -e
    mkdir -p "$user_openssh_path"
    touch "$user_authorized_keys_path"
    if [ "$(id -u)" -eq 0 ]; then
      chown -R "$authorized_user:$authorized_user" "$user_openssh_path"
    fi
    chmod 700 "$user_openssh_path"
    chmod 600 "$user_authorized_keys_path"
    cat ${qRemotePublic} >> "$user_authorized_keys_path"
  ) || true
done
`.trim();
}

/**
 * Provisions a throwaway RSA key on the run, adds to authorized_keys for sshUsers, downloads private key.
 * Mirrors pipe-cli generate_remote_openssh_and_putty_keys + copy keys (OpenSSH path only, no putty).
 * When `machineSettings` is given, also merges them into the editor server's machine settings
 * in the SSH user's home. Also reads the run's `$OWNER`, `$OWNER_HOME` and `$CP_VSCODE_WORKSPACE_DIR`,
 * to pick the folder to open.
 * A failure in either of these two is logged and does not fail the key provisioning.
 */
export async function provisionPasswordlessKey(
  connect: ConnectConfig,
  runId: number,
  keysDir: string,
  authorizedUsers: string[],
  sshConfigUser: string,
  machineSettings?: MachineSettingsRequest
): Promise<KeyProvisionResult> {
  const keyName = randomKeyName(runId);
  const localPrivate = path.join(keysDir, keyName);
  const localPublic = `${localPrivate}.pub`;

  const users = [...new Set(authorizedUsers)];
  if (users.length === 0) {
    throw new Error('No SSH users for key provisioning');
  }

  const sshUser = (connect.username ?? '').trim();
  if (!sshUser) {
    throw new Error('SSH username is required for key provisioning');
  }

  const client = new Client();
  await new Promise<void>((resolve, reject) => {
    client
      .on('ready', () => resolve())
      .on('error', reject)
      .connect(connect);
  });

  const qSshUser = `"${shellEscapeDoubleQuoted(sshUser)}"`;
  const homeProbe = await execCommand(client, `getent passwd ${qSshUser} | cut -d: -f6`);
  if (homeProbe.code !== 0) {
    client.end();
    throw new Error(
      `Could not resolve home for SSH user ${sshUser}: ${homeProbe.stderr || homeProbe.stdout || `exit ${homeProbe.code}`}`
    );
  }
  const remoteHome = homeProbe.stdout.trim();
  if (!remoteHome) {
    client.end();
    throw new Error(`Unknown SSH user (no passwd entry): ${sshUser}`);
  }

  const remoteKeysPath = `${remoteHome}/.pipe/.keys`;
  const remotePrivate = `${remoteKeysPath}/${keyName}`;
  const remotePublic = `${remotePrivate}.pub`;
  const script = authorizeKeyScript(remotePrivate, remotePublic, users);

  let hostRsaPubKeyBody = '';
  let runEnv: RemoteRunEnv | undefined;
  try {
    const { code, stdout, stderr } = await execCommand(client, script);
    if (code !== 0) {
      throw new Error(`Remote keygen failed (${code}): ${stderr || stdout}`);
    }

    const privBuf = await sftpReadFile(client, remotePrivate);
    const pubBuf = await sftpReadFile(client, remotePublic);
    const hostRsa = await sftpReadFile(client, '/etc/ssh/ssh_host_rsa_key.pub');
    fs.writeFileSync(localPrivate, privBuf, { mode: 0o600 });
    fs.writeFileSync(localPublic, pubBuf, { mode: 0o644 });
    const hostBody = hostRsa.toString('utf8').trim();
    const parts = hostBody.split(/\s+/);
    hostRsaPubKeyBody = parts.length >= 2 ? `${parts[0]} ${parts[1]}` : hostBody;

    if (machineSettings) {
      try {
        await applyRemoteMachineSettings(client, remoteHome, machineSettings);
      } catch (e) {
        console.warn(
          `[${getBrandName()}] Could not update remote machine settings for run ${runId}: ` +
            (e instanceof Error ? e.message : String(e))
        );
      }
    }

    runEnv = await readRunEnv(client, runId);
  } finally {
    client.end();
  }

  return {
    privateKeyPath: localPrivate,
    publicKeyPath: localPublic,
    sshConfigUser,
    hostRsaPubKeyBody,
    runEnv,
  };
}
