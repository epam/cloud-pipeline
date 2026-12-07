# Cloud Pipeline Remote

This extension brings **[Cloud Pipeline](https://cloud-pipeline.com)** into your development environment: you can see your active compute runs, start new ones from the tools your organization exposes, and open a run in a **remote development window** so you work on the machine where the job is running.

---

## What you need

- A Cloud Pipeline account your administrator has set up for you.
- To **connect** to a run and edit files on it, you also need a **Remote SSH** extension (the editor will prompt you to install the right one for Visual Studio Code or Cursor if it is missing).

---

## Signing in

When you are not signed in, the runs list shows **Sign in**, and a **Sign in** entry may appear in the **status bar**.

Sign-in uses your **web browser** and single sign-on. After you finish in the browser, the extension saves your session for future use.

If you already use the Cloud Pipeline command-line tools with a saved profile on this computer, the extension can use that existing sign-in instead.

---

## Your runs list

The list shows **runs that are currently running** for your user. Each row includes the run identifier, the tool or pipeline name, and the owner when shown.

The list **updates automatically** so you can see when something finishes starting or when a new run appears.

---

## Operations: start, connect, stop

- **Start** — Toolbar **Start new run**: pick a tool and version; the run appears in the list when it is up. You get a confirmation with the run id.
- **Connect** — When the run is ready for SSH: **Connect via SSH** from the context menu, or open the run from the tree (same as your list open mode). Opens a remote window on the machine. On a run that is connected already, **Connect via SSH** opens one more remote window. **Sensitive** runs cannot be connected.
- **Stop run** — Ends the job in Cloud Pipeline (with confirmation) and closes any SSH tunnel for that run.
- **Stop SSH Tunnel** — Closes only the tunnel and the remote session; the run keeps running. Works from any window, not only the one that connected the run. If nothing is selected, choose which tunnel to close.

---

## The remote window

The remote window opens its own connection to the run. You can close the window you connected from, and the remote window keeps working. If the network breaks, or the computer sleeps, the remote window reconnects by itself; if it gives up, use **Reload Window** in it. After you quit the editor, you can open the remote window again from **File > Open Recent**.

The run stays connected until you use **Stop SSH Tunnel**, or the run ends. A window with the Cloud Pipeline view open checks the connected runs, and closes the tunnel of a run that has ended. A connected run is shown with a green link icon in the runs list of every window.

Each connection uses your current sign-in. If your session has expired, the remote window cannot reconnect, and a window with the Cloud Pipeline view open asks you to **Sign in** again. Sign in, then reload the remote window.

---

## Folder opened on connect

The remote window opens the folder in the run's **`CP_VSCODE_WORKSPACE_DIR`** parameter, for any user, if it is an absolute path to a folder that user can open. Set it at launch, or as a default parameter of a tool, for example to open a project folder in the image. Do not point it into a mounted data storage (under `/cloud-data`): the settings below do not apply inside it, so search there is very slow again.

Otherwise, it opens the home folder of the user it connects as:

- **The run owner** — the folder in the run's `OWNER_HOME` environment variable. If it is not set, or cannot be read, `/home/<user name>`.
- **`root`** — `/root`.
- **Any other user** (for example, on a shared run) — `/home/<user name>`.

If `CP_VSCODE_WORKSPACE_DIR` cannot be opened, a warning says why, and the home folder opens.

---

## Remote settings on connect

By default, the remote window opens your home folder on the run, and `~/cloud-data` there links to the mounted data storages. Searching them is very slow, so without extra settings a chat assistant (for example GitHub Copilot Chat) can wait for a very long time while it collects workspace context.

So on **Connect**, the extension adds these settings to the run's **Remote [SSH]** settings (`~/.vscode-server/data/Machine/settings.json`, or `~/.cursor-server/...` in Cursor):

```json
{
    "search.followSymlinks": false,
    "search.exclude": { "**/cloud-data/**": true },
    "files.exclude": { "**/cloud-data": true },
    "files.watcherExclude": { "**/cloud-data/**": true }
}
```

- Only missing settings are added. A value you already set on the run is kept.
- The file must be plain JSON. If it has comments or trailing commas, nothing is added.
- `~/cloud-data` is hidden from the Explorer. The storages stay available in the terminal.
- To change what is added, edit **`cloudPipeline.remoteMachineSettings.values`**. Set a key to `null` to skip it — for example `"search.followSymlinks": null`.
- To turn this off, set **`cloudPipeline.remoteMachineSettings.enabled`** to `false`.

---

## Launch profiles

**Start New Run** offers your launch profiles after you pick the tool version. A launch profile is a named set of launch settings — instance type, disk, price type, region, parameters — kept in the `launch_profiles` attribute of your user metadata.

- A picked profile overrides the tool settings with every value it sets, except the docker image. Its parameters are added to the tool's.
- Pick **Tool configuration** to launch with the tool settings.
- If you have no launch profiles, the extension does not ask.

The attribute holds a JSON array, one object per profile. Release 0.16 has no GUI editor for it: set it in the metadata of the user, for example:

```json
[
    {
        "id": 1,
        "name": "GPU",
        "payload": {
            "instanceType": "p3.2xlarge",
            "hddSize": 100,
            "isSpot": false,
            "cloudRegionId": 2,
            "params": { "CP_CAP_GPU": { "type": "boolean", "value": true } }
        }
    }
]
```

`payload` takes the fields of a launch request (`POST /run`). An entry with no `name` or no `payload` is skipped.

---

## Updates and version

The extension downloaded from the platform checks every 10 minutes whether the platform has another build of it. If it has, the extension offers to install it, and then to reload the window. It offers an update once per window.

**Cloud Pipeline: Show Version** shows the version of the extension: the platform version and the commit it was built from.

**Cloud Pipeline: Check for Updates** checks the platform at once and says what it found: an update to install, that the extension is up to date, or why it cannot check. It offers an update even after you picked **Later**.

---

## Development

Node 22 or later (`build-linux.sh` builds with Node 26) and `npm ci` in this directory. `@types/node` stays at the Node of the oldest VS Code that `engines.vscode` allows, because the extension runs in the editor's own Node, not the build's. `npm run compile` builds the extension into `out/`, `npm test` builds it and runs the unit tests under `src/test/` with the Node test runner. The `vscode` module is only available inside the editor: a test of a module that imports it loads `src/test/support/registerVscodeStub` first, and the stub in `src/test/support/vscode.ts` holds the part of the API the tested code calls.
