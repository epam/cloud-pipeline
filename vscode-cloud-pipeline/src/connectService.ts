import * as fs from 'fs';
import * as path from 'path';
import * as vscode from 'vscode';
import { CloudPipelineApi } from './api';
import {
  ensureConfigDIncludes,
  extensionKeysDir,
  knownHostsPath,
  listConnectedRunIds,
  listProxyAuthFailedRunIds,
  proxyAuthFailedMarkerPath,
  proxyHelperShimPath,
  ResolvedAuth,
  resolveCredentials,
  sshConfigDir,
  sshConfigFragmentDir,
  sshConfigFragmentPath,
  sshProxyWrapperPath,
} from './config';
import { getBrandName } from './extensionEnv';
import { KeyProvisionResult, provisionPasswordlessKey } from './keyProvisioning';
import {
  editorBinary,
  knownHostsLine,
  helperShimSource,
  parseSshHostEntryParams,
  posixProxyCommand,
  ProxyRuntime,
  ProxyTarget,
  resolveProxyRuntime,
  sshHostEntry,
  SshHostEntryParams,
  windowsProxyCommand,
  windowsProxyWrapper,
} from './proxyLaunch';
import { MachineSettingsRequest } from './remoteMachineSettings';
import { ensureRemoteSshForConnect, remoteServerDirName } from './remoteSshExtension';
import { RemoteRunEnv, remoteWorkspacePath, WORKSPACE_DIR_PARAMETER, workspaceDirNotOpenedReason } from './remoteWorkspacePath';
import { isSshBlockedByPauseState } from './runPauseResume';
import {
  isSshInitialized,
  resolveSshCredentialsWithParent,
} from './sshResolve';
import { invalidatePipeAuth } from './authState';
import { openTunnelSocket, parseEdgeUrl, TunnelProxyAuthError, TunnelRoute } from './tunnel';

/*
 * A connected run is one with an SSH host entry in ~/.ssh/config.d. Its `ProxyCommand` starts the
 * helper in sshProxy.ts for each connection of the Remote-SSH window, so the connection does not
 * depend on the window that connected the run, and every window sees the same state.
 */

const HEALTH_CHECK_INTERVAL_MS = 60_000;
const AUTH_FAILED_CHECK_INTERVAL_MS = 5_000;

/** Runs being connected now, in this window. */
const connecting = new Set<number>();

/** Runs whose proxy auth failure this window has told the user about since the last sign-in. */
const authFailureNotified = new Set<number>();

let healthChecking = false;

/**
 * Remote-SSH folder URI built with {@link vscode.Uri.from} so `ssh-remote+<host>` is not
 * misparsed by {@link vscode.Uri.parse}. The folder is picked by {@link remoteWorkspacePath}.
 */
function remoteSshWorkspaceUri(hostAlias: string, remoteUser: string, runEnv?: RemoteRunEnv): vscode.Uri {
  return vscode.Uri.from({
    scheme: 'vscode-remote',
    authority: `ssh-remote+${hostAlias}`,
    path: remoteWorkspacePath(remoteUser, runEnv),
  });
}

/**
 * Opens a new Remote-SSH window to `hostAlias`, in the folder picked for the SSH user of `keyResult`.
 * If the run asks for a folder (`requestedWorkspaceDir`, the run parameter) that is not opened, says why,
 * in a warning and in the log; the warning is not awaited, so it does not hold up the connect.
 * `vscode.openFolder` stays in-process (Cursor or VS Code).
 */
export async function openRemoteWindow(
  hostAlias: string,
  keyResult: KeyProvisionResult,
  runId: number,
  requestedWorkspaceDir?: string
): Promise<void> {
  const reason = workspaceDirNotOpenedReason(keyResult.runEnv, requestedWorkspaceDir);
  if (reason) {
    const workspaceDir = keyResult.runEnv ? keyResult.runEnv.workspaceDir : requestedWorkspaceDir;
    const message =
      `${WORKSPACE_DIR_PARAMETER} of run ${runId} (${workspaceDir}) is not opened ` +
      `for ${keyResult.sshConfigUser}: ${reason}. The home folder opens.`;
    console.warn(`[${getBrandName()}] ${message}`);
    void vscode.window.showWarningMessage(message);
  }
  const remoteUri = remoteSshWorkspaceUri(hostAlias, keyResult.sshConfigUser, keyResult.runEnv);
  await vscode.commands.executeCommand('vscode.openFolder', remoteUri, true);
}

