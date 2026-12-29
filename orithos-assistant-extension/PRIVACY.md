# Orithos Assistant for POS — Privacy Statement

Last updated: 2026-12-27 · Pilot version 0.5.4

Orithos Assistant for POS is a Chrome side-panel extension for retailers who keep
their current point-of-sale system. It lets a signed-in Orithos user ask the same
Orithos assistant questions that are available in their Orithos store.

## What the extension sends

When you create a workspace through **Create my AI workspace**, the store name, chosen
store subdomain, owner details, username and password are submitted over HTTPS to
`https://orithos.com.au/api/trial-signup`. The brand server creates the AI-only store,
then exchanges those credentials server-to-server at
`https://<store>.orithos.com.au/api/auth/token` and returns the new store's access and
refresh tokens to the onboarding page. That page sends the tokens to the extension via
Chrome external messaging only after the extension checks the allowed Orithos origin
and its own one-time state value. In this new-user path the password is entered on the
brand page and is not sent to the extension.

When an existing user expands **I already have an Orithos store** and presses
**Sign in**, the store address, username and password are sent directly over HTTPS to
that store's Orithos sign-in endpoint (`https://<store>.orithos.com.au/api/auth/token`).
In both paths the password is used only for that request; it is not written to
extension storage, logs or analytics.

When you ask a question, the extension sends:

- the text of your question;
- your Orithos access token (and, when needed, your refresh token to renew it);
- an optional conversation thread ID;
- your selected answer language and answer length;
- a fixed surface hint, `browser_extension`;
- a random identifier for that question (`clientTurnId`), reused only when the extension
  retries the same question, so the store can return the original answer instead of
  answering twice;
- the extension version and the store's readiness state as request headers, plus a
  per-request correlation ID, so a failed ask can be diagnosed without guessing the build
  or whether the question was sent before the store's history was ready.

The request goes to your Orithos store's assistant endpoint
(`https://<store>.orithos.com.au/api/ai/assistant`). Orithos processes it under its
normal terms and store permissions. The answer may contain store data (for example
sales totals or stock suggestions) chosen by Orithos for your account.

