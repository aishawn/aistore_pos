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
production the first fixed runtime returned `intents=18`, `slots=13`,
`aiTriggers=44`, `prompts=3`, not zeros or the built-in fallback. After adding
the product-revenue ranking intent the count is 19.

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
   binds every query. `report_top_product` is ranked by completed-sale units and
   `report_top_product_revenue` by sales value, each with an optional category
   and a limit from the utterance/model hint.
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
| `AI_INTENT_ROUTER_MODEL` | `qwen/qwen4-35b-a3b` | Fast model with JSON-Schema structured output (also used by the query-agent planner) |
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
  category guess. Category aliases cover the real catalogue (`红酒` → red wine,
  `零食` → chips/snacks, `苹果酒` → cider, ...), and every category/name filter
  uses PostgreSQL `ILIKE` because categories are stored upper-case. A vague `酒`
  is removed for product rankings because filtering by `%酒%` would return an
  inaccurate empty list. Dead-stock keeps its existing broad-category behaviour.
- Natural time words include `昨晚`, `大前天`, `这个月`, `上星期`, `上周末`,
  `最近一周`, `过去三天` and `last seven days`. Explicit units in a ranking
  (`三款`, `五款`, `前三名`, `top five`) beat a model hint. A pure refinement
  such as `给我看前三名就行` reuses the prior report's period/category/metric.
- Dead-stock "recently" is always the documented 30-day default unless the
  question explicitly states a window. Product-level profit rankings, per-staff
  rankings, cross-store comparisons and case/box conversions are not silently
  answered with a different metric; they receive a specific clarification/refusal.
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

See [ASSISTANT_QUESTION_DIVERSITY.md](ASSISTANT_QUESTION_DIVERSITY.md) for the
121-case live question suite, independent SQL oracle and before/after results.

## One message, several questions

`AssistantQuestionDecomposer` now runs before the graph and splits only
high-confidence analytical clauses. Each clause uses the same normal routing and
report execution described above; the coordinator carries the previous resolved
intent/slots/date and composes a numbered answer plus `AssistantResponse.parts`.
There is no extra model call for splitting and no SQL generated by the assistant.
`昨天销量整体如何`/`昨天整体销量怎么样` now have a deterministic yesterday
`report_sales` fast path, while mixed-unit or category comparisons such as
`昨天销量和营业额哪个更高` stop at `comparison_clarification` instead of borrowing
one metric's report. See [ASSISTANT_MULTI_QUESTION.md](ASSISTANT_MULTI_QUESTION.md)
for boundaries, API shape, checks and deployed results.

The expanded [wording coverage inventory](ASSISTANT_MULTI_QUESTION_WORDINGS.md)
records later surface-form work (ASR punctuation loss, lists, Traditional Chinese,
English elliptical questions) and the `f79a72e4` guards for unresolved pronouns and
unit-as-category model mistakes.