/** The `Host` of the run's SSH host entry: the `cloudPipeline.sshHostAliasPrefix` setting and the run id. */
export function sshHostAlias(runId: number): string {
  const prefix = (vscode.workspace.getConfiguration('cloudPipeline').get<string>('sshHostAliasPrefix') ?? '').trim();
  return `${prefix || 'cp-run-'}${runId}`;
}

/** Whether the run has an SSH host entry, from whichever window it was connected. */
export function isRunConnected(runId: number): boolean {
  return fs.existsSync(sshConfigFragmentPath(runId));
}

export function isRunConnecting(runId: number): boolean {
  return connecting.has(runId);
}

function unlinkQuietly(file: string): boolean {
  try {
    fs.unlinkSync(file);
    return true;
  } catch {
    return false;
  }
}

/**
 * Removes the run's SSH host entry and what belongs to it. Each helper of the run sees its host
 * entry gone and closes its connection, so the Remote-SSH window disconnects, whichever window
 * connected it. Resolves to whether this call removed the host entry.
 */
export async function stopTunnelForRun(runId: number): Promise<boolean> {
  const removed = unlinkQuietly(sshConfigFragmentPath(runId));
  unlinkQuietly(knownHostsPath(runId));
  unlinkQuietly(sshProxyWrapperPath(runId));
  unlinkQuietly(proxyAuthFailedMarkerPath(runId));
  return removed;
}

export interface RunSshConfig {
  runId: number;
  hostAlias: string;
  target: ProxyTarget;
  runtime: ProxyRuntime;
  keyResult: KeyProvisionResult;
  platform?: NodeJS.Platform;
}

/**
 * Writes the run's known host, its Windows `ProxyCommand` wrapper, and its host entry last, since
 * the host entry is what makes the run connected. Clears an auth failure left from before.
 */
export function writeRunSshConfig(config: RunSshConfig): void {
  const { runId, hostAlias, target, runtime, keyResult } = config;
  const platform = config.platform ?? process.platform;
  fs.mkdirSync(sshConfigFragmentDir(), { recursive: true, mode: 0o700 });

  const knownHostsFile = knownHostsPath(runId);
  fs.writeFileSync(knownHostsFile, knownHostsLine(hostAlias, keyResult.hostRsaPubKeyBody), { mode: 0o600 });

  writeHostEntry(
    { hostAlias, target, user: keyResult.sshConfigUser, identityFile: keyResult.privateKeyPath, knownHostsFile },
    runtime,
    platform
  );
  unlinkQuietly(proxyAuthFailedMarkerPath(runId));
  ensureConfigDIncludes(path.join(sshConfigDir(), 'config'));
}

/**
 * Writes the Windows wrapper, then the host entry; each only if it changes. Returns whether one
 * did. With `existingOnly`, writes nothing once the host entry is gone (the run was stopped).
 */
function writeHostEntry(
  params: SshHostEntryParams,
  runtime: ProxyRuntime,
  platform: NodeJS.Platform,
  existingOnly = false
): boolean {
  const runId = params.target.runId;
  const fragment = sshConfigFragmentPath(runId);
  const entryWanted = () => !existingOnly || fs.existsSync(fragment);
  let changed = false;
  let proxyCommand: string;
  if (platform === 'win32') {
    const wrapper = sshProxyWrapperPath(runId);
    changed = entryWanted() && writeIfChanged(wrapper, windowsProxyWrapper(runtime, params.target), 0o700);
    proxyCommand = windowsProxyCommand(wrapper);
  } else {
    proxyCommand = posixProxyCommand(runtime, params.target);
  }
  return (entryWanted() && writeIfChanged(fragment, sshHostEntry({ ...params, proxyCommand }), 0o600)) || changed;
}

/**
 * Writes through a file of its own, renamed into place: `ssh`, the helper, and other windows,
 * which read these files at any time, never see one half written.
 */
function writeIfChanged(file: string, content: string, mode: number): boolean {
  try {
    if (fs.readFileSync(file, 'utf8') === content) {
      return false;
    }
  } catch {
    /* not there yet */
  }
  const temp = `${file}.${process.pid}.tmp`;
  fs.writeFileSync(temp, content, { mode });
  try {
    fs.renameSync(temp, file);
  } catch {
    // Windows refuses to replace a file another process has open; write it in place then.
    unlinkQuietly(temp);
    fs.writeFileSync(file, content, { mode });
  }
  return true;
}

