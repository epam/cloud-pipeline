import * as fs from 'fs';
import * as http from 'http';
import * as https from 'https';
import * as os from 'os';
import * as path from 'path';
import * as vscode from 'vscode';
import { ApiAuthError, AppInfoPayload, CloudPipelineApi } from './api';
import { ResolvedAuth, resolveCredentials } from './config';
import { getBrandName, getVsixUpdateUrl } from './extensionEnv';
import { COMPONENT_VERSION, versionText } from './version';

const CHECK_INTERVAL_MS = 10 * 60 * 1000;
const INITIAL_CHECK_DELAY_MS = 30_000;
/** How long the Check for Updates command waits for the platform. */
const CHECK_NOW_TIMEOUT_MS = 30_000;

/** The name of this extension in the `components` of the platform's `app/info`. */
export const COMPONENT_NAME = 'vscode-cloud-pipeline';

/**
 * Whether the user was already offered an update: the check every 10 minutes offers one once per window;
 * and whether an offer, or the install it led to, is still going on: then no second one is shown.
 */
export interface UpdateCheckState {
  notified: boolean;
  offering: boolean;
}

const windowState: UpdateCheckState = { notified: false, offering: false };

/** Checks for an update every 10 minutes, if the extension knows where to download it from. */
export function startUpdateChecker(context: vscode.ExtensionContext): void {
  const vsixUrl = getVsixUpdateUrl();
  if (!vsixUrl) {
    return;
  }

  const check = (): void => {
    void checkForUpdate(vsixUrl);
  };

  const first = setTimeout(check, INITIAL_CHECK_DELAY_MS);
  const timer = setInterval(check, CHECK_INTERVAL_MS);
  context.subscriptions.push({
    dispose: () => {
      clearTimeout(first);
      clearInterval(timer);
    },
  });
}

/**
 * Whether the platform has another build of the extension than this one: its commit in `app/info`
 * differs from the commit this extension was built from. Not, if the platform does not tell it.
 */
export function isUpdateAvailable(info: AppInfoPayload, installedCommit: string = COMPONENT_VERSION): boolean {
  const serverCommit = info.components?.[COMPONENT_NAME];
  return !!serverCommit && serverCommit !== installedCommit;
}

/**
 * Offers to install the extension from `vsixUrl`, once per window, if the platform has another build
 * of it. Needs the user to be signed in; does nothing on a network error.
 */
export async function checkForUpdate(
  vsixUrl: string,
  auth: ResolvedAuth | null = resolveCredentials(),
  state: UpdateCheckState = windowState
): Promise<void> {
  if (state.notified || !auth) {
    return;
  }
  try {
    const api = new CloudPipelineApi(auth.apiUrl, auth.accessKey);
    // Asked again after the request: the Check for Updates command may have offered it meanwhile.
    if (!isUpdateAvailable(await api.getAppInfo()) || state.notified) {
      return;
    }
    await offerUpdate(vsixUrl, getBrandName(), state);
  } catch {
    // best-effort — silent on network errors
  }
}

/**
 * The Check for Updates command: checks the platform now, and says what it found. Offers the update
 * even if the user picked "Later" before; then the check every 10 minutes does not offer it again.
 */
export async function checkForUpdatesNow(
  vsixUrl: string | undefined = getVsixUpdateUrl(),
  auth: ResolvedAuth | null = resolveCredentials(),
  state: UpdateCheckState = windowState,
  timeoutMs: number = CHECK_NOW_TIMEOUT_MS
): Promise<void> {
  const brand = getBrandName();
  if (state.offering) {
    // The offer is on the screen already, or the update is being installed.
    return;
  }
  if (!vsixUrl) {
    vscode.window.showInformationMessage(
      `${brand}: This extension does not get updates. Install it from the platform to get them.`
    );
    return;
  }
  if (!auth) {
    await offerSignIn(`${brand}: Sign in to check for updates.`);
    return;
  }
  let info: AppInfoPayload;
  try {
    const api = new CloudPipelineApi(auth.apiUrl, auth.accessKey);
    info = await vscode.window.withProgress(
      { location: vscode.ProgressLocation.Notification, title: `${brand}: Checking for updates…`, cancellable: false },
      () => withTimeout(api.getAppInfo(), timeoutMs, 'the platform does not answer')
    );
  } catch (e) {
    if (e instanceof ApiAuthError) {
      await offerSignIn(`${brand} session expired or forbidden. Sign in again to check for updates.`);
      return;
    }
    const msg = e instanceof Error ? e.message : String(e);
    vscode.window.showErrorMessage(`${brand}: Could not check for updates: ${msg}`);
    return;
  }
  if (!info.components?.[COMPONENT_NAME]) {
    vscode.window.showInformationMessage(
      `${brand}: The platform does not tell which build of the extension it has, so updates cannot be checked.`
    );
    return;
  }
  if (!isUpdateAvailable(info)) {
    vscode.window.showInformationMessage(`${brand}: The extension is up to date (${versionText(8)}).`);
    return;
  }
  await offerUpdate(vsixUrl, brand, state);
}

