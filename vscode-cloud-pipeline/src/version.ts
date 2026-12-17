// build-linux.sh writes the platform version and the extension's last commit into these two lines.
export const EXTENSION_VERSION = '0.0.0';
export const COMPONENT_VERSION = '0000000000000000000000000000000000000000';

/** `<platform version>.<commit>`, the commit cut to `hashLength` characters, if it is given. */
export function versionText(hashLength?: number): string {
  return `${EXTENSION_VERSION}.${hashLength === undefined ? COMPONENT_VERSION : COMPONENT_VERSION.slice(0, hashLength)}`;
}