/**
 * Writes the host entries of the connected runs again for `runtime`, so they keep working after
 * the editor or the extension has moved, e.g. by an update. An entry of an older version of the
 * extension has no parameters to write it from, and is left as it is: a window still on that
 * version may be using it, and removes it when it closes. Resolves to the runs whose entry changed.
 */
export function refreshRunSshConfigs(
  runtime: ProxyRuntime,
  platform: NodeJS.Platform = process.platform
): number[] {
  const changed: number[] = [];
  for (const runId of listConnectedRunIds()) {
    let text: string;
    try {
      text = fs.readFileSync(sshConfigFragmentPath(runId), 'utf8');
    } catch {
      continue;
    }
    const params = parseSshHostEntryParams(text);
    if (params && params.target.runId === runId && writeHostEntry(params, runtime, platform, true)) {
      changed.push(runId);
    }
  }
  return changed;
}

/**
 * Takes the auth failures the helpers have left, each once: of several windows, the one that
 * renames a marker first reports it.
 */
export function claimProxyAuthFailures(): { runId: number; statusCode: number }[] {
  const claimed: { runId: number; statusCode: number }[] = [];
  for (const runId of listProxyAuthFailedRunIds()) {
    const marker = proxyAuthFailedMarkerPath(runId);
    const taken = `${marker}.${process.pid}`;
    try {
      fs.renameSync(marker, taken);
    } catch {
      continue;
    }
    let statusCode = 401;
    try {
      statusCode = Number(JSON.parse(fs.readFileSync(taken, 'utf8')).statusCode) || 401;
    } catch {
      /* keep 401 */
    }
    unlinkQuietly(taken);
    claimed.push({ runId, statusCode });
  }
  return claimed;
}

/** After a sign-in, tell the user about the next auth failure of a run again. */
export function resetProxyAuthNotices(): void {
  authFailureNotified.clear();
}

/** A helper's failure is told once per run until the next sign-in; a connect the user started, always. */
function notifyProxyAuthFailed(runId: number, statusCode: number, always = false): void {
  invalidatePipeAuth();
  if (authFailureNotified.has(runId) && !always) {
    return;
  }
  authFailureNotified.add(runId);
  void vscode.window
    .showErrorMessage(
      `${getBrandName()}: SSH tunnel for run ${runId} — proxy authentication failed ` +
        `(HTTP ${statusCode}). Your session may have expired. Sign in again.`,
      'Sign In'
    )
    .then((pick) => {
      if (pick === 'Sign In') {
        void vscode.commands.executeCommand('cloudPipeline.signIn');
      }
    });
}

/** Removes the host entries of runs that have ended; a run that cannot be checked now is left. */
async function checkConnectedRuns(onChange: () => void): Promise<void> {
  if (healthChecking) {
    return;
  }
  healthChecking = true;
  try {
    const runIds = listConnectedRunIds();
    const auth = runIds.length ? resolveCredentials() : null;
    if (!auth) {
      return;
    }
    const api = new CloudPipelineApi(auth.apiUrl, auth.accessKey);
    for (const runId of runIds) {
      let runStatus: string;
      try {
        runStatus = ((await api.getRun(runId)).status ?? '').toUpperCase();
      } catch {
        continue;
      }
      const isActive = ['RUNNING', 'PAUSING', 'PAUSED', 'RESUMING'].includes(runStatus);
      if (!isActive && (await stopTunnelForRun(runId))) {
        vscode.window.showInformationMessage(
          `${getBrandName()}: Run ${runId} has ended (status: ${runStatus}). SSH tunnel closed.`
        );
        onChange();
      }
    }
  } finally {
    healthChecking = false;
  }
}

/**
 * Writes the host entries of the connected runs again for this editor and this version of the
 * extension; logged, not shown, if it fails.
 */
export async function refreshConnectedRuns(onChange: () => void): Promise<void> {
  if (!listConnectedRunIds().length) {
    return;
  }
  try {
    if (refreshRunSshConfigs(await getProxyRuntime()).length) {
      onChange();
    }
  } catch (e) {
    console.warn(
      `[${getBrandName()}] Could not update the SSH host entries of the connected runs: ` +
        (e instanceof Error ? e.message : String(e))
    );
  }
}

