const { ipcMain, shell } = require('electron');
const ipcMessage = require('../common/ipc-message');
const ssoSignIn = require('../../shared/api/sso-sign-in');
const { davServerForUser, readUserSettings } = require('../../shared/configuration/read-user-settings');

/**
 * @param {{configuration: Configuration}} bridgeOptions
 */
module.exports = function build(bridgeOptions) {
  const {
    configuration,
  } = bridgeOptions;
  if (!configuration) {
    throw new Error('Configuration is required to build bridge for it');
  }
  async function getConfiguration() {
    await configuration.initialize();
    return Promise.resolve({
      api: configuration.api,
      server: configuration.server,
      user: configuration.username,
      password: configuration.password,
      authMode: configuration.authMode,
      version: configuration.version,
      componentVersion: configuration.componentVersion,
      ignoreCertificateErrors: configuration.ignoreCertificateErrors,
      updatePermissions: configuration.updatePermissions,
      ftp: configuration.ftpServers,
      appName: configuration.name,
      logsEnabled: configuration.logsEnabled,
      displaySettings: configuration.displaySettings,
      displayBucketSelection: configuration.displayBucketSelection,
    });
  }

  async function saveConfiguration(newConfiguration) {
    const {
      user,
      username = user,
    } = newConfiguration || {};
    configuration.save({
      username,
      ...newConfiguration,
    });
    return Promise.resolve(true);
  }

  let signInController;

  function cancelSignIn() {
    if (signInController) {
      signInController.abort();
      signInController = undefined;
    }
  }

  /**
   * Signs in in the browser and returns the form values it fills in;
   * nothing is saved until the user saves the configuration.
   * @param {{api: string, server: string?, ignoreCertificateErrors: boolean?}} options
   * @returns {Promise<{user: string, password: string, server: string}|undefined>}
   * undefined if the sign-in was cancelled
   */
  async function signIn(options = {}) {
    const {
      api,
      server,
      ignoreCertificateErrors,
    } = options;
    cancelSignIn();
    const controller = new AbortController();
    signInController = controller;
    const rejectUnauthorized = !ignoreCertificateErrors;
    try {
      const token = await ssoSignIn({
        api,
        rejectUnauthorized,
        signal: controller.signal,
        openURL: (url) => shell.openExternal(url),
      });
      const { userName, server: davServer } = (
        await readUserSettings(api, token, { rejectUnauthorized })
      ) || {};
      if (!userName) {
        throw new Error('Error fetching the name of the signed in user');
      }
      controller.signal.throwIfAborted();
      return {
        user: userName,
        password: token,
        server: davServer || davServerForUser(server, userName),
      };
    } catch (error) {
      if (controller.signal.aborted) {
        return undefined;
      }
      throw error;
    } finally {
      if (signInController === controller) {
        signInController = undefined;
      }
    }
  }

  ipcMain.handle('getConfiguration', ipcMessage(getConfiguration));
  ipcMain.handle('saveConfiguration', ipcMessage(saveConfiguration));
  ipcMain.handle('signIn', async (event, ...options) => {
    const { sender } = event;
    // stop waiting for the browser once the configuration window is closed
    sender.once('destroyed', cancelSignIn);
    try {
      return await ipcMessage(signIn)(event, ...options);
    } finally {
      sender.removeListener('destroyed', cancelSignIn);
    }
  });
  ipcMain.handle('cancelSignIn', ipcMessage(async () => cancelSignIn()));
};
