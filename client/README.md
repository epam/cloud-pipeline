# Cloud Pipeline — Web client

This directory contains the **Cloud Pipeline** browser UI: a React application (MobX, Ant Design, Webpack 4) that talks to the platform REST API.

For the full product overview, see the [repository root README](../README.md) and the [documentation](https://epam.github.io/cloud-pipeline/).

## Prerequisites

- **Node.js** — **v14** is the currently supported version for this client.
- **npm** — dependencies are managed with `package-lock.json` when present.

## Setup

From this directory:

```bash
npm install
```

Create a **`.env`** file (and optionally **`.env.development.local`**) in `client/`. The app loads these via `config/env.js` (same pattern as Create React App: `REACT_APP_*` variables are exposed to the bundle).

Typical development settings:

- **`SERVER`** — base URL of the real Cloud Pipeline deployment (for example `https://your-host/pipeline/`). `npm run serve` uses this to know where API traffic should ultimately go.
- Any other **`REACT_APP_*`** or server-side env keys your deployment expects (align with your environment and internal docs).

## Scripts

| Command | Description |
|--------|-------------|
| `npm run build` | Production build into `build/` (uses increased Node heap). |
| `npm run serve` | Production build, then serves it on **http://localhost:3000** with an API proxy to `SERVER` — see below. `npm run serve -- --skip-build` serves the existing `build/`. |
| `npm test` | Runs the unit test suite (Jest, jsdom, no network) — `src/**/*.test.{js,jsx}`, `config/**/*.test.js` and `scripts/**/*.test.js`. |
| `npm run test:watch` | The same, in watch mode. |
| `npm run test:coverage` | The same, with a coverage report under `coverage/`. |
| `npm run test:live` | Runs the live test suite — `src/**/*.live.test.js`, against a real deployment (see below). |
| `npm run lint` | ESLint on `src/`. |
| `npm run stylelint` | Stylelint on `src/**/*.css`. |
| `npm run lint:fix` / `npm run stylelint:fix` | The linters' own `--fix`, over the same files. |
| `npm run serve-build` | Serves `build/` at `/` (via `serve`), with no API proxy. |
| `npm run gui-themes-prepare` | Builds GUI theme assets. |
| `npm run gui-themes-update` | Theme development watcher. |

## Serving a production build

**`npm run serve`** builds the client with `PUBLIC_URL` set to the path of **`SERVER`** (`/pipeline` if it has none), then serves `build/` on one local port. A request for a built file gets the file; every other request — the API included — goes to `SERVER`. The bundle calls the API on its own origin, so there is no CORS to handle.

- It reads the `.env.development.local`, `.env.development`, `.env.local` and `.env` files; the build reads the production ones, as `npm run build` does.
- `PORT` — the local port, **3000** by default.
- `PROXY_BEARER_TOKEN` — sent as `Authorization: Bearer <token>` to `SERVER`.
- `PROXY_COOKIE_<NAME>` — adds `NAME=value` to the cookies sent to `SERVER`.
- `PROXY_INSECURE=1` — accepts a self-signed certificate of `SERVER`.
- Set a token or a cookie: the deployment's sign-in cookie does not reach `localhost`.
- WebSocket requests are not forwarded.

## Testing

`npm test` needs no setup and no environment file — its defaults are fixed in the test harness
itself, so a green run means the same thing on every machine.

`npm run test:live` is opt-in and runs the `src/**/*.live.test.js` tests against a real deployment,
set by **`CP_TEST_API_URL`** (and **`CP_TEST_API_TOKEN`**, if it needs one) in `.env.test.local`. This
branch has no live tests yet, so it reports "No tests found" and exits 0.
