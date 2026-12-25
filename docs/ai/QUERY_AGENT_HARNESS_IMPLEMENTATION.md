# Read-only Query Agent Harness — implementation slice

Status: implemented vertical slice, 2026-12-25. The wider roadmap in the design
record is intentionally incremental; this document states exactly what is live
and what is not.

## What is implemented

1. **Capability Registry** (`com.orithos.modules.ai.agent.CapabilityRegistry`)
   - Ten code-first definitions covering every current report template intent.
   - Each definition declares its allowed slots, required slots, limit ceiling,
     the "not for" neighbouring questions, and is tied to an existing
     `ReportTemplateRegistry.TEMPLATE_INTENTS` handler.
   - `report_adhoc`, product count, writes, navigation and arbitrary customer
     contact lookup are not registered as agent capabilities.
2. **Structured planner proposal**
   - `GatewayQueryAgentPlanner` calls the existing configured AI gateway with
     `AiTask.AGENT_PLAN` and a small JSON contract.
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
     (`report_*`, `report_adhoc`, `qa`, `unknown`, `product_count`,
     `search_customer`, `search_product`).
   - A valid plan is handed to the existing report graph
     (`FillReportSlotsNode` → `NativeReportQueryNode` → `ReportRespondNode`);
     there is no second SQL path. The same `NativeAiReportQueryService` owns the
     numbers, period resolution, tenant binding, prompt guard and formatting.
   - Diagnostics: `fastPathId=query_agent` (planned report),
     `query_agent_clarify`, `query_agent_unsupported`; `source=query_agent` on
     a planned report. Unsupported/clarify answers use the existing deterministic
     `GenerateResponseNode` QA path, with no report id or route.
   - `AI_QUERY_AGENT_ENABLED` (default false in the application config and the
     compose pass-through) is the kill switch.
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

## Configuration and evaluation

```powershell
# application env example
AI_QUERY_AGENT_ENABLED=true
```

The agent only changes the model-fallback path. Known deterministic prices,
quantities, stock values, permissions and existing report answers remain under
the existing pipeline. To disable, set `AI_QUERY_AGENT_ENABLED=false`; the old
classifier/report path is still present.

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
  "-Dtest=CapabilityRegistryTest,QueryAgentPlanValidatorTest,QueryAgentServiceTest,GatewayQueryAgentPlannerTest,ClassifyQueryNodeQueryAgentTest,ReportAdhocRouterTest,UnsupportedQuestionScopeTest" test
```

Key files:

- `pos-api/src/main/java/com/orithos/modules/ai/agent/`
- `pos-api/src/main/java/com/orithos/modules/ai/node/ClassifyQueryNode.java`
- `pos-api/src/main/java/com/orithos/modules/ai/config/PosAssistantGraphConfig.java`
- `scripts/ai-eval/evaluate-query-agent.mjs`
