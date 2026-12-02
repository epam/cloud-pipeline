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

The remote window opens the folder in the run's **`CP_VSCODE_WORKSPACE_DIR`** parameter, for any user, if it is an absolute path to a folder that user can open. Set it at launch, or as a default parameter of a tool, for example to open a project folder in the image. Do not point it into a mounted data storage (under `/cloud-data`): search and file watching there are very slow.

Otherwise, it opens the home folder of the user it connects as:

- **The run owner** — the folder in the run's `OWNER_HOME` environment variable. If it is not set, or cannot be read, `/home/<user name>`.
- **`root`** — `/root`.
- **Any other user** (for example, on a shared run) — `/home/<user name>`.

If `CP_VSCODE_WORKSPACE_DIR` cannot be opened, a warning says why, and the home folder opens.
