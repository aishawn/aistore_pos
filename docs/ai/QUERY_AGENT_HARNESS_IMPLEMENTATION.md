# Read-only Query Agent Harness — implementation slice

Status: implemented vertical slice with a follow-up safety/canary slice,
2026-12-25. The wider roadmap in the design record is intentionally incremental;
this document states exactly what is live and what is not.

## What is implemented

1. **Capability Registry** (`com.orithos.modules.ai.agent.CapabilityRegistry`)
   - Ten code-first definitions covering every current report template intent.
   - Each definition declares its allowed slots, required slots, limit ceiling,
     the "not for" neighbouring questions, and is tied to an existing
     `ReportTemplateRegistry.TEMPLATE_INTENTS` handler.
   - `report_adhoc`, product count, writes, navigation and arbitrary customer
     contact lookup are not registered as agent capabilities.
2. **Structured planner proposal**
   - `OpenRouterQueryAgentPlanner` uses the same `AI_INTENT_ROUTER_*` OpenRouter
     configuration/model as `FastIntentRouter` (default `qwen/qwen4-35b-a3b`)
     with strict JSON-Schema output and a small JSON contract.
   - It does not use the DashScope AI Gateway or its `tokens-per-hour`
     reservation, so query planning no longer consumes that gateway quota.
   - It can return only `query`, `clarify`, `unsupported` or `not_applicable`,
     plus whitelisted fields. The prompt contains the registry manifest and the
     last validated report slots only (never route/action/tenant fields).
   - A planner error/empty answer returns not-applicable; the existing path
     continues. It never fabricates a number in that case.
3. **Backend validation**
   - `QueryAgentPlanValidator` accepts only a registered, agent-exposed
     capability; copies only declared slots; validates/clamps limit and days;
     requires a product for `report_stock`; rejects unsupported filters instead
     of silently dropping them.
   - It converts a bad plan to a clarification or unsupported boundary. It does
     not execute SQL and does not accept a tenant/outlet id from the model.
4. **Bounded routing integration**
   - `QueryAgentService` is called only after the existing deterministic Policy
     Gate, fast paths, follow-up rules and legacy semantic classifier.
   - It reviews model-selected report/analytics/fallback results
     (`report_*`, `report_adhoc`, `product_count`, `search_customer`,
     `search_product`). It does not spend an extra planner call on the legacy
     `qa`/`unknown` results (for example a plain off-topic question); see the
     follow-up slice below for the remaining single-decision-path gap.
   - A valid plan is handed to the existing report graph
     (`FillReportSlotsNode` → `NativeReportQueryNode` → `ReportRespondNode`);
     there is no second SQL path. The same `NativeAiReportQueryService` owns the
     numbers, period resolution, tenant binding, prompt guard and formatting.
   - Diagnostics: `fastPathId=query_agent` (planned report),
     `query_agent_clarify`, `query_agent_unsupported`; `source=query_agent` on
     a planned report. Unsupported/clarify answers use the existing deterministic
     `GenerateResponseNode` QA path, with no report id or route.
   - `AI_QUERY_AGENT_ENABLED` is the kill switch (default true for the 2026-12-25
     canary in both application config and Compose). Set
     `AI_QUERY_AGENT_ENABLED=false` in the deployment environment to roll back to
     the previous classifier/report path.
5. **Deterministic boundary corrections found while building the registry**
   - "库存资金占用最高" no longer gets swallowed by the unsupported `MAX_STOCK`
     guard; it can reach the existing `report_stock_value` capability.
   - "本月销售额最高的品类" is no longer forced into a product-revenue ranking;
     there is no category-revenue capability, so the agent can say unsupported.
   - "本月销量最高的品类" now routes to the existing units-by-category report
     instead of a product ranking.
   - "有多少种商品没库存" is no longer treated as the sellable catalogue count;
     it reaches the agent boundary and is refused/clarified.
- These are deterministic regressions with tests; they do not depend on a
  live model to be safe.
- Period capability metadata plus a deterministic period-mention check prevent
  "按销售额排前五" from silently meaning today; a missing period becomes a
  clarification. "昨晚", "last seven days" and other validated time phrases are
  recognised. A review of the existing live regression suites also fixed plain
  "sales" (units unless revenue/value is explicit), Traditional Chinese "最搶手"
  singular limit, "bottles of wine" being treated as a product name, and
  context inheritance for follow-up clauses.

## What this slice does NOT claim

- It is not the full roadmap: there is no persistent typed `AssistantSessionState`
  table, no multi-round tool observation loop, no Trace store, no Cube/Wren
  semantic layer and no arbitrary NL2SQL. Existing `LastSlots` is used only as
  optional planner context; the planner must return a full validated plan.
- The planner is consulted after the legacy classifier, so deterministic
  shortcuts remain deterministic by design. Some pre-existing fast-path mistakes
  are out of this slice unless explicitly fixed above.
- Most customer analytics still show the existing linked-customer coverage
  limitation (267 of 163,147 completed sales linked on SKR at the time of the
  earlier verification). This slice does not make customer rankings supported.
- It is not proven by local tests alone: the live before/after run is recorded
  in the task evidence and the deployed runtime SHA must match the task commit.

## Follow-up safety/canary slice (2026-12-25)

The review identified four operational gaps in the first slice. This follow-up
addresses the blast-radius, failure and budget parts; it does not claim that the
single-decision-path refactor is complete.

1. **Scoped rollout.** `AI_QUERY_AGENT_ENABLED` now defaults to `false` for a
   fresh deployment. `AI_QUERY_AGENT_VENDOR_IDS` and
   `AI_QUERY_AGENT_OUTLET_IDS` are optional comma-separated allowlists (both
   apply when both are set). `AI_QUERY_AGENT_SHADOW=true` runs the planner on
   eligible canary requests and logs the comparison, but always preserves the
   existing user-visible response. The existing production deployment keeps its
   explicit `AI_QUERY_AGENT_ENABLED=true` environment value; removing it rolls
   back to the old path on the next start.
2. **Fail-closed planner semantics.** A configured planner that times out,
   returns HTTP non-2xx, invalid JSON/schema, an empty response, is not
   configured or is over budget now produces the deterministic
   `query_agent_unavailable` QA result. The legacy semantic template guess is
   not replayed for that request. An explicit model `not_applicable` still
   falls through because it means "not a read-only analysis question", not
   "planner broken". Deterministic fast paths and policy gates are unchanged.
3. **Application-owned OpenRouter budget.** Planning now reserves against
   separate `ai:query-agent:*` Redis buckets: 60 requests/minute per
   vendor/outlet/user and 5,000,000 estimated tokens per UTC day per
   vendor/outlet/user by default. The reservation includes the 400-token
   completion ceiling. A Redis error is an unavailable planner, never a reason
   to replay the legacy guess. This is independent of `AiGatewayQuotaService`.
4. **End-to-end model budget.** `AI_QUERY_AGENT_TOTAL_BUDGET_MS` defaults to
   8000ms measured from the start of classification. The planner timeout is
   capped to the remaining budget and skips the provider when fewer than 100ms
   remain. Success/failure logs contain outcome, reason code, latency, vendor
   and outlet ids and (when the provider returns it) prompt/completion token
   usage; they never contain the raw question.

