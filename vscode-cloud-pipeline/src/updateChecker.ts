import * as fs from 'fs';
import * as http from 'http';
import * as https from 'https';
import * as os from 'os';
import * as path from 'path';
import * as vscode from 'vscode';
import { AppInfoPayload, CloudPipelineApi } from './api';
import { ResolvedAuth, resolveCredentials } from './config';
import { getBrandName, getVsixUpdateUrl } from './extensionEnv';
import { COMPONENT_VERSION, versionText } from './version';

const CHECK_INTERVAL_MS = 10 * 60 * 1000;
const INITIAL_CHECK_DELAY_MS = 30_000;

/** The name of this extension in the `components` of the platform's `app/info`. */
export const COMPONENT_NAME = 'vscode-cloud-pipeline';

/** Whether the user was already offered an update: they are offered one once per window. */
export interface UpdateCheckState {
  notified: boolean;
}

const windowState: UpdateCheckState = { notified: false };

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
    const brand = getBrandName();
    const api = new CloudPipelineApi(auth.apiUrl, auth.accessKey);
    if (!isUpdateAvailable(await api.getAppInfo())) {
      return;
    }
    state.notified = true;
    const answer = await vscode.window.showInformationMessage(
      `A new version of the ${brand} extension is available (installed: ${versionText(8)}).`,
      'Update',
      'Later'
    );
    if (answer !== 'Update') {
      return;
    }
    await downloadAndInstall(vsixUrl, brand);
  } catch {
    // best-effort — silent on network errors
  }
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
