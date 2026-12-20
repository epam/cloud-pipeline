const apiBaseRequest = require('../api/api-base-request');
const logger = require('../shared-logger');
const { wrapValue } = require('../utilities/helpers');

/**
 * Replaces the part of a WebDAV URL after "/webdav/" with the user name, e.g.
 * https://example.com:443/webdav/auth-sso/ -> https://example.com:443/webdav/USER1
 * @param {string} url
 * @param {string} userName
 * @returns {string}
 */
function davServerForUser(url, userName) {
  const result = /\/webdav\/(.*)$/i.exec(url || '');
  if (!result || !userName) {
    return url;
  }
  return `${url.substr(0, result.index)}/webdav/${userName}`;
}

/**
 * Reads the name of the token's user (`whoami`) and the user's WebDAV server
 * (from the `base.dav.auth.url` preference).
 * @param {string} api
 * @param {string} token
 * @param {ApiRequestOptions} [requestOptions]
 * @returns {Promise<{userName: string, server: string?}|undefined>}
 */
async function readUserSettings(api, token, requestOptions = {}) {
  const options = { ...requestOptions, token };
  const whoAmI = await apiBaseRequest(api, 'whoami', options);
  if (!whoAmI) {
    return undefined;
  }
  const { userName } = whoAmI;
  logger.log(`USER=${wrapValue(userName)}`);
  logger.log('fetching base.dav.auth.url preference');
  let davAuthUrl;
  try {
    davAuthUrl = await apiBaseRequest(api, 'preferences/base.dav.auth.url', options);
  } catch (error) {
    logger.error(`Error fetching base.dav.auth.url preference: ${error.message}`);
  }
  if (!davAuthUrl) {
    logger.log('NO base.dav.auth.url preference');
    return { userName };
  }
  const { value } = davAuthUrl;
  logger.log(`base.dav.auth.url=${wrapValue(value)}`);
  const server = davServerForUser(value, userName);
  logger.log(`SERVER=${wrapValue(server)}`);
  return { userName, server };
}

module.exports = {
  davServerForUser,
  readUserSettings,
};
