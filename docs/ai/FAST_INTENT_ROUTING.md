# Assistant fast intent routing

## Problem

The assistant used one remote classifier for both easy report routing and open-ended
POS questions. A ranking question such as `昨天卖得最好的是?` could return
`intent=unknown` after a multi-second model call, so the answer node fell back to
the capability prompt instead of running a report. Adding one phrase at a time to
the deterministic router made that phrase fast but left close paraphrases behind.

The assistant therefore uses two distinct responsibilities:

1. **Fast semantic classification** picks one whitelisted intent and typed slots
   with a small, low-latency OpenRouter model.
2. **Deterministic execution** validates the prediction, resolves dates in store
   time, applies tenant/outlet scope and produces report rows and the answer.

The model never writes SQL, calls a tool, or supplies report figures. A wrong or
malformed classification cannot invent a number.

There was also a deployment-level data-load defect behind the bad classifier:
the live PostgreSQL `ai_intent`, `ai_slot` and `ai_slot_value` tables store
`enabled` as `BOOLEAN`, while their MyBatis lookups used `enabled = 1`.
PostgreSQL rejected the comparison, `IntentConfigService.safeList` swallowed the
exception, and the cached snapshot reported `intents=0, slots=0, slotValues=0`.
The classifier prompt therefore advertised no allowed intents. The four config
mappers now use the portable SQL boolean literal `enabled = TRUE`, and
`AiConfigMapperSqlTest` guards the annotation SQL. A fresh `POST
/api/ai/config/reload` (admin) should report the actual seeded counts. In
production the fixed runtime returned `intents=18`, `slots=13`, `aiTriggers=44`,
`prompts=3`, not zeros or the built-in fallback.

## Routing order

`POST /api/ai/assistant` → `PosAssistantGraphService` → `ClassifyQueryNode`.

The existing safety checks (prompt injection, cross-store access, raw SQL, write
intent) and zero-latency deterministic shortcuts stay first. For remaining requests:

1. `FastIntentRouter` sends a short intent-only prompt to OpenRouter with a strict
   JSON Schema. The schema enumerates configured intents and enum slot values.
   Transport, HTTP, timeout and schema failures return no prediction; they never
   produce free-form assistant text.
2. The node logs a successful semantic prediction as
   `fast_path_id=fast_intent_router`. `IntentSanitizeService` still re-validates
   every intent and slot against the database whitelist.
3. Report intents enter the existing `FillReportSlotsNode` →
   `NativeReportQueryNode` → `ReportRespondNode` pipeline. Relative dates come
   from `ReportPeriodResolver` in `Australia/Melbourne`; the authenticated tenant
   binds every query. `report_top_product` is ranked by completed-sale units,
   with an optional category and a limit from the utterance/model hint.
4. `unknown` from the fast router returns a bounded clarification immediately,
   without a second long response-model call.

If `OPENROUTER_API_KEY` is blank or the router is disabled, the previous gateway
classifier remains in use. If the key is configured but the fast call fails, the
default is deterministic degradation. `AI_INTENT_ROUTER_FALLBACK_TO_GATEWAY=true`
opts into the older gateway classifier as a slower availability fallback.

## Configuration

All values have `app.ai.intent-router.*` counterparts; the environment names are
documented in `.env.example`.

| Variable | Default | Purpose |
| --- | --- | --- |
| `AI_INTENT_ROUTER_ENABLED` | `true` | Use the fast router when a key exists |
| `OPENROUTER_API_KEY` | empty | Server-side bearer credential; never commit or expose it |
| `OPENROUTER_BASE_URL` | `https://openrouter.ai/api` | `/api`, `/api/v1`, root or full completion URL is accepted |
| `AI_INTENT_ROUTER_MODEL` | `mistralai/mistral-small-2603` | Fast model with JSON-Schema structured output |
| `AI_INTENT_ROUTER_TIMEOUT_MS` | `3500` | Hard deadline for classification |
| `AI_INTENT_ROUTER_MAX_TOKENS` | `220` | Small output cap; no reasoning tokens requested |
| `AI_INTENT_ROUTER_FALLBACK_TO_GATEWAY` | `false` | Opt in to the slower legacy classifier on fast-router failure |

The router uses Java's HTTP client directly, so no new runtime dependency is
required. The credential stays in the backend process. The user question is sent
to the classification provider as data; it is never logged in full, and report
rows never leave the POS ledger.

### Deployment wiring

A key stored in the Dokploy Compose Environment is **not** automatically present
inside a container. `docker-compose.yml` explicitly passes the router variables
to the `backend` service only. A missing pass-through makes `isConfigured()`
false, so the request silently uses the legacy `llm_classifier` path. After a
deployment, check the assistant response's `fastPathId` is
`fast_intent_router` (not just that the runtime SHA changed).

## Slot and answer accuracy

- The intent schema is generated from enabled `ai_intent` rows; the system prompt
  adds explicit analytics synonyms such as 最畅销、最热卖、最受欢迎、销量冠军 and
  前五. Admin-added intents still appear in the schema.
- `limit` is now a whitelisted `RawIntent`/`LlmIntentOutput` slot. Explicit words
  in the utterance win: digits (`top 5`, `前3`), Chinese numerals (`前五`,
  `前十二`) and English number words (`five`, `twenty-five`). A valid model hint
  covers wording the local parser does not understand. A singular best-seller
  synonym defaults to one row; an unspecified ranked list defaults to ten.
- A concrete class in the utterance (`啤酒`, `零食`, ...) overrides any model
  category guess. A vague `酒` is removed for product rankings because filtering
  English catalogue categories with `LIKE '%酒%'` would return an inaccurate
  empty list. Dead-stock keeps its existing broad-category behaviour.
- All changed report intents still use the audited native report templates. The
  arbitrary SQL / comparison path remains disabled unless its existing controls
  allow it.

## Verification

Focused automated tests cover:

- strict OpenRouter request shape, URL normalization, no-retry HTTP errors and
  malformed payloads (`FastIntentRouterTest`);
- fast prediction → sanitizer → report route and bounded failure behaviour
  (`ClassifyQueryNodeFastRouterTest`);
- limit/category parsing and precedence (`ReportQuestionSlotsTest`,
  `FillReportSlotsNodeTest`, `IntentSanitizeServiceTest`);
- no second model call for fast-router `unknown` (`GenerateResponseNodeTest`);
- existing classifier, gateway model routing and report coverage regressions.

Run from `pos-api`:

```powershell
mvn -q "-Dtest=FastIntentRouterTest,ClassifyQueryNodeFastRouterTest,ReportQuestionSlotsTest,FillReportSlotsNodeTest,IntentSanitizeServiceTest,GenerateResponseNodeTest,ClassifyQueryNodeTest,ClassifyQueryNodeGatewayTest,RemoteAiGatewayModelRoutingTest,ReportRoutingCoverageTest" test
```

Production acceptance must still compare live assistant answers with the native
report for the same store, date and category, confirm `fast_path_id`, and record
actual request latency. Local tests alone do not establish deployed behaviour.
