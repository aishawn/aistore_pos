# Orithos connector runner

Read-only worker for username/password store portals. The POS owns source
configuration, encrypted credentials, schedules and run state. This process
polls the POS for a queued run, logs in to the source with the credentials
provided for that run, fetches the selected datasets and posts batches back to
the POS staging API. It never writes to the source site and never writes to the
POS ledger.

## Environment

Required:

| Variable | Meaning |
|---|---|
| `POS_BASE_URL` | Orithos POS origin, e.g. `https://skr.orithos.com.au` |
| `CONNECTOR_RUNNER_TOKEN` | Shared runner service token; must equal the POS value. If omitted, the runner reuses `SHOPFRONT_INTEGRATION_TOKEN` |

Optional:

| Variable | Default | Meaning |
|---|---|---|
| `CONNECTOR_RUNNER_POLL_SECONDS` | `5` | Idle poll interval |
| `CONNECTOR_RUNNER_REQUEST_TIMEOUT_SECONDS` | `60` | POS API request timeout |
| `CONNECTOR_RUNNER_HEARTBEAT_SECONDS` | `30` | Lease heartbeat interval (capped at 120) |
| `CONNECTOR_RUNNER_SOURCE_TIMEOUT_SECONDS` | `30` | Page/login timeout for a source |
| `CONNECTOR_RUNNER_BATCH_SIZE` | `200` | Records per POS batch (max 500) |

POS-side variables (set only in the POS service; never in Git):

| Variable | Meaning |
|---|---|
| `CONNECTOR_SECRET_KEY` | Optional base64-encoded 32-byte AES key for stored credentials. When omitted, the connector derives a dedicated subkey from `POS_API_WEBHOOK_ENCRYPTION_KEY`, `TOKEN_ENCRYPTION_KEY`, or `SHOPFRONT_INTEGRATION_TOKEN` (in that order), so no new encryption secret is required |
| `CONNECTOR_RUNNER_TOKEN` | Optional override for the shared runner service token. When omitted, `SHOPFRONT_INTEGRATION_TOKEN` is reused |
| `CONNECTOR_SCHEDULER_ENABLED` | `true` by default; set `false` to pause queueing |
| `CONNECTOR_SCHEDULER_DELAY_MS` | Scheduler poll delay, default 30000 |
| `CONNECTOR_SCHEDULER_INITIAL_DELAY_MS` | Scheduler initial delay, default 15000 |

## Run locally / tests

```powershell
cd connector-runner
python -m pytest -q
```

The POS Compose stack (root `docker-compose.yml`) includes this worker as the
`connector-runner` service. Dokploy builds it together with the POS app on the
same Compose network; the worker calls `http://backend:8080` and receives the
existing `SHOPFRONT_INTEGRATION_TOKEN` from the Compose environment. No new
secret or separate Dokploy service is required. The container exposes
`GET /healthz` internally on port 8000 and needs outbound access to the POS
API and to the approved source sites; no inbound public route is required.

```powershell
docker build -t orithos-connector-runner .
docker run --rm -p 8000:8000 `
  -e POS_BASE_URL=https://skr.orithos.com.au `
  -e CONNECTOR_RUNNER_TOKEN=replace-me `
  orithos-connector-runner
```

## Adapter contract

The POS manifest at `pos-api/src/main/resources/connector/adapters.json`
describes the only adapter currently implemented here: `generic-portal`
version `1`.

- `http-session`: GET the login page, post its form including hidden inputs
  (CSRF tokens) with the configured username/password field names, then fetch
  configured pages with the session cookie. Data can be JSON or HTML tables.
- `browser-session`: Playwright Chromium logs in with CSS selectors and reads
  rendered HTML or JSON responses. Use this for JavaScript-heavy portals.
- Datasets: `products`, `inventory`, `sales` (JSON sale line items supported).
- Pagination: page-number query parameter only
  (`{"mode":"page","param":"page","start":1,"maxPages":10}`).
- Fields: canonical field names mapped to dotted JSON paths (JSON) or CSS
  selectors / numeric column indexes (HTML). `externalId` is required; rows
  without it are skipped, and a page with rows but no `externalId` fails with
  `SELECTOR_CHANGED`.

A new site family that the generic adapter cannot express needs a new adapter
module (and manifest entry) rather than an arbitrary script entered in the UI.

## Safety

- Only `https` source URLs are allowed. Hostnames are resolved before each HTTP
  request, redirects are re-validated, and private, loopback, link-local,
  multicast and reserved addresses are refused. Browser requests are checked
  one by one through a route guard.
- Credentials and cookies stay in process memory for the duration of one run;
  nothing is written to disk. Logs contain run ids, error codes and types, not
  credentials or page content.
- A run stops with `ACTION_REQUIRED` on a CAPTCHA, multi-factor or similar
  verification challenge. No bypass is attempted.
- Each dataset summary carries `complete`. Pagination stopped at `maxPages`
  without reaching an empty page is `complete=false`; only complete inventory
  snapshots can be applied to stock.
- The adapter only issues read requests. It never submits a store action,
  order, price or stock change.
- The URL policy's `allow_private`/`allow_http` test switches exist for local
  fixture tests only and are never exposed as environment variables.
