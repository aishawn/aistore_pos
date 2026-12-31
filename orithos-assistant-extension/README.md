# Orithos Assistant for POS

**Orithos AI in Chrome's side panel — for retailers who are not ready to migrate their POS.**

This is the v0.5.11 Chrome extension. It puts the same Orithos assistant behind
`orithos.com.au/assistant` beside the checkout your team already uses. Keep your POS,
sign in with your Orithos store, ask about sales, stock and what needs attention next.
The extension is a read-only view: it does not change stock, prices or sales, and it
does not read the POS page.

![Legacy POS beside the Orithos Assistant side panel](docs/media/legacy-pos-with-orithos-assistant.png)

> The legacy POS above is a local test fixture. The right-hand panel is the real
> extension UI. The demo store/account labels in the concept image are illustrative.

## What works in v0.5.11

- **Chrome side panel** that opens from the toolbar and stays beside your POS.
- **Fast first run**: the first screen offers **Create my AI workspace** (opens the hosted
  Orithos onboarding with a state nonce, then hands the new store session back to the
  extension) or the existing-store sign-in fallback. The hosted page creates an AI-only
  workspace, suggests an editable store subdomain, checks it, and sends only the
  store-scoped session back to this extension. The same onboarding tab is then bootstrapped
  into the new store and lands on `/connections`, so **Connect my POS** opens an already
  signed-in data-connections page instead of a login screen.
- **Report first, questions next**: the first usable moment is now a deterministic owner
  snapshot, not a one-day chat preview. The side panel reads `/api/ai/first-look` and shows
  latest imported business day takings (incl. GST), sales count, average sale, top sellers,
  stock-on-record warnings, a missing-cost note and the wait for the full picture. The
  same report appears automatically at `/ai#first-report`. It uses no LLM and never
  extrapolates gross profit from missing costs.