/** Starts the checks of this window: ended runs, and auth failures of the helpers. */
export function startTunnelMonitors(onChange: () => void): vscode.Disposable {
  const healthTimer = setInterval(() => void checkConnectedRuns(onChange), HEALTH_CHECK_INTERVAL_MS);
  const authTimer = setInterval(() => {
    const failures = claimProxyAuthFailures();
    failures.forEach((f) => notifyProxyAuthFailed(f.runId, f.statusCode));
    if (failures.length) {
      onChange();
    }
  }, AUTH_FAILED_CHECK_INTERVAL_MS);
  return {
    dispose: () => {
      clearInterval(healthTimer);
      clearInterval(authTimer);
    },
  };
}

/** Where this extension is installed: `extensionPath` and its id, from the extension context. */
let installation: { extensionPath: string; extensionId: string } | undefined;

export function setExtensionInstallation(extensionPath: string, extensionId: string): void {
  installation = { extensionPath, extensionId };
}

/**
 * The script for `ProxyCommand`: the shim at a stable path, written now, so an update of the
 * extension does not leave host entries pointing to a folder that is gone.
 */
function helperScript(): string {
  if (!installation) {
    return path.join(__dirname, 'sshProxy.js');
  }
  const extensionsDir = path.dirname(installation.extensionPath);
  const shim = proxyHelperShimPath(extensionsDir);
  fs.mkdirSync(path.dirname(shim), { recursive: true, mode: 0o700 });
  writeIfChanged(shim, helperShimSource(installation.extensionPath, extensionsDir, installation.extensionId), 0o600);
  return shim;
}

let proxyRuntime: Promise<ProxyRuntime> | undefined;

/** Probed once per window: whether the editor binary runs the helper as Node, else `node` from PATH. */
function getProxyRuntime(): Promise<ProxyRuntime> {
  if (!proxyRuntime) {
    const runtime = resolveProxyRuntime(
      editorBinary(process.platform, process.execPath, vscode.env.appRoot),
      helperScript()
    );
    runtime.catch(() => {
      proxyRuntime = undefined;
    });
    proxyRuntime = runtime;
  }
  return proxyRuntime;
}

function resolveAuthorizedUsersForKey(
  runOwnerShort: string,
  whoamiShort: string | undefined,
  credUser: string
): string[] {
  const set = new Set<string>([credUser, runOwnerShort, whoamiShort].filter(Boolean) as string[]);
  return [...set];
}

/**
 * The settings to add to the run's Remote [SSH] machine settings on connect, from
 * `cloudPipeline.remoteMachineSettings.*`; none, if that is turned off or holds no values.
 */
export function remoteMachineSettingsRequest(
  cfg: Pick<vscode.WorkspaceConfiguration, 'get'>
): MachineSettingsRequest | undefined {
  const values = cfg.get<Record<string, unknown>>('remoteMachineSettings.values') ?? {};
  if (!(cfg.get<boolean>('remoteMachineSettings.enabled') ?? true) || Object.keys(values).length === 0) {
    return undefined;
  }
  return { serverDirName: remoteServerDirName(), settings: values };
}

/**
 * Connects the run, and opens a Remote-SSH window to it. A run that is connected already gets
 * one more window; a second connect of a run while the first is still going does nothing.
 */
export async function connectToRun(auth: ResolvedAuth, runId: number): Promise<void> {
  if (connecting.has(runId)) {
    return;
  }
  connecting.add(runId);
  try {
    await connect(auth, runId);
  } finally {
    connecting.delete(runId);
  }
}

