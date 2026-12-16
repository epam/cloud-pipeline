const os = require('os');
const fs = require('fs');
const path = require('path');
const { readUserSettings } = require('./read-user-settings');
const logger = require('../shared-logger');
const { wrapSecure, wrapValue } = require('../utilities/helpers');

module.exports = async function readGlobalConfiguration() {
  const pipeCliConfig = path.join(os.homedir(), '.pipe/config.json');
  if (fs.existsSync(pipeCliConfig)) {
    try {
      const buffer = fs.readFileSync(pipeCliConfig);
      const config = JSON.parse(buffer.toString());
      if (config.api && config.access_key) {
        logger.log(`pipe cli configuration API=${wrapValue(config.api)} TOKEN=${wrapSecure(config.access_key)}`);
        const userSettings = await readUserSettings(config.api, config.access_key);
        if (userSettings && !userSettings.server) {
          // the API answers an error for a preference that is not set
          return undefined;
        }
        if (userSettings) {
          return {
            ignoreCertificateErrors: true,
            updatePermissions: false,
            username: userSettings.userName,
            password: config.access_key,
            server: userSettings.server,
            api: config.api,
          };
        }
      }
      return {
        password: config.access_key,
        username: 'pipe cli user',
        api: config ? config.api : undefined,
      };
    } catch (e) {
      logger.error(`Error reading pipe-cli configuration at path ${pipeCliConfig}: ${e.message}`);
      return undefined;
    }
  } else {
    logger.log(`No pipe-cli configuration fount at path ${pipeCliConfig}`);
  }
  return undefined;
};
