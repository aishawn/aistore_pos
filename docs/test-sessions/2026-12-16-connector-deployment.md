# Test Session: 2026-12-16 connector deployment

## Session metadata

| Field | Value |
|---|---|
| Session ID | `2026-12-16-connector-deployment` |
| Started / timezone | 2026-12-16, Asia/Shanghai |
| Operator | coding agent |
| Branch | `main` |
| Source SHA | `b8f74741d18d4f0308f51faac9eafbb2f070c5de` |
| Runtime SHA | `b8f74741d18d4f0308f51faac9eafbb2f070c5de` (frontend and backend) |
| Environment | online deployment verification + authenticated read-only API |
| Database | migrations executed by the POS deployment; no direct database query |
| Real business writes | 0 |

## Suites executed

| Suite ID | Test command or workflow | Result | Evidence | Notes/blocker |
|---|---|---|---|---|
| `DEPLOY-001` | Dokploy POS Compose deployment for `b8f74741` | PASS (Done) | Dokploy deployment log and status | earlier `17a78e51` / `4085d03e` build failure fixed; see progress |
| `DEPLOY-002` | `GET https://skr.orithos.com.au/api/public/version` | PASS | response JSON | frontend and backend both report `b8f74741...` |
| `DEPLOY-003` | Dokploy container list and connector-runner logs | PASS | container `running (healthy)`; repeated `claim HTTP/1.1 200` | 5-second poll observed; no source run yet |
| `DEPLOY-004` | Authenticated read-only `GET /api/integrations/connectors/sources` | PASS with INFO | HTTP 200, code 0, source count 0 | no real source configured; real-source sync NOT RUN |

## Summary

- Passed: deployment completion, runtime SHA identity, runner container health, runner-to-POS authentication, connector admin API reachability.
- Blocked: no real source site/account is configured, so a real test connection, scheduled fetch, mapping and inventory import cannot be exercised yet.
- Failed: none in the final deployment.
- Not run: real-source scraping, scheduled sync, mapping/import against live data, sales/price import.
- Business impact: none; only deployment and read-only admin queries; 0 business writes.

## Follow-up

1. In Settings → Integrations add the first authorized source site, account, datasets and interval; run Test connection, then Enable.
2. Exercise one manual sync and one scheduled sync; verify staged counts and the complete-snapshot inventory import.
3. Keep sales and product price/tax import out of this acceptance until their own mapping/completeness/access-control design is implemented.

## Evidence rules

- No credentials, tokens, cookies or connection strings are recorded here.
- Runtime identity is from the public version endpoint and Dokploy deployment log; container health is from Dokploy's container list; claim success is from the connector-runner container log.
