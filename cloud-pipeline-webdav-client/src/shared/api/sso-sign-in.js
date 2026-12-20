const crypto = require('crypto');
const { setTimeout: sleep } = require('timers/promises');
const apiBaseRequest = require('./api-base-request');
const ApiError = require('./api-error');
const logger = require('../shared-logger');

// The same limits as `pipe configure --login`: poll every 5 seconds for 10 minutes
const POLL_INTERVAL_SECONDS = 5;
const POLL_ATTEMPTS = 120;
const TRANSIENT_ERROR_CODES = ['ECONNRESET', 'ECONNREFUSED', 'ETIMEDOUT', 'EAI_AGAIN'];

function isTransient(error) {
  return TRANSIENT_ERROR_CODES.includes(error.code)
    || error.message === 'Timeout'
    // not a JSON answer, e.g. an error page of a proxy while the API restarts
    || error instanceof SyntaxError;
}

function generatePKCEPair() {
  const codeVerifier = crypto.randomBytes(64).toString('base64url');
  const codeChallenge = crypto.createHash('sha256').update(codeVerifier).digest('base64url');
  return { codeVerifier, codeChallenge };
}

function buildSignInURL(api, codeChallenge) {
  const url = new URL('access/auth', api.endsWith('/') ? api : `${api}/`);
  // the URL is opened by the system, and the API is only called over https
  if (url.protocol !== 'https:') {
    throw new Error(`API Server shall be an https URL: ${api}`);
  }
  url.searchParams.set('code_challenge', codeChallenge);
  url.searchParams.set('code_challenge_method', 'S256');
  return url.toString();
}

/**
 * Signs in the way `pipe configure --login` does: opens the API's sign-in page
 * (the user passes SSO there), waits for the authorization code and exchanges it for a token.
 * @param {Object} options
 * @param {string} options.api - API Server URL
 * @param {function(string):Promise<*>} options.openURL - opens the sign-in page in the browser
 * @param {boolean} [options.rejectUnauthorized]
 * @param {AbortSignal} [options.signal] - aborts waiting for the sign-in
 * @returns {Promise<string>} access token
 */
module.exports = async function ssoSignIn(options) {
  const {
    api,
    openURL,
    rejectUnauthorized,
    signal,
  } = options;
  if (!api) {
    throw new Error('API Server is not specified');
  }
  const { codeVerifier, codeChallenge } = generatePKCEPair();
  const signInURL = buildSignInURL(api, codeChallenge);
  logger.log(`Opening sign-in page ${signInURL}`);
  await openURL(signInURL);
  for (let attempt = 0; attempt < POLL_ATTEMPTS; attempt += 1) {
    // eslint-disable-next-line no-await-in-loop
    await sleep(POLL_INTERVAL_SECONDS * 1000, undefined, { signal });
    let code;
    try {
      // eslint-disable-next-line no-await-in-loop
      ({ code } = (await apiBaseRequest(
        api,
        `access/code?code_challenge=${encodeURIComponent(codeChallenge)}`,
        { rejectUnauthorized },
      )) || {});
    } catch (error) {
      // e.g. the API refused (the code was already issued) or the certificate is not trusted:
      // waiting longer will not help
      if (error instanceof ApiError || !isTransient(error)) {
        throw error;
      }
      logger.error(`Error checking the sign-in, retrying: ${error.message}`);
    }
    if (code) {
      signal?.throwIfAborted();
      // eslint-disable-next-line no-await-in-loop
      const { token } = (await apiBaseRequest(
        api,
        `access/token?code_verifier=${encodeURIComponent(codeVerifier)}&code=${encodeURIComponent(code)}`,
        { rejectUnauthorized },
      )) || {};
      if (!token) {
        throw new Error('Access is denied');
      }
      logger.log('Sign-in completed');
      return token;
    }
  }
  throw new Error('Sign-in was not completed in the browser in 10 minutes. Please try again.');
};