- **Honest wait for Q&A**: during the snapshot state all starter prompts are hidden. If the
  owner types a question, the backend does not call the model or store a fake answer. It
  replies with the estimated remaining backfill window (for example "about 5-8 more
  minutes"), why the question cannot be answered from one day yet, and when to ask again.
  The estimate is derived from the managed backfill's real start timestamp and is omitted
  if it is stalled or unknown. Only when the full trial starts do the detailed 30-day
  report and normal answers unlock.
- **Real Orithos AI answers after full readiness**: store-label normalization, the tenant
  token API, scoped `POST /api/ai/assistant`, token refresh, transient retry and session
  expiry handling. Starter prompts stay hidden until full-history access is allowed; the
  deep reorder prompt waits for the full comparison window.
- **Background sync you can leave**: the panel shows the two sync stages and the measured
  sales-coverage window. A Chrome alarm checks in the background, sets `NEW` when the first
  snapshot report is ready and `90d` when the full report is ready. Two local notifications
  per store cover the snapshot and the full 90-day report.
- **First 30-day report**: after the full trial starts, the AI home assembles a report from
  real imported facts (revenue, transactions, average sale, top sellers, stock and an honest
  data-limits section). Missing cost data is shown as unavailable margin advice, never as an
  estimated profit. The extension's "Open your first report" action opens this report in the
  signed-in store.
- **Answers you can scan**: sales, weekly product rankings and replenishment answers are
  now rendered as structured briefs instead of a raw paragraph. The important figure or
  first action leads; missing profit, partial/incomplete data and data gaps are called
  out visibly; scope and the original wording stay one click away under a disclosure.
  Duplicate lists and tables are removed. Other answers keep the safe Markdown/table
  fallback, with provenance and typed, allowlisted Orithos **Open …** actions.
- **Shortage and follow-up coverage**: plain questions such as “最近缺什么货？” and
  “哪些商品库存偏低？” now route deterministically to the shared replenishment workflow,
  returning the grounded restock brief and `/stock/replenishment` CTA instead of a stock
  summary or an “unsupported query” reply. Exclusion follow-ups such as “除了那些负数的”
  explicitly acknowledge that negative stock is a data anomaly excluded from quantities.
  Chinese replies keep their data-gap counts, date window, timestamps and scope in the
  brief. The routing and brief live in the shared POS assistant backend, so the POS
  `/assistant` page and the extension both use the same facts and policy.
- **Voice input at the composer**: a microphone beside the message box records a short
  take (including automatic end-of-speech), transcribes it through the same
  `/api/ai/transcribe` endpoint used by the in-POS assistant, then appends the text to
  the editable draft — never auto-sent. Tap again to finish, or **Cancel** to drop it.
  Clear, dismissible errors cover denied microphone access, no speech and transcription
  not being enabled for the store. When cloud transcription is unavailable, Chrome's
  Web Speech API is used where supported; otherwise the mic is disabled with an
  explanation. If microphone access has not yet been granted, pressing the mic opens a
  regular extension tab where Chrome can show its permission prompt. Once you choose
  **Allow**, cloud recording starts in the side panel and the tab closes by itself; for
  the Web Speech fallback, permission and the one-time recognition run in that tab and
  the transcript is returned to the side panel's editable draft. Blocked, closed and
  retry states each offer a specific next step, and a blocked prompt never discards the
  typed draft. No new host permission is requested.
- **A calmer panel**: the duplicate Orithos logo/name in the chat header is gone.
  Store context, read-only provenance, **New chat** and the account control now share
  one compact bar, keeping more room for the answer. The return-to-POS bar no longer
  competes with the conversation, and touch targets, focus rings, reduced-motion and
  320px layouts were tightened.
- **Store pages and return path**: an action opens/focuses the allowlisted page on the
  signed-in store's canonical origin. The original POS tab is remembered; the panel shows
  **Return to my POS**, and the new tab never replaces the POS tab. Settings has a
  **POS data connections** shortcut using the same path.
- **Opt-in POS launcher**: an `Ask Orithos` pill on the bottom-right of only the sites
  you enable. Optional host permission per origin, persisted via Chrome's dynamic
  content-script registration, removable in one click. After the first successful answer
  on an eligible POS site the panel offers the button just-in-time instead of prompting
  at install.
- **Two languages**, English and 简体中文, persisted locally. Answer style (concise /
  standard / detailed) is also selectable.
- **Narrow and dark**: usable down to a 320px side panel, with `prefers-color-scheme:
  dark`, focus-visible states, reduced-motion support and keyboard operation.
- **Privacy boundaries**: the password is used only for sign-in / server-side onboarding
  exchange and is never stored; access/refresh tokens and chats live in `chrome.storage.session`
  (cleared on sign-out and Chrome restart); no page-content scraping, analytics or
  remote code.
- **Retry-safe turns**: one question keeps one `clientTurnId` across transport retries.
  If the answer arrived but the response was lost, a retry receives the original answer
  from the backend instead of calling the model or saving the chat twice. A pending turn
  survives a side-panel reload. A second tab in the same store waits for or adopts that
  turn instead of executing it twice; sign-out cancels local retry ownership.
- **Sign-out clears the server session too**: when reachable, sign-out revokes the current
  refresh token at the store before clearing local credentials and chat. This is
  best-effort: an offline or already-expired session still clears locally.

## Install the pilot build (unpacked)

1. Download
   [`dist/orithos-assistant-extension-0.5.11.zip`](dist/orithos-assistant-extension-0.5.11.zip)
   (or the copy at `orithos.com.au/downloads/orithos-assistant-extension-0.5.11.zip` after
   the new artifact is uploaded), then unzip it. The archive root contains
   `manifest.json`; do not nest it under an extra `extension/` folder.
2. Open `chrome://extensions`, enable **Developer mode**, choose **Load unpacked** and
   select the unzipped folder that contains `manifest.json`.
3. Pin **Orithos Assistant for POS** and click its icon on any POS tab. The side panel
   opens.
4. New users choose **Create my AI workspace** and finish the 2-step hosted set-up
   (store + sign-in) in the new tab — the panel reconnects automatically through the
   state-bound handoff, and the tab continues into the authenticated store `/connections`
   page. Existing users choose **I already have an Orithos store** and
   sign in with the store address, username and password.
5. Optional: open the avatar/settings sheet → **Button on your POS** → **Add button to
   this site**. Chrome asks for access to that origin only. The pill then appears on
   that POS site and returns on page reload.

Requires Chrome/Chromium 116 or newer. Chrome Web Store publication is not part of
this pilot; the brand-site download is an unpacked developer-mode build.

## Prerequisites and honest limits

- You need an **Orithos store account** with assistant access. For a retailer still on
  another POS, that normally means an **AI-only Orithos workspace** whose store data
  (products, stock, sales) has been connected read-only. Supported connections depend
  on the POS; the extension does not itself log in to, scrape or import your POS.
- If no store data is connected, the assistant can only say what Orithos knows. It
  must not be sold as "works with any POS" or as a data-import connector.
- Answers come from the existing Orithos backend and the same permissions / data scope
  as the web assistant. The extension adds presentation and convenience, not a new AI
  service or a wider data grant.
- The extension sends **your question + Orithos session** only. Voice audio is sent
  only after you press the microphone, to your store's `/api/ai/transcribe` endpoint
  (or handled by Chrome's browser speech facility when that is the available fallback).
  It does **not** send the visible POS page or its data. "Analyse this POS screen" is a
   future, explicit opt-in feature, not part of v0.5.6.
- Navigation answers can say "Opened…" in the server text; the panel rewrites that
  wording to "… is ready to open in Orithos" and gives a real **Open …** button, which
  opens the tenant page in a new tab. The side panel never navigates your POS tab.
- No streaming responses, full server-side chat history, multi-store switching or
  full history parity with the in-POS assistant in this build. Chats are kept for the
  browser session only. Voice input requires microphone access and a working
  transcription path (store cloud STT, or browser Web Speech as fallback).
- The new-store onboarding and `/assistant/start` API are live on the brand site and were
  verified end-to-end on 2026-12-26. If that route is rolled back, **Create my AI workspace**
  navigates to the missing page; the existing-store path remains available.
- Multi-store switching, a server-issued extension-specific revocable grant, and a
  verified custom-domain allowlist are designed in
  [`docs/ONBOARDING_AND_STORE_BINDING.md`](docs/ONBOARDING_AND_STORE_BINDING.md) but are
  not part of this build. Store identity is already server-authoritative through the
  token + canonical tenant origin; the extension never binds data access to a tab URL.

## How it relates to `orithos.com.au/assistant`

The brand-site page at [`/assistant`](https://orithos.com.au/assistant) is the web
entry point: it takes a store address, validates it in the brand site, then redirects
to the existing tenant assistant (`https://<store>.orithos.com.au/assistant`). It also
explains the Chrome pilot and links to this download. The extension calls the same
tenant assistant API with a Bearer token, so both paths lead to the same scoped AI.
New users start at `/assistant/start`: that page creates the AI-only workspace and
suggests the store's `<slug>.orithos.com.au` address, then connects the new session to
the extension when it is present.

See [`docs/SOLUTION.md`](docs/SOLUTION.md) for the Chinese design/architecture review.
See [`docs/ONBOARDING_AND_STORE_BINDING.md`](docs/ONBOARDING_AND_STORE_BINDING.md) for the
onboarding/store-binding design and the implemented-vs-next status.
See [`PRIVACY.md`](PRIVACY.md) for the permission-by-permission privacy statement.

## Develop and test

```powershell
npm install
npm test              # 138 unit tests: answer briefs, voice helpers, API, retries, readiness, actions, milestones, formatting, i18n, session sync, packaging
npm run check         # manifest/privacy/safety invariants + JS source checks
npm run package       # build dist/orithos-assistant-extension-0.5.11.zip + .sha256
npm run package:verify # verify the zip has manifest.json at its root, no forbidden files, matching hash
npm run test:release  # release gate: packaged zip loads in Chrome, live SKR Q&A matrix, mocked edge cases
npm run test:e2e      # real Chromium + unpacked extension + live SKR assistant
npm run test:ux       # mocked AI answers + fake microphone: structured briefs, voice, 491/320px layout checks
npm run test:voice-permission # microphone prompt in an extension tab: allow, deny, close and retry paths
npm run test:readiness  # mocked AI-only no-source → partial → snapshot report + wait → ready
npm run test:handoff    # real orithos.com.au → external message handoff (skips offline)
npm run test:brand-page # optional: brand /assistant on http://127.0.0.1:3211
npm run test:brand-start # optional: brand /assistant/start on http://127.0.0.1:3211
```

`npm run test:e2e` reads `ORITHOS_SKR_USER` / `ORITHOS_SKR_PASS` from the environment,
or falls back to the local workspace `orithopos-master/.env`. It never prints or
stores those values in artifacts. Without credentials it runs only the offline
extension/sign-in smoke checks. The E2E harness stages a **test-only** copy of the
extension with the local fixture origin pre-granted, so Chrome's native optional
permission bubble is not automated; the shipped manifest keeps all POS hosts optional.
It uses an installed Chrome/Chromium (set `CHROME_PATH` if needed; otherwise run
`npx playwright install chromium` once).

The E2E run writes its report, log and screenshots under
`../deliverables/2026-12-26-legacy-pos-assistant-extension/evidence/`.
`npm run test:ux` uses the live read-only sign-in, mocked assistant/config/transcribe
responses and a fake microphone, then writes its checks and screenshots under
`../deliverables/2026-12-27-assistant-extension-ux/evidence/`.
`npm run test:voice-permission` uses a deterministic sign-in, mocked transcription and
a fake microphone while leaving Chrome's permission state real, then writes its report
and screenshots under `../deliverables/2026-12-29-assistant-voice-fix/evidence/`.

## Project layout

```text
extension/                 Load-unpacked extension (no build step, MV3, plain ES modules)
  manifest.json
  background.js            Side-panel behavior, optional-site registration, launcher messages
  sidepanel.{html,css,js}  The assistant side panel UI and controller
  content/content.js       Opt-in Ask Orithos pill in a shadow root
  lib/                     Store/URL validation, API, session/prefs storage, readiness, allowlisted actions, i18n, safe Markdown, answer briefs, voice, formatting
tests/                     Node unit tests, Chromium E2E, local legacy-POS fixture
scripts/                   Icons, preview composition, static checks, zip packaging
docs/SOLUTION.md           Design, architecture, security and rollout plan (Chinese)
docs/ONBOARDING_AND_STORE_BINDING.md  v0.2 onboarding/store-binding design + implementation status
PRIVACY.md                 Privacy / permission statement
```

## Version

`0.5.11` — adds the side-panel **Answer language** preference (Follow question / English /
简体中文 → `responseLanguage` auto/en/zh) and ships the Chinese/English answer-language
and follow-up fixes validated against live SKR and Demo assistant answers. The release
archive is flat (`manifest.json` at the zip root) and verified by `npm run package:verify`.
See `docs/RELEASE_VALIDATION_0.5.11.md` for the release test matrix and evidence.
Artifact: `dist/orithos-assistant-extension-0.5.11.zip`.

`0.5.10` — brings the web POS AI change flow into the side panel. Explicit edit
requests ("Update product price to 20", "把红酒补货到 12") are parsed through the same
`/api/ai/commands/parse` preview endpoint as the in-POS assistant, rendered as a
reversible before/after preview card (products, price/stock edits and replenishment
previews), and only applied after the same `confirm`/`确认修改` confirmation through
`/confirm`; unconfirmed previews can be cancelled through `/cancel`. Expired previews
cannot be confirmed, previews persist in chat history, and read-only/operations-preview
questions stay on the normal answer path. The command, routing, state and API behaviour
is covered by `tests/assistant-commands.test.mjs`. Artifact:
`dist/orithos-assistant-extension-0.5.10.zip`.

`0.5.9` — aligns extension answer rendering with the Orithos web assistant. Multi-part
answers and brief cards now render every brief the server returns (replenishment, sales, ranking, pricing,
recommendation/sommelier, product count) instead of only the first one, without duplicating
generic cards. Clarifying questions are shown directly; suggested follow-ups are tappable
chips that ask the next question; full-report links open `/reports/ai/<id>`. Reloaded
history keeps `reportId`, clarification, follow-ups, scope, period and source fields
through response compaction. Artifact: `dist/orithos-assistant-extension-0.5.9.zip`.

`0.5.8` — sign in once across web and extension. When the tenant website is already signed in,
opening the side panel adopts that sign-in through the web session's HttpOnly access cookie
(rotating it in an open store tab when needed) and issues the extension its own independent
access/refresh session, leaving the website session untouched. Expired extension sessions also
re-adopt the website sign-in before falling back to the manual form. Answer-first navigation
shows the answer before an "Open …" button and never moves the POS tab. Added tests for the
independent token exchange, website cookie adoption, expired-cookie rotation, candidate store
fallback and answer-first rendering. Artifact: `dist/orithos-assistant-extension-0.5.8.zip`.

`0.5.7` — first-snapshot timing and readability. The AI-only readiness card now shows the
same measured 7–11 minute window as Orithos web, minutes remaining, elapsed time and the
expected completion clock window, and states plainly when the measured window has passed
instead of inventing a countdown. It also shows the owner which of the three sync stages is
active and uses larger, higher-contrast body text. Queued and retried stages show no elapsed
clock or fake ETA. Added deterministic tests for exact, ranged, overdue, queued and
just-started states. Artifact: `dist/orithos-assistant-extension-0.5.7.zip`.

`0.5.6` — reliable voice input. Pressing the microphone when Chrome has not yet granted
microphone access now opens a regular `chrome-extension://` permission tab instead of
asking from the side panel, where Chrome may silently reject or never show the prompt.
The side panel — or the permission tab for Chrome Web Speech — records only after the
user allows access, and the tab closes itself. Denied, no-device, busy, transcription
and closed-tab states now have specific messages and actions: **Try again**, **Microphone
settings**, and a dismissed state that preserves the typed draft. The permission page
follows the panel's English/简体中文 language and never records in the background.
Added a deterministic Chromium E2E covering allow, deny, close, retry and language
paths. Artifact: `dist/orithos-assistant-extension-0.5.6.zip`.

`0.5.5` — staged Shopfront readiness now guides the assistant. The panel shows the
quick snapshot/report as soon as it is usable, keeps the two background history stages
quiet, and shows a 90-day ETA only while that capability is actively running and the
backend publishes a measured window. Paused history says it will retry automatically
instead of showing a misleading countdown. A passive dot on the toolbar appears once
when the 90-day history is ready and clears when the owner opens the panel. The
optional saved-question reminder starts only after explicit opt-in and waits for real
readiness; assistant capability answers follow the same rules. Artifact:
`dist/orithos-assistant-extension-0.5.5.zip`.

`0.5.4` — retry-safe assistant turns and sign-out revocation. Each new question sends a
stable `clientTurnId` (plus extension-version and readiness headers) so a lost response
or repeated click can replay the original answer instead of spending another model call.
Retries after a reported failure reuse that ID; a deliberate new question gets a new one.
The pending turn is persisted for the browser session and protected across side-panel
tabs; sign-out cancels local ownership and revokes the refresh token server-side when
reachable. The shared backend now keeps an idempotency record per vendor/user/outlet
for 24 hours and returns the original response on a matching retry. 10 new unit/controller
tests in the extension plus 9 backend service/controller tests cover the retry and
isolation paths. Artifact: `dist/orithos-assistant-extension-0.5.4.zip`.
See [`docs/PILOT_RELEASE_CHECKLIST.md`](docs/PILOT_RELEASE_CHECKLIST.md) for the
pre-pilot verification gates that still require a real test store and browser.

`0.5.3` — the read-only + check-the-figures footer is now an introduction rather than
permanent chrome: it is visible until the first question is sent (or until its dismiss
button is clicked), and Assistant settings has a **Read-only & data notes** link to bring
it back. The preference is stored per browser (`safetyNotesSeen` defaults to off), so
existing installs see the note once after updating. The POS AI-only banner follows the
same idea: it shows once for ten seconds (or until dismissed) and can be replayed from
the account menu. 3 new unit tests, 82 total. Artifact:
`dist/orithos-assistant-extension-0.5.3.zip`.

`0.5.2` — session-sync hardening: token refresh is single-flight per context and
serialised across the side panel and background worker (`navigator.locks`), the
side panel adopts a same-account token rotation in place instead of re-entering the
chat (so an in-flight answer is no longer dropped), and a background auth failure
now clears the stale stored session. 14 new unit tests, 79 total. Artifact:
`dist/orithos-assistant-extension-0.5.2.zip`.

`0.5.1` — deterministic shortage/restock follow-ups in the shared assistant backend,
Chinese replenishment brief parsing, and explicit exclusion rules in both knowledge and
UI, 2026-12-27. The artifact is `dist/orithos-assistant-extension-0.5.1.zip`.

`0.5.0` — scannable answer briefs, voice input at the composer, a de-duplicated compact
header and lighter return-to-POS bar, 2026-12-27. The artifact is
`dist/orithos-assistant-extension-0.5.0.zip`.

`0.4.0` — report-first first value and explicit wait-before-Q&A, 2026-12-26. The
previous artifact remains at `dist/orithos-assistant-extension-0.4.0.zip`.

`0.3.0` — progressive first-value release, 2026-12-26. The previous artifact remains at
`dist/orithos-assistant-extension-0.3.0.zip`
(SHA-256 `f78772bb60c7d85d3d98f1222612b65f8a1f85573a9fbd69b4adf0beb9c2db6a`).

`0.2.0` — initial pilot, 2026-12-26. The previous artifact remains at
`dist/orithos-assistant-extension-0.2.0.zip`
(SHA-256 `777a55d81a0240e529129a3da440f4cba6781e41ccdbc93dc25e07d4f7b2b693`).
