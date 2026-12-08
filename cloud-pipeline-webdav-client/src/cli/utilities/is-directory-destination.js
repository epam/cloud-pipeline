/**
 * A destination is a directory when its path ends with a separator, or when it is an existing
 * directory: then the source goes into it, as with "cp" and "mv".
 * @param {FileSystemInterface} destination
 * @param {string} destinationPath
 * @returns {Promise<boolean>}
 */
module.exports = async function isDirectoryDestination(destination, destinationPath = '') {
  if (/[/\\]$/.test(destinationPath)) {
    return true;
  }
  try {
    return (await destination.exists(destinationPath))
      && (await destination.isDirectory(destinationPath));
  } catch (_) {
    return false;
  }
};