For AI-only workspaces the extension also calls read-only endpoints under
`/api/integrations/connectors/sources` (and each source's `/readiness`) to show which
data (products, sales, stock, costs) is ready. Once the first snapshot is ready it
also reads `/api/ai/first-look` to render the owner snapshot and the estimated wait for
full answers. The same bearer token is used; these responses only render the
onboarding/readiness card. A question sent during that wait is handled by the store's
wait response; it does not invoke the AI model.

### When you use voice input

The microphone is activated only after you press the microphone button near the message
box. The extension records a short clip (up to 15 seconds; it can finish earlier when it
detects the end of speech). It posts the clip as multipart form data, together with your
Orithos access token and an optional language hint, to
`https://<store>.orithos.com.au/api/ai/transcribe`. Your store's Orithos service returns
the transcript. The extension keeps the audio in memory only while the take is being
processed; it is not written to extension storage, logs or analytics. The returned text
is appended to the message box for you to edit, and is sent to the assistant only when
you send that message.

Before recording, the extension reads `/api/ai/config/client` to see whether the store
has cloud transcription enabled. If cloud transcription is not enabled and Chrome's Web
Speech API is available, the microphone uses browser speech recognition instead. That
facility is provided by Chrome and may process audio under the browser vendor's own
terms. If neither path is available, the microphone is disabled and the panel explains
why. Pressing the microphone again finishes the take; **Cancel** discards it without
calling transcription. A denied microphone permission or a transcription error leaves
your typed draft unchanged.

When microphone permission has not yet been granted, pressing the microphone opens a
regular extension tab that asks Chrome for microphone access for Orithos Assistant.
On the cloud-transcription path it shows only the permission state and guidance, then
closes after you choose **Allow** while recording continues only for the take you
started in the side panel. When cloud transcription is disabled and Chrome's Web Speech
API is used, that same tab also performs the one-time browser speech recognition and
closes when it finishes, returning the editable transcript to the side panel. If you
deny access or close the tab, the side panel shows the reason and keeps your draft.
This flow never activates the microphone in the background.

## What the extension does not collect

- It does **not** read, copy or send the text, DOM, forms, screenshots, cookies or
  customer data from your POS page.
- It does not run scripts in the main POS page world or modify POS data, stock,
  prices, customers or sales.
- It does not send your question or store data to any analytics, advertising,
  telemetry or third-party service.
- It does not load remote code. All executable code is included in the extension
  package. The extension's own network calls are the HTTPS requests to
  `*.orithos.com.au` described above. If the browser Web Speech fallback is used,
  Chrome itself handles that browser-provided recognition service under its own terms.
- It does not sell or share data for advertising or profiling.

## What stays on your device

`chrome.storage.session` (available only to trusted extension contexts, cleared when
Chrome restarts or when you sign out):

- Orithos access and refresh tokens, their expiry, the store address and basic
  account display fields (name, username, user ID, role code and workspace mode),
  plus a short-lived one-time onboarding state while you create a workspace;
- the current store, conversation thread ID, chat messages (including assistant
  tables/cards) and any pending retry state for the browser session.

Voice clips are not saved in extension storage. A transcript lives in the message box
until you send or discard it; once sent, it is part of the question stored in your
browser-session chat like any typed question.

`chrome.storage.local` (small preferences, not secrets):

- last used store label, UI language, answer length, whether you have seen the
  safety notes;
- the list of POS origins you explicitly chose to show the Ask Orithos button on.
- which local readiness notices (first snapshot / full report) have already been shown for a store.

The content script on an enabled POS site contains no credentials or chat data. It
only renders a button and asks the extension to open the side panel. The server-side
Orithos service may keep chat/audit records under its own policy; that is outside
this extension.

## Permissions explained

| Permission | Why it is needed |
| --- | --- |
| `sidePanel` | Display the assistant in Chrome's side panel. |
| `storage` | Keep the browser-session login/chat and local display preferences. |
| `activeTab`, `tabs` | Read the active tab's URL so the panel can show the current POS host and manage its opt-in launcher. URLs are used locally; browsing history is not collected. |
| `scripting` | Register/inject the opt-in launcher only after you enable a POS site. |
| `clipboardWrite` | Copy an answer when you press **Copy answer**. |
| `alarms` | Check the store's sync status once a minute while an AI-only store is signed in, so a ready milestone is not missed when the side panel is closed. The alarm stops after deep readiness or sign-out. |
| `notifications` | Show up to two local milestone notices per store: first snapshot report ready, then the full 30-day report ready. Clicking a notice opens the signed-in store's `/ai#first-report`. No notification content leaves the browser. |
| Microphone (Chrome prompt, not a manifest permission) | Requested only when you press the voice-input button. Used to record a short take for cloud transcription or, when that is disabled, to perform one browser speech-recognition take as described above. You can deny or revoke microphone access in Chrome at any time and keep typing. |
| `https://*.orithos.com.au/*` host access | Talk only to your Orithos store's sign-in and assistant APIs. |
| Optional `https://*/*`, `http://*/*` | Asked one origin at a time only when you press **Add button to this site**; used only to show the launcher. You can remove it in the settings sheet or in Chrome site access. |

`externally_connectable` is restricted to `https://orithos.com.au/*` and
`https://*.orithos.com.au/*`; the background worker additionally validates the sender
origin and the one-time onboarding state before accepting a session.

## Retention and control

- **Sign out** asks the store to revoke the current refresh token when reachable, then
  clears the local session tokens, chat history and any pending retry state and returns
  to sign-in. If the store cannot be reached, sign-out still clears locally.
- Closing Chrome clears `chrome.storage.session` tokens and chats.
- Removing the extension removes its local storage.
- Removing a site in the settings sheet calls `chrome.permissions.remove` for that
  origin, removes it from the enabled list, unregisters the launcher script and sends
  a message to remove the button from the current page.

## Chrome Web Store Limited Use

Orithos' use of information received from Google APIs will adhere to the Chrome Web
Store User Data Policy, including the Limited Use requirements.

- We use user data only to provide the single purpose described above and related
  operational purposes such as maintaining, securing and measuring the performance
  and reliability of the extension.
- We do not use or transfer user data for advertising, profiling, or determining
  creditworthiness or eligibility for lending. We do not sell it.
- We do not use or transfer user data for any purpose unrelated to the
  extension's single purpose.

## Contact

For privacy or data-access questions about the extension or an Orithos store, email
[info@orithos.com.au](mailto:info@orithos.com.au), contact Orithos through
[orithos.com.au](https://orithos.com.au), or use your usual Orithos support channel.
