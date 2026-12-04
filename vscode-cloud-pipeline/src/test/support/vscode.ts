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

/**
 * Stands in for the `vscode` module, which exists only inside the editor, once
 * `registerVscodeStub` is loaded. Holds only the part of the API the tested code calls,
 * records the commands it executes, the messages and quick picks it shows, and answers the quick
 * picks as a test asks.
 */

export const executedCommands: unknown[][] = [];
export const shownWarnings: string[] = [];
export const shownMessages: { kind: 'info' | 'error'; message: string; items: string[] }[] = [];
export const shownQuickPicks: { placeHolder?: string; labels: string[] }[] = [];
/** The label the user picks in each next quick pick, in order; `undefined` closes the quick pick. */
export const quickPickAnswers: (string | undefined)[] = [];
/** The button the user clicks in each next information message, in order; `undefined` closes it. */
export const messageAnswers: (string | undefined)[] = [];

/** Forgets what was shown and executed, and the answers not used. */
export function resetStub(): void {
  for (const list of [executedCommands, shownWarnings, shownMessages, shownQuickPicks, quickPickAnswers, messageAnswers]) {
    list.length = 0;
  }
}

function pick<T extends { label: string }>(items: readonly T[], placeHolder?: string): T | undefined {
  shownQuickPicks.push({ placeHolder, labels: items.map((i) => i.label) });
  const label = quickPickAnswers.shift();
  if (label === undefined) {
    return undefined;
  }
  const item = items.find((i) => i.label === label);
  if (!item) {
    throw new Error(`No "${label}" to pick in: ${items.map((i) => i.label).join(', ')}`);
  }
  return item;
}

export const ProgressLocation = { Notification: 15 };

/** The editor the code runs in; a test may change it. */
export const env = {
  appName: 'Visual Studio Code',
  uriScheme: 'vscode',
};

/** Settings, by full key (`cloudPipeline.sshHostAliasPrefix`); a key that is not here is not set. */
export const settings: Record<string, unknown> = {};

export const workspace = {
  getConfiguration(section: string): { get<T>(key: string): T | undefined } {
    return { get: <T>(key: string) => settings[`${section}.${key}`] as T | undefined };
  },
};

export const Uri = {
  from(components: { scheme: string; authority?: string; path?: string }): object {
    return { ...components };
  },
  file(path: string): { scheme: string; path: string } {
    return { scheme: 'file', path };
  },
};

export const commands = {
  async executeCommand(...args: unknown[]): Promise<undefined> {
    executedCommands.push(args);
    return undefined;
  },
};

export const window = {
  async showQuickPick<T extends { label: string }>(
    items: readonly T[],
    options?: { placeHolder?: string }
  ): Promise<T | undefined> {
    return pick(items, options?.placeHolder);
  },

  createQuickPick<T extends { label: string }>() {
    let accept = (): void => undefined;
    let hide = (): void => undefined;
    const quickPick = {
      items: [] as readonly T[],
      placeholder: undefined as string | undefined,
      matchOnDetail: false,
      selectedItems: [] as readonly T[],
      activeItems: [] as readonly T[],
      onDidAccept(listener: () => void) {
        accept = listener;
      },
      onDidHide(listener: () => void) {
        hide = listener;
      },
      show() {
        const item = pick(quickPick.items, quickPick.placeholder);
        if (item) {
          quickPick.selectedItems = [item];
          accept();
        } else {
          hide();
        }
      },
      dispose() {
        return undefined;
      },
    };
    return quickPick;
  },

  async withProgress<R>(_options: unknown, task: (progress: { report(value: unknown): void }) => Promise<R>): Promise<R> {
    return task({ report: () => undefined });
  },

  async showInformationMessage(message: string, ...items: string[]): Promise<string | undefined> {
    shownMessages.push({ kind: 'info', message, items });
    return messageAnswers.shift();
  },

  async showErrorMessage(message: string, ...items: string[]): Promise<string | undefined> {
    shownMessages.push({ kind: 'error', message, items });
    return undefined;
  },

  /** As in the editor, settles only when the user closes the warning: here, never. */
  showWarningMessage(message: string): Promise<undefined> {
    shownWarnings.push(message);
    return new Promise(() => undefined);
  },
};