async function connect(auth: ResolvedAuth, runId: number): Promise<void> {
  if (!(await ensureRemoteSshForConnect(getBrandName()))) {
    return;
  }

  const cfg = vscode.workspace.getConfiguration('cloudPipeline');
  const region = (cfg.get<string>('region') ?? '').trim() || undefined;
  const directTunnel = cfg.get<boolean>('directTunnel') ?? false;
  const hostAlias = sshHostAlias(runId);
  const machineSettings = remoteMachineSettingsRequest(cfg);

  const api = new CloudPipelineApi(auth.apiUrl, auth.accessKey);
  const run = await api.getRunWithTasks(runId);

  if (isSshBlockedByPauseState(run.status)) {
    vscode.window.showErrorMessage(
      `${getBrandName()}: SSH is not available while the run is ${(run.status || '').toLowerCase()}.`
    );
    return;
  }

  if (run.sensitive) {
    vscode.window.showErrorMessage(
      `${getBrandName()}: tunnel connections to sensitive runs are not allowed.`
    );
    return;
  }

  if (!isSshInitialized(run)) {
    const ok = await vscode.window.showWarningMessage(
      'This run may not be ready for SSH (init task / pod IP). Connect anyway?',
      'Connect',
      'Cancel'
    );
    if (ok !== 'Connect') {
      return;
    }
  }

  if (!run.podIP) {
    vscode.window.showErrorMessage('Run has no pod IP yet.');
    return;
  }
  const podIP = run.podIP;

  const params = Object.fromEntries(
    (run.pipelineRunParameters ?? [])
      .filter((p) => p.value !== undefined && p.value !== null)
      .map((p) => [p.name, String(p.value)])
  );
  let parentRun = null as Awaited<ReturnType<CloudPipelineApi['getRun']>> | null;
  const parentIdStr = params['parent-id'];
  const share = (params['CP_CAP_SHARE_USERS'] ?? '').toLowerCase() === 'true';
  if (share && parentIdStr && parentIdStr !== '0') {
    const pid = parseInt(parentIdStr, 10);
    if (Number.isFinite(pid)) {
      try {
        parentRun = await api.getRun(pid);
      } catch {
        parentRun = null;
      }
    }
  }

  const prefVal = await api.getPreference('system.ssh.default.root.user.enabled');
  const defaultRootEnabled = (prefVal ?? 'true').toLowerCase().trim() === 'true';
  const whoamiShort = (await api.whoamiUserName()) ?? auth.proxyUser;

  const creds = await resolveSshCredentialsWithParent(
    run,
    parentRun,
    whoamiShort,
    defaultRootEnabled
  );

  let route: TunnelRoute;
  let target: ProxyTarget;
  if (directTunnel) {
    route = { kind: 'direct', host: podIP, port: 22 };
    target = { runId, host: podIP, port: 22 };
  } else {
    const edge = parseEdgeUrl(await api.getEdgeExternalUrl(region));
    route = { kind: 'edge', edgeHost: edge.host, edgePort: edge.port, host: podIP, port: 22 };
    target = { runId, host: podIP, port: 22, edgeHost: edge.host, edgePort: edge.port };
  }

  await vscode.window.withProgress(
    {
      location: vscode.ProgressLocation.Notification,
      title: `${getBrandName()}: SSH tunnel for run ${runId}`,
      cancellable: false,
    },
    async () => {
      const runOwnerShort = (run.owner ?? '').split('@')[0];
      const authorizedUsers = resolveAuthorizedUsersForKey(runOwnerShort, whoamiShort, creds.username);

      let sock: Awaited<ReturnType<typeof openTunnelSocket>> | undefined;
      try {
        const runtime = await getProxyRuntime();
        sock = await openTunnelSocket(route, { user: auth.proxyUser, password: auth.accessKey });
        const keyResult = await provisionPasswordlessKey(
          {
            sock,
            username: creds.username,
            password: creds.password,
            readyTimeout: 60000,
          },
          runId,
          extensionKeysDir(),
          authorizedUsers,
          creds.username,
          machineSettings
        );

        writeRunSshConfig({ runId, hostAlias, target, runtime, keyResult });
        authFailureNotified.delete(runId);

        await openRemoteWindow(hostAlias, keyResult, runId, params[WORKSPACE_DIR_PARAMETER]);
        vscode.window.showInformationMessage(
          `${getBrandName()}: run ${runId} is connected as SSH host ${hostAlias}. ` +
            `Closing this window does not disconnect it; use "Stop SSH Tunnel" when done.`
        );
      } catch (e) {
        if (e instanceof TunnelProxyAuthError) {
          notifyProxyAuthFailed(runId, e.statusCode, true);
          return;
        }
        const msg = e instanceof Error ? e.message : String(e);
        vscode.window.showErrorMessage(`${getBrandName()} connect failed: ${msg}`);
      } finally {
        sock?.destroy();
      }
    }
  );
}
