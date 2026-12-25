# Customer questions: permissioned directory, not a blanket refusal

2026-12-25 — this contract supersedes the earlier privacy-only boundary. Owner
direction:

1. A Chinese question always receives a Chinese answer.
2. Customer information that exists in the Orithos database should be
   queryable in chat, including phone numbers, email addresses, addresses and
   other contact details.

The implementation and its exact supported fields are documented in
[CUSTOMER_DIRECTORY_CHAT.md](CUSTOMER_DIRECTORY_CHAT.md).

## What changed

- The old pre-classifier contact refusal was removed. `CustomerDirectoryService`
  now handles recognised customer questions before the semantic classifier,
  query planner or product/report router.
- The lookup uses fixed, bound SQL against the authenticated vendor/outlet and
  requires the live `customers.view` permission (or admin). It never lets a
  model generate SQL or turn a sentence into a literal customer search.
- Customer data is answered deterministically for that turn without sending the
  returned contact values to an LLM. The answer is localised to Chinese when
  the question contains Chinese, even if an older saved preference says
  English. Existing conversation memory still stores the reply and later model
  turns may receive its truncated snippet as history.
- Customer purchase rankings and recent-buyer lists use only completed,
  non-refunded sales linked to a customer account. The answer states how many
  of the store's completed sales are linked and that unlinked sales cannot be
  attributed.

## What remains out of scope

- No customer writes, deletes, merges or credential access from chat.
- No invented field: only columns in `customer`, `customer_email`, `contact`,
  group/price-list names and linked sale aggregates are shown. A missing value
  is reported as “未登记”.
- Distinct-buyer headcounts and preference/loyalty inference still use the
  existing linked-customer limitation paths. Master-data counts, field-presence
  filters, recent buyers, linked spend/purchase rankings, product-scoped buyer
  lists/rankings, named-customer purchase lines, customer-value summary
  metrics, single-condition customer filters, payment records and revision
  history are answered by the deterministic customer services.
- Compound filters (AND/OR), address/city/postcode filters, credit-limit
  thresholds, email/phone pattern filters and point-movement history are not
  silently approximated: unsupported cases go to a localised clarification.
  The database currently has no points movement ledger; this is stated
  explicitly instead of fabricating rows.

## Regression coverage

- `CustomerDirectoryQuestionParserTest`: recent buyers, top buyers, periods,
  limits, presence filters, counts, specific customers and product-question
  exclusions.
- `CustomerDirectoryServiceTest`: Chinese precedence, permission/outlet
  enforcement, linked-sale caveats, field formatting, count mode, write guard
  and database failure handling.
- `CustomerActivityQuestionParserTest`, `CustomerActivityServiceTest`,
  `CustomerValueQuestionParserTest`, `CustomerFilterQuestionParserTest`,
  `CustomerHistoryQuestionParserTest` and `CustomerDirectoryGuardTest`:
  product-scoped queries, itemised history, value metrics, supported filters,
  compound-filter refusal, payment/revision history and points-ledger limits.
- `ClassifyQueryNodeTest` and `ClassifyQueryNodeQueryAgentTest`: contact
  questions enter the directory before model/planner routing.
- `AssistantResponseLanguageTest`, `ReportRespondNodeTest` and the UI
  preference tests: a Chinese question stays Chinese even with a saved English
  preference; the new default preference is automatic.
- `scripts/ai-eval/evaluate-assistant-accuracy-language.mjs`: live acceptance
  cases `ACC-CUSTOMER-DIR-01/02`, updated `ACC-LANG-03/04` and linked-buyer
  ranking cases.
