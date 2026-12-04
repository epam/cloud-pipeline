import * as net from 'net';

/** Thrown when the EDGE proxy rejects a CONNECT request with HTTP 401 or 407. */
export class TunnelProxyAuthError extends Error {
  constructor(public readonly statusCode: number, message: string) {
    super(message);
    this.name = 'TunnelProxyAuthError';
  }
}

/** How to reach port 22 of a run: through the EDGE (HTTP CONNECT), or directly to the pod IP. */
export type TunnelRoute =
  | { kind: 'edge'; edgeHost: string; edgePort: number; host: string; port: number }
  | { kind: 'direct'; host: string; port: number };

/** Basic auth of the CONNECT request: the user name and the access key. */
export interface ProxyCredentials {
  user: string;
  password: string;
}

const CONNECT_TIMEOUT_MS = 30000;

function base64Basic(user: string, pass: string): string {
  return Buffer.from(`${user}:${pass}`, 'utf8').toString('base64');
}

const HEADER_END = Buffer.from('\r\n\r\n');

export function httpProxyTunnelConnect(
  proxyHost: string,
  proxyPort: number,
  targetHost: string,
  targetPort: number,
  proxyAuthUser: string,
  proxyAuthPassword: string,
  connectionTimeoutMs = CONNECT_TIMEOUT_MS
): Promise<net.Socket> {
  return new Promise((resolve, reject) => {
    const sock = net.createConnection({ host: proxyHost, port: proxyPort }, () => {
      const auth = base64Basic(proxyAuthUser, proxyAuthPassword);
      const req =
        `CONNECT ${targetHost}:${targetPort} HTTP/1.0\r\n` +
        `Proxy-Authorization: Basic ${auth}\r\n` +
        `\r\n`;
      sock.write(req);
    });

    const timer = setTimeout(() => {
      sock.destroy();
      reject(new Error('CONNECT timeout'));
    }, connectionTimeoutMs);

    let buf = Buffer.alloc(0);
    const onData = (chunk: Buffer) => {
      buf = Buffer.concat([buf, chunk]);
      const headerEnd = buf.indexOf(HEADER_END);
      if (headerEnd < 0) {
        return;
      }
      clearTimeout(timer);
      sock.off('data', onData);
      sock.pause();
      const head = buf.subarray(0, headerEnd).toString('utf8');
      const statusMatch = head.match(/HTTP\/1\.\d\s+(\d+)/);
      const statusCode = statusMatch ? parseInt(statusMatch[1], 10) : 0;
      if (statusCode === 401 || statusCode === 407) {
        sock.destroy();
        reject(new TunnelProxyAuthError(statusCode, `CONNECT auth failed (${statusCode}): ${head.slice(0, 300)}`));
        return;
      }
      if (statusCode !== 200) {
        sock.destroy();
        reject(new Error(`CONNECT failed: ${head.slice(0, 300)}`));
        return;
      }
      // The SSH server speaks first: its banner may come in the same packet as the CONNECT reply.
      const rest = buf.subarray(headerEnd + HEADER_END.length);
      if (rest.length > 0) {
        sock.unshift(rest);
      }
      resolve(sock);
    };
    sock.on('data', onData);
    sock.on('error', (e) => {
      clearTimeout(timer);
      reject(e);
    });
  });
}

export function directConnect(host: string, port: number, connectionTimeoutMs = CONNECT_TIMEOUT_MS): Promise<net.Socket> {
  return new Promise((resolve, reject) => {
    const sock = net.createConnection({ host, port }, () => {
      // The timeout is for the connect only: an idle SSH session must not be cut.
      sock.setTimeout(0);
      resolve(sock);
    });
    sock.setTimeout(connectionTimeoutMs, () => {
      sock.destroy();
      reject(new Error('Direct connect timeout'));
    });
    sock.on('error', reject);
  });
}

/** Opens one TCP stream to port 22 of the run along `route`; the credentials are used for the EDGE only. */
export function openTunnelSocket(route: TunnelRoute, credentials: ProxyCredentials | null): Promise<net.Socket> {
  if (route.kind === 'direct') {
    return directConnect(route.host, route.port);
  }
  if (!credentials) {
    return Promise.reject(new TunnelProxyAuthError(401, 'Not signed in, or the session has expired'));
  }
  return httpProxyTunnelConnect(
    route.edgeHost,
    route.edgePort,
    route.host,
    route.port,
    credentials.user,
    credentials.password
  );
}

export function parseEdgeUrl(externalUrl: string): { host: string; port: number } {
  let u: URL;
  try {
    u = new URL(externalUrl);
  } catch {
    u = new URL(externalUrl.startsWith('http') ? externalUrl : `https://${externalUrl}`);
  }
  const host = u.hostname;
  const port = u.port ? parseInt(u.port, 10) : u.protocol === 'https:' ? 443 : 80;
  if (!host) {
    throw new Error('Invalid EDGE URL');
  }
  return { host, port };
}