Remaining known gaps after this slice: the agent is still a second-pass reviewer,
not the single decision path; there is no durable trace store or online outcome
dashboard; follow-up state is still legacy `LastSlots`; no online async shadow
sampling exists (only the deterministic offline evaluator and the synchronous
shadow comparison above); and `ToolResult`/evidence/coverage envelopes remain
future work.

### Shared report execution gate (continued, 2026-12-25)

`ReportPlanGateNode` is now the one graph node every report path crosses after
classification and before slot filling. Both deterministic shortcuts and a
validated Query Agent plan therefore cross the same `CapabilityRegistry`
boundary. The gate rejects an unregistered capability or a capability missing a
declared required input and renders a deterministic QA refusal; `report_adhoc`
keeps its existing explicit refusal handler. The strict planner-output validator
still applies only to agent proposals; deterministic planners continue to build
their trusted slots and still have to be migrated to the same typed builder.

The first observed deterministic gap in this area was fixed separately:
numbered English product revenue questions (for example, "Which five products
had the highest sales revenue on 2026-12-24?") now reach
`report_top_product_revenue` through `ReportAdhocRouter` instead of the generic
storewide `report_sales` fast path. The fix has routing and live read-only
regression coverage.

The gate now also enforces an execution-slot allowlist. `CapabilityRegistry`
derives it from the capability's declared planner slots plus the small set of
server-side product/focus aliases the deterministic normalisers use. Unknown
keys are rejected instead of being silently dropped (which would answer a
different question); the rejection carries a `report_plan_error` diagnostic.
Read-only live acceptance on a date with completed sales passed 16/17 cases
and 17/18 checks: the only failure was a test expectation that `前天销售额是多少` uses the old
deterministic path, while the new path correctly answered `report_sales`
through the Query Agent. Agent stock, ranking and named-product paths all
survived the stricter gate.

Current clean-worktree suite after the gate change: 309 suites / 1887 tests /
0 failures / 0 errors / 4 skipped.

### Clarification continuity (continued, 2026-12-25)

A model clarification used to end as a generic `qa` turn: `last_intent` became
`qa` and the next one-word answer ("前天", "Peroni") had no context. The first
attempt at preserving it exposed an existing graph-state bug: `continuity_intent`
was written by a node but was not declared in `PosAssistantGraphConfig`'s key
strategy map, so the checkpoint silently dropped it. The key is now declared
(with `report_plan_error`), and the response-slot state keeps:

- the tentative registered capability (`report_top_product_revenue` or
  `report_stock`, never an unregistered model string);
- the already validated partial fields (for example `limit=5`);
- a server-written `pending_clarification` marker (`time` / `product`).

The planner prompt treats `pending_clarification=product|time` as a direct
answer to the previous question rather than a new topic. The pending marker is
server-generated and is included in the execution allowlist only so a
deterministic follow-up can carry it until slot filling removes it.

The model often asks for the period via `decision=clarify` without repeating an
explicit ranking limit. The service now also derives that limit from the
original question (`ReportQuestionSlots.topProductLimit`) before saving the
pending slots. Without this, "按销售额排前五" followed by "前天" would silently
run the default top-10 report.

Live read-only verification after deployment:
"按销售额排前五的商品是什么？" → `query_agent_clarify` asks for the period; the
same thread reply "前天" → `report_top_product_revenue`, 5 rows, period
2026-12-24. The stock-clarification wording is currently also affected by a
concurrent guided-action/customer change, so that specific live path still
needs an end-to-end recheck after the concurrent work settles.

Final merged-tree suite: 312 suites / 1905 tests / 0 failures / 0 errors /
4 skipped. This tree includes the concurrent customer-directory change that
landed on main while this slice was being verified.

### Query-agent outcome metrics and clarification fallback (continued, 2026-12-25)

The model is not reliable about filling `capability` when it chooses
`decision=clarify`. The service now accepts the legacy semantic candidate that
the agent is already reviewing as a server-controlled continuity fallback
(priority: validated model capability → previous tentative intent → current
legacy candidate). It remains non-executable until the normal plan validator
accepts a query; it is only used to remember what the user was asking and to
derive the explicit ranking limit from the original question.

`QueryAgentMetricsService` adds durable, aggregate-only observability:

- Redis hash `ai:query-agent:stats:<vendorId>:<UTC date>`, 30-day TTL;
- counters for requests, latency sum, outcome (`PLAN` / `CLARIFY` /
  `UNSUPPORTED` / `UNAVAILABLE`), reason code and capability;
- never stores the question, planner payload or answer;
- recording is best-effort and is skipped if Redis is unavailable, so metrics
  cannot turn an answer into an error.

Administrator-only `GET /api/ai/query-agent/metrics?days=N` is vendor-scoped
(same session/admin boundary and default-vendor fallback as `/api/ai/metrics`)
and returns daily outcome/reason/capability aggregates plus average latency.
The metrics now also expose p50 / p95 / p99 end-to-end latency (nearest-rank
percentile over a bounded 5,000-sample Redis list per vendor/day) and actual
provider-reported prompt / completion token totals with average planner
latency. Token usage is recorded only when the provider supplies it; no price
is hard-coded, so cost can be derived from the operator's current OpenRouter
price without silently inventing a rate. A missing or corrupt latency sample is
ignored, never used to fail a request.

Live verification at 2026-12-25 UTC:
- `按销售额排前五的商品是什么？` → CLARIFY(time), then same thread `前天` →
  `report_top_product_revenue`, 5 rows, period 2026-12-24, reportId 24522;
  the legacy candidate fallback made this deterministic even when the planner
  omitted `capability`;
- `How much stock is left?` → CLARIFY(product), same thread `Peroni` →
  `query_agent → report_stock` with candidate rows (ambiguous name is not
  collapsed to one invented match);
- `/api/ai/query-agent/metrics?days=2` returned requests=5, PLAN=1, CLARIFY=4,
  averageLatencyMs=2140, with reason/capability counters.

After the percentile/token metrics deployment (`13fedc1d...`) the live
endpoint returned p50LatencyMs=2159, p95LatencyMs=2329, p99LatencyMs=2329,
plannerCalls=2, promptTokens=3646, completionTokens=92,
averagePlannerLatencyMs=655.5 over the available samples.

Final suite for this slice: 313 suites / 1911 tests / 0 failures / 0 errors /
4 skipped. Runtime code on SKR and Demo: `13fedc1dbf6c8ca52da4bc4a80fe73229c8c34f3`.

### Production canary scope (2026-12-25 UTC)

The effective canary is SKR only: vendor 55, outlet 87. Demo is vendor 165,
outlet 218. `AI_QUERY_AGENT_ENABLED=true`; `AI_QUERY_AGENT_SHADOW=false`.

Important operations finding: appending the allowlist variables directly to
`/etc/dokploy/compose/orithos-pos-qeyai0/code/.env` worked only until the next
automatic deployment, which regenerated the file and reset both allowlists to
empty. (A direct update to the compose `env` database column also did not
materialise into the regenerated file.) The durable fix is in the tracked
`docker-compose.yml`: the interpolation defaults are now vendor `55` / outlet
`87`. After the deployment of commit `29fc21ca05645cf8b425857ca09ae6d8676c96d0`,
the running backend container was checked to have
`AI_QUERY_AGENT_VENDOR_IDS=55` and `AI_QUERY_AGENT_OUTLET_IDS=87`, and the
backend and frontend both reported that commit. These are safe deployment
defaults for this repository; a deployment for another tenant must override
both variables explicitly. To widen, set explicit variables in Dokploy (not
only the ephemeral container env file); to disable, set
`AI_QUERY_AGENT_ENABLED=false`. The allowlist branch is also covered by the
vendor/outlet unit tests. Before changing scope, check the live metrics
endpoint for SKR and the operation's own data for regressions.

### Typed pending clarification state (continued, 2026-12-25)

Clarification state is no longer interpreted only from a loose
`pending_clarification` string inside report slots. `QueryAgentPendingState`
(schema version 1) records capability, missing field, validated partial slots,
creation time and expiry time. It is persisted inside the existing per-thread
`ai:slots` JSON under `pending`; the cached `slots` map no longer contains the
loose marker. `AiConversationMemory` still accepts legacy payloads (deriving
the typed value from an old marker), but new writes save the typed object.
`StoreContextPack` carries it into graph state `query_agent_pending`; a declared
key strategy prevents checkpoint loss. The classifier reconstructs the
planner's transitional marker only when the typed state is unexpired and its
capability matches the last intent; otherwise it is ignored. The raw API slots
shown in one response may still contain the marker; the persisted Redis slots
do not.

Live Redis verification showed:
`{"intent":"report_top_product_revenue","pending":{"schemaVersion":1,
"capability":"report_top_product_revenue","missing":"time","slots":{"limit":"5"},
"createdAtEpochMs":...,"expiresAtEpochMs":...},"slots":{"limit":"5"}}`
and the same thread's `前天` reply returned `report_top_product_revenue` with
5 rows. The final suite after this change is 314 suites / 1914 tests /
0 failures / 0 errors / 4 skipped; runtime code on SKR and Demo is
`8ed42a1c16d6a93ea7e37ba57c6506454a640a1a` and the SKR-only Compose defaults
still held.

### Additive ToolResult evidence and coverage envelope (continued, 2026-12-25)

Each single-question assistant response now includes a backward-compatible
`evidence` object (`tool-result.v1`) in addition to the existing flat fields:

- `outcome`: `answered` / `needs_clarification` / `unsupported` /
  `unavailable` / `denied` / `not_applicable`;
- `capability` (registered report intent, including the tentative capability
  for a clarification), `fastPathId`, `reportId`;
- report period (`from` / `to` / `timeZone`), `dataAsOf`, `dataSource`,
  `storeScope` and `rowCount`;
- `coverage`: `{ complete, dataStatus, warnings[] }` for answered report
  results. `available` and `no_data` are complete; `incomplete` / `unavailable`
  produce stable warning codes such as `REPORT_DATA_INCOMPLETE`.

The envelope does not duplicate the report rows or any raw text. Existing
top-level response fields are unchanged for compatibility. Multi-question
`parts` still carry the legacy per-part fields; per-part evidence is future
work. Live verified outcomes: deterministic `report_top_product` and
`query_agent → report_qty` were `answered` with available coverage and rowCount;
`按销售额排前五的商品是什么？` was `needs_clarification` with tentative
`report_top_product_revenue`; an employee ranking was `unsupported`.

Full suite after evidence envelope: 315 suites / 1918 tests / 0 failures /
0 errors / 4 skipped. Runtime code: `82fd584543f9de8c7c3aa52a3dfa3b74911dd4b0`.

## Configuration and evaluation

```powershell
# application env example
AI_QUERY_AGENT_ENABLED=false
AI_QUERY_AGENT_SHADOW=false
AI_QUERY_AGENT_VENDOR_IDS=
AI_QUERY_AGENT_OUTLET_IDS=
AI_QUERY_AGENT_TOTAL_BUDGET_MS=8000
AI_QUERY_AGENT_TOKENS_PER_DAY=5000000
AI_QUERY_AGENT_REQUESTS_PER_MINUTE=60
```

The agent only changes the model-fallback path. Known deterministic prices,
quantities, stock values, permissions and existing report answers remain under
the existing pipeline. To disable or roll back a canary, set
`AI_QUERY_AGENT_ENABLED=false` or remove the relevant vendor/outlet from the
allowlists; the old classifier/report path is still present. Planner failures
for an enabled canary are fail-closed by design (see above).

Read-only live regression (uses the same SKR credentials as the other
`scripts/ai-eval` scripts, writes only a local report):

```powershell
node scripts/ai-eval/evaluate-query-agent.mjs `
  --env-file=orithopos-master/.env `
  --output-dir=.local/query-agent-eval/after
```

Focused backend tests:

```powershell
mvn -f pos-api/pom.xml -q `
  "-Dtest=CapabilityRegistryTest,QueryAgentPlanValidatorTest,QueryAgentServiceTest,OpenRouterQueryAgentPlannerTest,ClassifyQueryNodeQueryAgentTest,ReportAdhocRouterTest,UnsupportedQuestionScopeTest" test
```

Key files:

- `pos-api/src/main/java/com/orithos/modules/ai/agent/`
- `pos-api/src/main/java/com/orithos/modules/ai/agent/QueryAgentBudgetService.java`
- `pos-api/src/main/java/com/orithos/modules/ai/node/ClassifyQueryNode.java`
- `pos-api/src/main/java/com/orithos/modules/ai/config/PosAssistantGraphConfig.java`
- `scripts/ai-eval/evaluate-query-agent.mjs`

## Verification snapshot (2026-12-25)

- Final deployed code `6e9d9abe` in a clean exact-commit worktree (`mvn -q test`):
  **307 suites, 1870 tests, 0 failures, 0 errors, 4 skipped**.
- Query-agent acceptance at `6e9d9abe` with the OpenRouter planner active:
  **17/17 cases, 18/18 checks PASS**. The same 17 cases on the earlier flag-off
  build (`3c5ffee4`) were 10/17 cases, 10/18 checks — the failures were exactly
  the supported→unsupported, wrong-dimension and missing-period boundaries.
- Existing accuracy/language suite at final code `6e9d9abe`: **25/25 cases,
  60/60 checks PASS**.
- Full multi-question live regression at final code `6e9d9abe`: **105/105**
  (93 answerable + 12 guards; 65 compound, 148 parts PASS). Median compound
  end-to-end 1.4s, p95 4.0s, max 5.3s; 35 parts used the new query-agent path.
- Full SKR question-diversity regression using the same final code path:
  the `286173a5` run was **121/121** (114 answerable + 7 guards), with all five
  supported-agent groups intact. On `6e9d9abe` the full run was 114/114
  answers semantically correct and 7/7 guards, but one per-request latency
  check (`stock-value-zh-cash`) measured 6.62s against the suite's older 5s
  per-request budget. Two immediate retries passed in 2.06s and 2.17s; aggregate
  p95 for that full run was 2.83s. This is recorded as a tail-latency observation,
  not hidden by changing the budget.
- The original failure class was the local AI-gateway hourly token quota
  (200,000 estimated tokens per vendor/outlet/user per UTC hour). While the
  planner called `AiGateway`, long full-suite runs exhausted it; the planner then
  returned not-applicable and the legacy routing answered (safe fallback, but no
  active-agent coverage). The planner now uses the OpenRouter routing channel
  shared with `FastIntentRouter` and the configured `AI_INTENT_ROUTER_MODEL`
  (`qwen/qwen4-35b-a3b`); it no longer consumes the AI-gateway quota. The final
  runs above exercised that build with the planner active.

Evidence is written only under ignored `.local/query-agent-eval/` and the
deployed `/api/public/version` runtime identity is checked separately.

### Per-part evidence, provider-reported cost, and natural-phrasing fixes (continued, 2026-12-26)

#### Per-clause evidence envelope

Compound responses now carry one `tool-result.v1` evidence envelope on each
`parts[i].evidence`, using the same structure as a single-question response.
A clause that fails in isolation has `outcome=unavailable` and
`fastPathId=compound_part_unavailable`.

The top-level compound `evidence` is a coarse aggregate and does not replace
the per-clause data:

- `outcome=answered` means at least one clause answered; when no clause
  answered, the first applicable outcome in the order `needs_clarification`,
  `unavailable`, `unsupported`, `denied`, `not_applicable` is used.
- `capability` and `reportId` stay null because a compound answer may span
  different reports. `rowCount` is the sum of known answered-clause row counts.
- Top-level `coverage` exists only when at least one clause answered. It is
  complete only when every clause answered with complete per-clause coverage;
  otherwise it is `incomplete` with stable warnings such as
  `PART_2_UNSUPPORTED`, `PART_2_NEEDS_CLARIFICATION`, or
  `PART_1_REPORT_DATA_INCOMPLETE`.

`AssistantAnswerPart` keeps its previous constructor for compatibility. The
TypeScript `AssistantAnswerPart`, `AssistantResponse` and new
`QueryAgentEvidence` interfaces mirror the additive JSON fields.

#### Provider-reported cost

The planner reads OpenRouter's actual `usage.cost` from the same response that
provides token usage. No model price is hard-coded. Costs are accumulated in
integer nanodollars in the existing Redis hash and surfaced as
`providerReportedCostUsd` and `costedPlannerCalls` in both the window and daily
metrics. A missing/negative/malformed cost is `null`/uncounted, never a
guessed price or fabricated zero. This is the charge reported for successful
planner calls only; it is not an invoice and does not cover failed upstream
attempts that did not return usage.

#### Web-discovered wording gaps fixed

A Web UI regression on 2026-12-26 exercised 44 independent natural questions
plus follow-up sequences before the fixes. The failed or misleading cases and
their bounded fixes were:

- sales-value ranking synonyms: `turnover`, `takings`, `营业额` were missing
  from the product-revenue route, so some were answered as unit rankings or a
  storewide sales total. They now route to `report_top_product_revenue` only
  when a period is present; a missing period still reaches clarification
  rather than defaulting to today.
- Chinese numerals in revenue rankings (`营业额前三名`) are now recognized.
- `哪款…卖得最火` / `最走量` now resolve to one top result, just like the
  existing `最畅销` / `best-selling` synonyms.
- `Peroni left in stock right now` was sent as the literal product name by the
  stock fast path, producing "No matching stock found". Availability/time
  tails are stripped before lookup, so the lookup uses `Peroni`.
- "哪些啤酒最近 60 天没卖出去，但还有库存" was split into two questions at
  the additive connector inside the contrast ("但 + 还有"). A clause ending in
  a conjunction is no longer treated as a complete split point.
- category-filtered quantity answers called the category a single product
  (`商品「beer」`). The renderer now says `「beer」类商品` / `products in the
  "beer" category`, while still naming a real product as before.
- a request for a custom stock-value count (`库存资金占用前五`) was answered
  with the fixed top eight. It is now refused with
  `LIMIT_NOT_SUPPORTED` and directed to the fixed report wording.
- an unsupported stock-quantity ranking (`库存数量最多的 10 个商品`) was
  mistaken for the storewide stock summary. It now reaches the query agent and
  is refused with `UNSUPPORTED_STOCK_RANKING`, not replaced by a different
  metric.

Storewide gross profit in `report_sales` remains supported (the sales answer
includes gross profit); product-level profit ranking remains unsupported.
The question map and accepted/refused phrasing categories are recorded in
`docs/ai/QUERY_AGENT_QUESTION_PLAYBOOK.md`.

The first post-deploy Web pass exposed four consistency gaps that unit tests on
individual paths did not catch; these were then closed in the same slice:

- a pending typed clarification now consults the planner before deterministic
  workflow routing. "那只看葡萄酒" after a revenue-ranking clarification stays
  a category filter for the pending plan instead of opening the wine
  recommendation workflow;
- a model clarification asking for time on `report_dead_stock` is normalized
  to its documented 30-day default plan, so semantically identical dead-stock
  wording no longer alternates between an answer and a clarification;
- colloquial product-profit wording such as "哪款商品赚的钱最多" is rejected
  before the planner can map it to revenue or units;
- `Did beer outsell wine on …?` is recognized as an unsupported comparison
  before the wine workflow can consume the word `wine`.
- the second pass also caught a date refinement (`那 2026-12-23 呢？`) failing
  with `FILTER_NOT_SUPPORTED` when the model echoed the server-derived
  `days=1` beside an explicit `from`/`to` range. The planner resume context now
  hides `days` for capabilities that do not accept it, and the validator ignores
  such a redundant derived echo only when both explicit dates are present;
  a bare `days` filter on a capability that does not declare it is still
  rejected.
- the final Web pass showed the custom stock-value limit could sometimes be
  answered with a vague generic clarification when the model returned
  `clarify` instead of a plan. That refusal is now evaluated before the
  planner call, so the dedicated `LIMIT_NOT_SUPPORTED` message is consistent
  regardless of the model proposal.
- a stress pass also caught one transient classifier outage returning the
  wrong metric: `现在 Peroni 还有多少瓶库存？` became the storewide stock
  summary through `provider_degraded_report`. The degraded path now mirrors
  the healthy fast-router precedence, the Chinese "还有多少瓶库存" lookup is
  parsed as a product stock query, and an active canary asks the bounded
  planner first when the classifier fails. A planner plan or fail-closed
  unavailable outcome is returned instead of silently replaying a legacy
  guess; deterministic degradation remains only the NOT_APPLICABLE fallback.
- one final pass saw the model ask for a period on `前天一共开了多少张单？`
  even though `前天` was explicit. When a `clarify(time)` proposal has a
  validated capability and the question already names a period (or the
  capability has its own default window), the service now executes that
  validated plan and lets the existing period resolver bind it instead of
  asking the user for a time they already gave.
- one pass mapped the idiom `Which beers flew off the shelves on 2026-12-24?`
  to total quantity instead of a product ranking. That English idiom now takes
  the deterministic product-ranking route. Colloquial Chinese `卖爆/卖疯/抢疯`
  remains on the bounded planner path (so existing agent-routing coverage is
  preserved), and when it selects a product ranking the singular `哪款…卖爆了`
  wording carries the one-row limit.

The evidence outcome mapping also recognizes existing deterministic guard fast
paths (`unsupported_*` → unsupported, comparison/reference/pack clarifications
→ needs_clarification, historical-stock unavailability → unavailable), so the
envelope does not label those explicit outcomes as `not_applicable`.

Verification after these changes: **321 suites / 1985 tests / 0 failures /
0 errors / 4 skipped** in the merged snapshot, and the frontend TypeScript
`tsc --noEmit` check passed.

## P0/P1 full-coverage slice — product gross profit, store forecast, competitor observations (2026-12-26)

This supersedes the earlier boundary that product-level profit was always
unsupported. It implements the first phased slice from
[the full-coverage design](QUERY_AGENT_FULL_COVERAGE_DESIGN.md).

### P0 — one signed ledger basis

- `ReportQueryService.REPORTABLE_SALE_STATUS_SQL` now includes `REFUNDED`
  alongside `COMPLETED` and `INCOMPLETE`. A full refund keeps the original and
  inserts a linked negative refund sale; including both makes the pair net to
  zero. Previously the original was excluded as soon as its status changed to
  `REFUNDED`, leaving only the negative refund row in reports.
- Product gross profit has one shared read implementation
  (`ReportQueryService.productGrossProfit`) for both rankings. Net revenue is
  line `total_price - tax` (line discounts already reflected); cost is the
  recorded sale-line unit-cost snapshot times signed quantity. No second
  discount subtraction, no today's cost backfill, no missing-as-zero.
- A line with missing/non-positive recorded cost or missing tax makes the
  ranking incomplete. Products with such a line are excluded from the
  candidate ranking (their partial subtotal is not a profit figure); the
  answer can still show the covered candidates, but explicitly says they are
  not confirmed as the storewide winner and gives missing line counts. If no
  fully covered candidate exists it only gives the data gap. Merchandise gross
  profit explicitly excludes rent, wages, payment fees and shrinkage and is
  not net profit.
- `report_top_product_profit` ranks by gross profit, includes both gross
  profit and margin on each row, supports a category and `limit <= 20`.
  `report_top_product_margin` ranks by margin percentage, requires at least
  5 units sold and positive net revenue, and also limits to 20 rows.
  With no stated period both default to the last **7 completed trading days**
  and echo the resolved dates. Wording such as “利润最高/最赚钱” chooses the
  amount ranking; “毛利率最高/利润率最高” chooses the margin ranking.
- Missing cost or tax permission returns the existing `NO_COST_PERMISSION`
  answer. Costs are read by the main report service, not from the AI
  read-only views that deliberately omit cost.

### P1 — store-level forecast in chat

- `DirectAnswerService` intercepts forecast questions before the old
  `UnsupportedQuestionScope.FORECAST` refusal and returns the existing
  `StoreSalesForecastService.forecast` response. No model or calculator was
  reimplemented for chat.
- Answers include the target date(s), P50 net units and P50 net sales, P80/P90
  planning upper bounds, completed-through date, history days, model/version,
  data quality, confidence and completed backtest WAPE/Bias. They say that
  P80/P90 are planning upper bounds, not guarantees or calibrated intervals.
- The existing outlook can start with the in-progress trading date. “Tomorrow”
  therefore requests a two-day outlook and selects tomorrow's dated row; it
  never assumes the first forecast row is tomorrow. “Day after tomorrow”
  selects offset two. A general “next N days” answer keeps the service's
  resolved date range and says which dates it covers.
- `INSUFFICIENT_HISTORY` is unavailable; it is not replaced with today or a
  simple extrapolation. SKU-level forecast wording returns
  `forecast_sku_unavailable`, since that model is not production-cleared.
  The store forecast is never apportioned to a product.

### P1 — verified competitor observations in chat

- `competitor_price_lookup` uses the existing
  `CompetitorPriceMapper.verifiedForProducts(..., includePending=false)` gate:
  authorised source terms, matching store postcode/fulfilment, GST-inclusive,
  known timezone, evidence URL, product/price review PASS and 14-day freshness.
- Admin access is still required. A non-admin gets a denied outcome before any
  product or observation lookup. Admin-only pending/rejected/stale quotes are
  never used as answers.
- A product name is resolved through the existing bounded product search; one
  match is used, multiple matches ask for the exact product. Successful
  answers list source, pack size, observed pack price, per-litre equivalent
  where computable, price type, observation date and evidence URL. They do not
  claim market-wide coverage, recommend a price or change a price.
- With no verified quote the outcome is `unavailable` (not zero and not an
  approximate price). With no product context it asks which product.

### Evidence

- `QueryAgentEvidence.answerKind` distinguishes `fact`, `forecast` and
  `external_observation`; the optional field is mirrored in the frontend API
  type. Direct capabilities are recognized as capabilities in the evidence
  envelope, and forecast/competitor unavailable, clarification and denied
  paths map to their truthful outcomes.
- New regression coverage: product profit arithmetic/sorting/margin sample
  threshold/missing-cost or tax/availability; renderer wording for full and
  incomplete results; forecast uses existing service and refuses SKU/history
  gaps; competitor verified provenance/no-data/non-admin; direct answer routing
  happens before the old refusal. Updated existing tests for the broader
  reportable-status predicate and the newly supported profit capabilities.

Verification for this slice: **324 suites / 2000 tests / 0 failures / 0 errors /
4 skipped**; frontend `tsc --noEmit` passed.

## P2 first slice — refunds/discounts and payment method mix (2026-12-26)

- `report_sales_adjustments` uses the same `nativeOverview` ledger source and
  returns period net sales including GST after refunds, gross sales before
  refunds, refund amount and refund transaction count, recorded discount total
  and sale transaction count. It discloses that refunds are already negative
  sales and discounts are recorded totals, not promotion attribution or net
  profit.
- `report_payment_mix` reads completed `sale_payment` rows for reportable
  sales, sums signed tender amounts by configured payment-method name or the
  imported subtype fallback, and returns each method's share. It discloses that
  a sale can split across methods, so payment rows/linked sales are not
  transaction counts; cash-out and change are excluded and it is not a bank
  settlement or fee total.
- Both are registered capabilities (`agentExposed`), carry the standard
  period/evidence contract, and deterministic routing only fires when a period
  is present. Missing-period questions still go through the planner
  clarification instead of silently defaulting to today.
- Web validation found the planner can return `not_applicable` for a missing
  period and leave the legacy semantic classification visible; the classifier
  fallback now enforces the same period clarification for these two new
  capabilities. It does not rely only on the planner or metadata.
- Payment detail totals are reconciled against the same-period reported net
  sales including GST. A gap over one cent is disclosed in the answer and
  marked incomplete, so the payment shares cannot masquerade as a complete
  composition of store sales. On 2026-12-24 the payment rows totalled
  AUD 12,136.63 vs reported net sales AUD 12,198.62; the answer discloses the
  AUD 61.99 gap rather than hiding it.
- Discounts are labelled as a net discount movement; a negative value is
  explicitly identified as a refund/reversal instead of being presented as a
  positive discount total.
- Added focused SQL/arithmetic tests for payment sign/fallback/totals and
  renderer tests for adjustment and payment wording, plus router coverage for
  natural Chinese/English phrasings and missing-period clarification.

Verification for this slice: **325 suites / 2005 tests / 0 failures / 0 errors /
4 skipped**.

## P2 second slice — closed-register cash reconciliation (2026-12-26)

- Added `report_register_closures`, exposed through the same registry and
  evidence path. It reads typed `register_closure` rows for the current
  outlet and period, joins the register name, and sums expected, received and
  variance.
- The stored `register_closure.movement` is received minus expected (the
  close service sets it that way). Answers label it as “实点 − 应有”, include
  the opening float and non-cash expected/counted totals, and consistently say
  this is not live open-session cash.
- The closure transaction-count column is deliberately not used because the
  current mapper counts PENDING and REFUNDED sale rows. The answer reports
  closure count and value differences, not a misleading sales transaction
  count.
- Answers list up to five closures with a difference (largest absolute
  difference first), disclose missing amount fields as incomplete, and say
  when no monetary difference was found. Closed-at wall times are interpreted
  in the store timezone.
- Tests cover SQL field choice, signed totals, incomplete rows, register names,
  store-local timestamp conversion, renderer wording, English/Chinese routing
  and missing-period clarification.

Verification for this slice: **326 suites / 2008 tests / 0 failures / 0 errors /
4 skipped**.

Live SKR Web check on 2026-12-24/25 returned “no recorded register close
reconciliation” (the store has no saved closure rows in those periods), not
“zero variance”; the missing-period wording asked for a period. The positive
closure-value and difference-rendering paths are covered by unit tests, not a
live positive fixture yet. This distinction matters: no closure rows does not
prove that the drawer balanced.

## P2 third slice — inventory health snapshot (2026-12-26)

- Added `report_inventory_health`: for active products that track inventory,
  separates positive stock, negative stock, recorded zero stock and products
  with no `product_inventory` row. Missing rows are never treated as zero.
- Reports signed negative units separately from positive units, and states that
  recorded zero does not mean replenish/discontinue. It explicitly excludes
  inventory value, on-order stock, replenishment advice and stocktake
  adjustments; `on_order` and reorder levels are not used.
- Deterministic routing covers “库存健康”, “有多少商品完全没库存”,
  “zero stock” etc., while the existing stock-summary question remains on its
  original capability. The planner manifest is kept bounded (updated budget
  5,500 chars for 16 capabilities; no conversation history is included).
- The first live Web pass showed two old generic shortcuts winning too early:
  English “How many products have zero stock?” became a single-product stock
  lookup and “有多少个商品缺少库存记录？” became product_count. The inventory
  health router now runs before those shortcuts and the missing-record phrase
  is recognized. Re-test returns `report_inventory_health` for both.
- Live SKR snapshot at validation: 10,876 active tracked SKUs; 3,067 positive
  (53,632 units), 0 negative, 7,791 recorded zero, 18 missing inventory rows.
  The answer is `reportDataStatus=incomplete` because missing rows exist and
  explicitly refuses to treat them as zero. The existing “总共有多少件存货”
  question still returns the old stock-summary capability.
- Tests cover SQL status/missing-row counts, signed units, renderer wording and
  Chinese/English routing; `tsc --noEmit` not rerun as this slice is backend-only.

Verification for this slice: **328 suites / 2011 tests / 0 failures / 0 errors /
4 skipped**.

## P2 fourth slice — native received purchase-order cost summary (2026-12-26)

- Added `report_purchase_summary`, backed by the existing native
  `ReportQueryService.nativePurchaseReport(..., groupBy="supplier")` read rather
  than the Shopfront proxy report. It returns recorded order cost and order
  count by supplier, total across suppliers, fee/freight availability flags,
  and the purchase-activity timestamp.
- Scope is explicit: native ledger `type=ORDER`, status `RECEIVED` or
  `PARTIALLY_RECEIVED`, by order date. It is not cash paid, accounts payable,
  open/unreceived orders, the full Shopfront purchase report, or a
  recalculation of product cost. Missing fee/freight fields are disclosed and
  never estimated.
- Open/unreceived-order wording (未收/待收/在途/open/pending) and replenishment
  spending are deliberately not routed to this capability. For the router,
  “purchase history/spend” phrasings now go to the native summary, while
  replenishment and unreceived-order questions stay on the explicit
  unsupported/adhoc boundary. Existing “pay supplier/invoice” questions also
  remain unsupported because this ledger report is not cash settlement.
- The existing native purchase report already has its own SQL tests. This
  slice adds renderer coverage for totals, supplier ordering, fee/freight
  disclosures and boundaries, plus router tests for supported phrases and
  deliberate exclusions.

The first live Web pass found another precedence bug: the fuzzy customer
directory parser took “昨天采购” / “上个月采购” / “本月补货” as customer names and
returned “no matching customer”. Purchase summary and its missing-period
clarification now run before the customer directory, as do the explicit
unsupported purchase/replenishment-spend boundaries. After the fix the live
Web UI returns:

- 2026-12-14..20 supplier question: **report_purchase_summary**, 21 orders,
  17 suppliers, recorded cost AUD 34,584.38; top supplier ALM AUD 16,961.87.
- November: 68 orders, 30 suppliers, recorded cost AUD 109,327.62.
- Yesterday (2026-12-25): **no_data** with the wording that this does not mean
  no purchase orders or cash payments existed.
- “采购花了多少钱？” without time → `query_agent_clarify`.
- Unreceived purchase amount, replenishment spend and supplier payments remain
  explicit unsupported, not approximated by received-order cost.

## P3 first slice — plain customer total-count wording (2026-12-26)

- Plain customer count questions were being captured by the linked-customer
  purchase-analytics guard: “客户总数是多少？” returned the purchase-ranking
  disclaimer. The total-count exemption and deterministic directory parser now
  accept “客户总数/客户数量/客户有多少个” and English “total customer count /
  total number of customers” while still leaving true buyer-headcount or
  purchase-analytics questions on their limitation path.
- Live SKR after the fix: “客户总数是多少？” → `customer_directory` /
  `customer_directory_count`, “当前门店共有 21 位客户。” Existing owed-account
  count/list questions remain on `customer_directory` filters.

## P3 second slice — customer ledger balance summary (2026-12-26)

- Added `report_customer_owing_summary`: one outlet-scoped aggregate of active
  customer records showing total customers, positive-owing account count and
  positive current_owing total, and negative-balance count/total.
- It is deliberately called a **customer account balance summary**, not
  verified collectable receivables or bad debt. `current_owing` is an account
  field, has no ageing and may include internal/bookkeeping accounts. On live
  SKR there were 21 customer records and 3 positive accounts (Store Use,
  Breakage & Theft, Out of dates) totalling AUD 20,056.01, which is exactly
  why the answer warns that this is not external customer debt.
- The capability requires customer-view permission and returns
  `NO_CUSTOMER_PERMISSION` otherwise; it does not return contact details.
  Individual balances stay in the existing authorised directory workflow.
- The first Web deploy showed that permission was present during
  classification (the directory already worked) but lost when the graph
  rebuilt its TenantContext for report execution, causing a false
  `NO_CUSTOMER_PERMISSION`. `can_view_customers` is now copied through the
  graph state and mapped to the existing customer-view authority; the
  aggregate only runs when that authority survived both gates.
- The deterministic route runs after the existing explicit owing count/list
  directory queries (so those remain unchanged) but before the broad
  linked-customer analytics refusal. Tests cover scope/parser wording, SQL
  aggregate and permission boundary, renderer caveat and Chinese/English
  routing.

Verification for these P3 slices: **331 suites / 2016 tests / 0 failures /
0 errors / 4 skipped**.

## P3 third slice — explicit data-gap refusals for promotions, gift cards and loyalty points (2026-12-26)

Live QA before this change exposed three misleading answers:
- “有哪些促销正在生效？” opened an `entity_action` lookup; “哪个促销带来的销售最多？”
  returned only a generic unsupported report message;
- “礼品卡还有多少余额未使用？” was answered as “3 customers have amount owing” by
  the customer-directory filter — a cross-metric wrong answer;
- “会员积分总额是多少？” was only treated as an unsupported customer filter, while
  “客人有多少积分？” returned a count of customers with points instead of a
  points total.

`KnownDataGapGuard` now runs deterministically before the fuzzy customer
directory and planner for these domains and returns `qa` with
`unavailable_*` fast-path IDs (which map to evidence outcome `unavailable`):
- `unavailable_gift_card_ledger`: explains that gift-card balances/redemption
  are not a complete ledger and must not be called unused liability or sales;
- `unavailable_promotion_attribution`: explains there is no stable promotion id
  on sale lines and configured promotions differ from checkout snapshots; a
  net discount movement is not promotion attribution;
- `unavailable_loyalty_points`: explains there is no auditable points ledger
  and checkout does not write the full movement; points fields are not a
  points liability.

Ordinary discount/refund totals, transaction facts and non-analytical
promotion help are not blocked. The change is deliberately fail-closed: no
neighbouring metric is substituted for these unavailable balances.

Verification for this slice: **332 suites / 2018 tests / 0 failures / 0 errors /
4 skipped**.

## P3 fourth slice — permission-aware capability directory (2026-12-26)

- Added deterministic capability/role help before the general classifier.
  “你能回答哪些问题？”、“我的角色能看到哪些功能？” and equivalent English
  wording return the read-only Q&A capabilities available to the current
  tenant and role, plus explicit known-unavailable boundaries. The message
  states this is not a list of every page action; writes still require the
  normal page confirmation.
- The listing is filtered server-side: cost-only profit/stock-value answers
  require cost permission, customer owing summary and customer directory
  require customer-view permission, competitor prices require administrator,
  and all report capabilities require report-query permission. A test covers a
  report-only role not seeing cost, customer-owing or competitor capabilities,
  and a role with no report permission receiving no capability list.
- It also names the auxiliary deterministic paths that are easy to miss in a
  registry-only description: customer directory/owing filters, product count,
  product name/barcode lookup, and ordinary help/navigation.
- Evidence now labels this answer `answerKind=help`; another surface must not
  confuse it with a ledger fact. `capability_directory` maps to `answered` in
  the evidence outcome.
- Live SKR checks before/after: all three phrasings previously returned a
  generic AI-unavailable or unrelated response; after deployment they return
  `qa / capability_directory / answered / help` with the role-filtered list,
  data gaps, forecast/competitor availability, and customer/product auxiliary
  paths.

Verification for this slice: **333 suites / 2022 tests / 0 failures / 0 errors /
4 skipped**.

## P4 first slice — SKU forecast readiness evidence, still closed (2026-12-26)

- Live read-only admin evidence on SKR: the latest eight
  `ai_forecast_sku_shadow_run` rows (both 7- and 28-day horizons) were all
  `PENDING_ACTUAL`; the `summaries` list was empty. No baseline or candidate
  WAPE/Bias exists yet. The earliest 7-day shadow window ends 2026-12-29, so
  actual-value scoring cannot occur before then. Store forecast itself is
  VALID with history/backtest and remains the only production forecast.
- Added an administrator readiness answer for “SKU预测准备好了吗/为什么还没开放/
  什么时候开放”. It reads the same admin shadow report, filters to the
  current store, and reports run counts, pending/scored state, earliest
  window end and — when present — weighted baseline/candidate WAPE and Bias.
  Current live answer: 8 recent runs, 0 scored, 8 pending actuals; gate not
  passed; no SKU number is shown in chat and shadow output is not used for
  replenishment.
- Non-administrators get only the gate-closed explanation (no model metrics
  or shadow details). The readiness answer is `answered/help`, not a
  forecast fact.
- The first live pass showed “什么时候开放SKU预测？” (status words before SKU)
  still missing the status pattern and falling to generic AI-unavailable.
  Added the prefix-order phrasing and regression test; “SKU预测什么时候开放？”
  and “什么时候开放SKU预测？” both return the same readiness evidence.
- While adding the readiness tests, the existing SKU guard was found to miss
  a bare “SKU销量预测” wording (it only recognized phrases like 单品/按商品).
  Bare SKU is now included and still returns `forecast_sku_unavailable`; the
  readiness-status route is checked first so a status question does not get
  mistaken for a numeric forecast request.

Verification for this slice: **333 suites / 2024 tests / 0 failures / 0 errors /
4 skipped**.

## P4 second slice — current product cost coverage (2026-12-26)

- Added `report_cost_coverage`, requiring report cost permission. It counts
  active, stock-tracked products at the current outlet and reports usable unit
  cost vs missing cost, coverage percent, and up to 10 missing product names.
  The unit-cost fallback is the same current-catalogue order used by inventory
  valuation: `landed_cost → average_cost → cost → catalogue cost`; null or
  non-positive is missing.
- The answer is explicitly **current product cost field coverage**, not an
  audit of historical sale-line cost snapshots and not proof that recorded cost
  is accurate. It cannot say which historical sale row lacked cost, and a
  current flag is not used to backfill historical margin. The renderer states
  this contrast and permission failures use the existing cost-permission
  boundary.
- Deterministic routing runs before the entity/fast-intent router (the live
  failure prior to this slice returned `entity_action / Entity lookup` for
  “哪些商品没有成本？”) and is registered in the capability manifest for
  planner-covered paraphrases. Capability count is now 19.
- Live SKR Web UI after deployment: **10,876** active stock-tracked products,
  **10,006** with a usable unit cost, **870** missing cost, **92.0%** coverage.
  Top missing-cost names are shown with “remaining 860 not listed”; evidence is
  `report_cost_coverage / answered / available`. Chinese and English phrasings
  return the same values.

Verification for this slice: **334 suites / 2026 tests / 0 failures / 0 errors /
4 skipped**.

## P2 fifth slice — recorded daily sales trend and best/worst day (2026-12-26)

- Added `report_sales_by_day`, period-required, using the authoritative
  `ReportQueryService.nativeOverview(...).dailyTrend` rows (same reportable
  sales, GST-inclusive revenue after refunds and store-local business dates).
  It answers daily trends and highest/lowest revenue day; it does not split by
  hour, category or product and does not forecast.
- The response states only recorded sales days are listed, a missing day is
  not proof of closure, refund days can be negative, and it shows at most the
  latest 31 recorded days in the chronological list. The planner and a
  deterministic router both recognize period-qualified daily-sales phrasings;
  a daily question without a period goes to the time clarification path.
- First live pass exposed a provenance bug: the revenue-only report copied
  `costAvailable=false` from the broader overview into daily rows, so an
  unrelated historical cost gap marked complete sales data as `incomplete`.
  The daily branch now keeps only revenue/transaction fields; cost/profit
  gaps no longer influence sales completeness.
- Live SKR after deployment: last week 2026-12-14..20, 7 recorded days, total
  AUD 37,979.61; highest 2026-12-18 AUD 7,149.77 (203 transactions), lowest
  2026-12-15 AUD 4,554.02. Latest seven days (recorded 6 days) total AUD
  33,475.91 with chronological rows; December-to-date (25 recorded days) total
  AUD 132,050.66, lowest 2026-12-26 AUD 776.80. All final statuses `available`.
  A no-period “每天营业额怎么样？” returned `query_agent_clarify`.
- A follow-up Web UI safety pass found that category-qualified daily wording
  could fall through to `report_top_product_revenue` (for example “上周哪一天啤酒销售额最高？”
  answered a beer category ranking). Two earlier guard placements were not
  sufficient because the planner could return before them. A deterministic
  pre-routing rule now refuses any daily-sales wording whose metric is not
  the canonical whole-store revenue phrasing; it returns
  `unsupported_daily_sales_filtered` and says daily sales support only
  whole-store totals. Live retest: “上周每天啤酒销售额是多少？”,
  “上周哪一天啤酒销售额最高？”, “上周哪一天啤酒营业额最高？” and
  “上周哪一天啤酒销售最好？” all return this explicit refusal; canonical
  whole-store daily queries still return `report_sales_by_day / available`.

Verification for this slice: **335 suites / 2028 tests / 0 failures / 0 errors /
4 skipped**.

## P3 fifth slice — configured GST rate help (2026-12-26)

- “我们的GST税率是多少？” previously fell into `guided_action` and answered
  “cannot execute a write”, which was irrelevant and unhelpful. DirectAnswerService
  now reads the active `tax_rate` rows via `TaxRateMapper` for the current
  outlet instead of assuming a rule.
- The answer identifies the configured default (`is_default`): live SKR is
  “GST” at **10%**. It also lists the eight non-default active rates (for
  example 10.1% GST, 9.9% GST, 2.5% GST, Including GST 10%, Excluding GST 0%)
  and says these do not mean every sale is taxed at those rates; individual
  products may carry their own `tax_rate_id`. It states the tax-inclusive
  formula at the default rate (tax = price × 10 ÷ 110; ex-tax = price − tax)
  and labels the answer as configuration help, not tax/accounting advice.
- If no default/identifiable rate exists, it returns
  `unavailable_tax_rate_config` and explicitly does not assume 10%. The answer
  is report-query permission protected (`tax_rate_denied` otherwise), uses
  `tax_rate_setting` with evidence `answered/help`, and the existing sales
  answer still works (live “昨天销售额多少？” was `report_sales`, no_data for
  the closed 2026-12-25 day).
- Live SKR/Bilingual UI checks after deployment returned `tax_rate_setting /
  answered / help` for “我们的GST税率是多少？” and “What is the GST tax rate?”.

Verification for this slice: **335 suites / 2030 tests / 0 failures / 0 errors /
4 skipped**.

## P2 sixth slice — category revenue ranking, separate from units (2026-12-26)

- Live QA caught a metric substitution: “上周哪个品类销售额最高？” was
  answered with `report_top_category` sorted by units (BEER first), even
  though WINE had higher sales revenue. Added `report_top_category_revenue`
  using the same completed-sale category dataset but `ORDER BY
  SUM(si.amount) DESC` (GST-inclusive sales amount, top 10).
- The answer labels itself as a revenue ranking, shows sales first and units
  as context, states it is not a units ranking, not profit, and not
  promotion/customer attribution. The legacy `report_top_category` remains
  the units ranking. Missing periods go through the clarification guard.
- Planner manifest now declares the new capability and removes category
  revenue from its unsupported examples; prompt budget test is now 6,500
  chars for 21 registered capabilities. Routing, rendering, registry and
  planner tests were added.
- Live SKR 2026-12-14..20: `report_top_category_revenue` gives
  **1 WINE AUD 9,620.83 (451 units), 2 BEER AUD 7,554.12 (2,081 units),
  3 SPIRITS AUD 4,636.97, …**; #1 leads #2 by AUD 2,066.71. The units
  question still returns `report_top_category` with **BEER 2,081 first**.
  English revenue wording also returned `report_top_category_revenue`.

Verification for this slice: **335 suites / 2031 tests / 0 failures / 0 errors /
4 skipped**.

## P3 sixth slice — employee attribution boundary (2026-12-26)

- Staff performance answers were not consistently directed: Chinese questions
  returned generic unsupported, but “Which staff member sold the most?” was
  misread as customer analytics and answered with the customer-linkage
  disclaimer. An explicit `KnownDataGapGuard` kind now returns
  `qa / unavailable_employee_attribution / unavailable` before customer
  scope, customer directory and the classifier.
- Live read-only sample: `/api/sales` reports 163,171 completed sales; pages
  1, 50 and 200 with 100 rows each (300 sampled rows spanning 2026-12-26 back
  to 2026-08-21) had **0** non-null `userId` and **0** non-null `userName`.
  The code path confirms Shopfront import does not set employee attribution,
  while POS checkout can set the signed-in `CurrentUser.id()`; the ledger is
  therefore not a complete attributable population.
- The answer reports that sampling evidence, explains why unattributed sales
  cannot be counted as zero or split evenly, and refuses to rank until
  attribution is verified. Ordinary non-performance employee/help questions
  are not blocked. Capability-directory help now also lists employee sales
  rankings among known unavailable boundaries.
- Live SKR retest: “哪个员工卖得最多？”, “昨天每个员工的销售额是多少？”，
  “员工销售排行” and “Which staff member sold the most?” all return
  `unavailable_employee_attribution / unavailable`, with the correct boundary
  and no borrowed customer/product ranking.

Verification for this slice: **335 suites / 2030 tests / 0 failures / 0 errors /
4 skipped**.