/** Offers to install the update, and installs it if the user agrees. Marks the window as offered. */
async function offerUpdate(vsixUrl: string, brand: string, state: UpdateCheckState): Promise<void> {
  if (state.offering) {
    // Another check got here first while this one waited for the platform: its offer is on the screen.
    return;
  }
  state.notified = true;
  state.offering = true;
  try {
    const answer = await vscode.window.showInformationMessage(
      `A new version of the ${brand} extension is available (installed: ${versionText(8)}).`,
      'Update',
      'Later'
    );
    if (answer === 'Update') {
      await downloadAndInstall(vsixUrl, brand);
    }
  } finally {
    state.offering = false;
  }
}

async function offerSignIn(message: string): Promise<void> {
  const answer = await vscode.window.showInformationMessage(message, 'Sign in');
  if (answer === 'Sign in') {
    await vscode.commands.executeCommand('cloudPipeline.signIn');
  }
}

/** `promise`, or a failure with `message` once `ms` pass. */
function withTimeout<T>(promise: Promise<T>, ms: number, message: string): Promise<T> {
  let timer: ReturnType<typeof setTimeout> | undefined;
  const timeout = new Promise<never>((_, reject) => {
    timer = setTimeout(() => reject(new Error(message)), ms);
  });
  return Promise.race([promise, timeout]).finally(() => clearTimeout(timer));
}

async function downloadAndInstall(vsixUrl: string, brand: string): Promise<void> {
  // A folder of its own, so the download cannot be redirected by a file another user put in the temp folder.
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'cloud-pipeline-remote-update-'));
  const tmpPath = path.join(tmpDir, 'cloud-pipeline-remote.vsix');
  try {
    try {
      await vscode.window.withProgress(
        { location: vscode.ProgressLocation.Notification, title: `${brand}: Downloading update…`, cancellable: false },
        () => downloadFile(vsixUrl, tmpPath)
      );
    } catch (e) {
      const msg = e instanceof Error ? e.message : String(e);
      vscode.window.showErrorMessage(`${brand}: Failed to download update: ${msg}`);
      return;
    }

    try {
      await vscode.commands.executeCommand('workbench.extensions.installExtension', vscode.Uri.file(tmpPath));
    } catch (e) {
      const msg = e instanceof Error ? e.message : String(e);
      vscode.window.showErrorMessage(`${brand}: Failed to install update: ${msg}`);
      return;
    }
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }

  const answer = await vscode.window.showInformationMessage(
    `${brand} extension updated. Reload window to apply.`,
    'Reload'
  );
  if (answer === 'Reload') {
    await vscode.commands.executeCommand('workbench.action.reloadWindow');
  }
}

/** Downloads `url` to `dest`; fails on any answer but 200. */
export function downloadFile(url: string, dest: string): Promise<void> {
  return new Promise((resolve, reject) => {
    const u = new URL(url);
    const isHttps = u.protocol === 'https:';
    const lib = isHttps ? https : http;
    const opts: https.RequestOptions = {
      hostname: u.hostname,
      port: u.port || (isHttps ? 443 : 80),
      path: u.pathname + u.search,
      rejectUnauthorized: false,
    };
    lib
      .get(opts, (res) => {
        if (res.statusCode !== 200) {
          res.resume();
          reject(new Error(`HTTP ${res.statusCode}`));
          return;
        }
        const file = fs.createWriteStream(dest);
        res.pipe(file);
        file.on('finish', () => file.close(() => resolve()));
        file.on('error', (e) => {
          fs.unlink(dest, () => {});
          reject(e);
        });
      })
      .on('error', (e) => {
        fs.unlink(dest, () => {});
        reject(e);
      });
  });
}
