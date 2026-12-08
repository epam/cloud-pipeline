const path = require('path');
const sharedLogger = require('../../shared/shared-logger');
const adapterTypes = require('../../shared/file-system-adapters/types');

/**
 * @param {string} itemPath
 * @param {FileSystemAdapter[]} adapters
 * @returns {Promise<{path: string, adapter: FileSystemAdapter}>}
 */
module.exports = async function getPathInfo(itemPath, adapters = []) {
  const webdav = adapters.find((a) => a.type === adapterTypes.webdav);
  const local = adapters.find((a) => a.type === adapterTypes.local);
  if (/^dav:\/\//i.test(itemPath) && !webdav) {
    sharedLogger.error(`WebDAV is not configured, path: ${itemPath}`);
    throw new Error(`WebDAV is not configured: cannot access ${itemPath}`);
  }
  if (/^dav:\/\//i.test(itemPath) && webdav) {
    const relative = itemPath.slice('dav:/'.length);
    return {
      adapter: webdav,
      path: relative === '/' ? '' : relative,
    };
  }
  if (/^ftp:\/\//i.test(itemPath)) {
    const [, root] = /^ftp:\/\/([^/]+)\//.exec(itemPath) ?? [];
    const ftpAdapters = adapters.filter((a) => a.type === adapterTypes.ftp);
    const rootLowerCased = (root || '').toLowerCase();
    // "<host>:<port>" picks the server with that port; "<host>" alone, the first one on that host
    const ftpAdapter = root && (
      ftpAdapters.find((a) => `${(a.url || '').toLowerCase()}:${a.port}` === rootLowerCased)
      || ftpAdapters.find((a) => (a.url || '').toLowerCase() === rootLowerCased)
    );
    if (!ftpAdapter || !root) {
      sharedLogger.error(`Ftp adapter not found for path: ${itemPath}`);
      throw new Error(`Ftp adapter not found for path: ${itemPath}`);
    }
    const relative = itemPath.slice('ftp://'.length + root.length);
    return {
      adapter: ftpAdapter,
      path: relative,
    };
  }
  if (local) {
    const resolved = path.resolve(process.cwd(), itemPath);
    // "." and a path ending with a separator are directories: path.resolve drops the separator
    const directory = itemPath === '.' || /[/\\]$/.test(itemPath);
    return {
      adapter: local,
      path: directory && !/[/\\]$/.test(resolved) ? resolved.concat('/') : resolved,
    };
  }
  sharedLogger.error(`Adapter not found for path: ${itemPath}`);
  throw new Error(`Adapter not found for path: ${itemPath}`);
};
