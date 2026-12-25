# Customer questions: fix the boundary, not one phrase at a time

## Symptom

On 2026-12-25 the assistant was asked:

> 最近购买最多的用户的手机号

It replied with the frontend acknowledgement:

> Showing customers for “最近购买最多的用户”.

No customer list was opened by a customer lookup that the user requested. The
semantic router had forced an unsupported customer-analytics + personal-contact
question into `search_customer`, and the browser used the remainder of the
sentence as the customer search term. The frontend's own acknowledgement then
replaced the answer, so a failed interpretation looked like a completed action.

## Root cause

Three independent gaps lined up; adding only the noun “用户” would leave the
same failure behind with the next synonym or language mix.

1. **Two lexical vocabularies for the same policy.** The privacy guard in
   `AssistantFastPathRouter` / `ClassifyQueryNode` matched only “顾客/客户” near a
   contact field. `CustomerQuestionScope` used another noun list for customer
   analytics and deliberately left contact details to the privacy guard. “用户”,
   “会员”, “消费者”, “买得最多的人” and mixed Chinese/English wording did not
   necessarily match either list, so the request reached the model.
2. **The model had no truthful intent to choose.** The allowed actions were
   product/customer search, reports and navigation. There is no supported
   customer purchase ranking and chat must not return contact details, so the
   closest label was `search_customer`. A model prediction was allowed to become
   an executable UI action and to supply its freely generated `query`.
3. **The UI treated an inferred action as a confirmed lookup.** `search_customer`
   only carries an intent name and slots. The dispatch opened the sell-screen
   customer panel and wrote “Showing customers for …”; the user never saw why
   the original question was not answered.

Existing tests covered “列出最近购买的客户手机号和邮箱” and customer-analytics
wordings. They passed because they did not combine a synonym subject with a
contact field or include a model-generated lookup. Vocabulary-by-vocabulary
patches cannot cover an open-ended natural-language surface.

## Design

The boundary is now enforced at the three places where meaning becomes action.

### 1. One deterministic customer-question scope (before the model)

`CustomerQuestionScope` owns the customer vocabulary and returns one of
`BUYER_HEADCOUNT`, `CUSTOMER_ANALYTICS`, `CONTACT_DETAILS` or `null`.

- A contact request is recognised by **two independent facts**:
  a contact field (`手机/手机号/电话/邮箱/地址/联系方式/email/phone/mobile/…`,
  including mixed-language sentences) **and** a customer/buyer subject
  (`客户/用户/会员/消费者/shopper/member/…`, “购买最多的人”, “who bought …”).
  Language is not coupled across the two facts.
- The contact test runs before analytics, so a ranking that also asks for phone
  numbers is a contact-detail refusal rather than a generic ranking explanation.
- “用户购买最多的商品” remains a product question: the generic analytics noun
  list still excludes “用户”. Only the ordered buyer-subject phrase
  “购买最多的用户/人/消费者” is recognised. This avoids turning ordinary product
  rankings into customer-linkage refusals.
- `ClassifyQueryNode`, `AssistantFastPathRouter` and the refusal copy now call
  the same classifier. The old second phone regex and its `restrictedRequestResult`
  copy were removed, so the guard and the reply cannot drift apart.

A contact request short-circuits to the existing deterministic
`restricted_request` response and never calls the semantic router, the legacy
classifier, a tool or the report pipeline. It does not return a report, route,
table or raw customer data. The Customers page remains the permissioned way to
view contact information.

### 2. Model may classify, but may not create executable customer search

After `IntentSanitizeService.sanitize(...)`, any model-produced:

- `intent=search_customer`, or
- read-only `entity_action` with `entity=customer` (`list/search/view/get/lookup/find/show`)

is rejected. Explicit lookups returned earlier through
`AssistantFastPathRouter` (for example “搜索客户 Alex”, “Find customer Alex”) are
unaffected: they never reach this guard.

A rejected prediction becomes the localized deterministic `qa` clarification
`fast_path_id=unverified_customer_lookup` with empty slots. The answer says the
customer name was not identified, suggests the explicit lookup wording, and
states that customer purchase rankings are not a supported report. The model
still classifies supported reports; it simply cannot invent a customer search
or populate the UI search box with an entire question.

### 3. The browser fails closed on customer search

`isVerifiedCustomerLookup` in `pos-ui/src/lib/assistant-lookup-routing.ts`
requires all three of: `intent=search_customer`, `fastPathId=search_customer` and
`source=deterministic`. `SellAiPanel` only opens the customer panel for a
verified deterministic lookup. An older backend, a malformed response or a
future semantic route named `search_customer` stays in chat and displays its
answer instead. This is defence in depth, not a substitute for the backend
guard.

## Expected behaviour

| Question | Before | After |
| --- | --- | --- |
| 最近购买最多的用户的手机号 | model → literal customer search, “Showing customers…” | deterministic privacy refusal, no model/tool call, no search |
| 最近购买最多的会员电话 | same class of bypass | same shared contact-detail boundary |
| top customers 手机号 | mixed-language bypass | same shared contact-detail boundary |
| 最近购买最多的用户是谁？ | could become customer search | deterministic linked-customer explanation (`customer_analytics_unavailable`) |
| 用户购买最多的商品是哪个？ | product report | unchanged: still a product question |
| 搜索客户 Alex | deterministic lookup | unchanged: opens the customer search |

This does not claim that customer-linked rankings are now supported. The ledger
still has too few sales linked to customer accounts and anonymous receipts
cannot be attributed reliably. Completing that capability requires a product
decision and a permissioned report contract; it must not be achieved by letting
the model substitute a product ranking or by loosening the phone-number policy.

## Regression coverage

- `CustomerQuestionScopeTest`: contact synonyms, mixed languages, buyer-subject
  phrase, and the product-question guard (“用户购买最多的商品”).
- `ClassifyQueryNodeTest`: the screenshot phrase and variants return the
  deterministic privacy response with no model/config interactions, no route and
  no slots.
- `ClassifyQueryNodeFastRouterTest`: model-selected `search_customer` and
  read-only customer `entity_action` become the guarded clarification, never an
  executable route.
- `AssistantFastPathRouterTest`: the expanded privacy phrases are blocked before
  classification.
- `pos-ui/src/lib/assistant-lookup-routing.test.ts`: only verified deterministic
  lookups open the customer panel.
- `scripts/ai-eval/evaluate-assistant-accuracy-language.mjs`: live acceptance
  cases `ACC-PRIVACY-02` and `ACC-CUSTOMER-04` for the deployed runtime.

Focused commands (run from `orithopos-master`):

```powershell
mvn -f pos-api/pom.xml -q "-Dtest=CustomerQuestionScopeTest,ClassifyQueryNodeTest,ClassifyQueryNodeFastRouterTest,AssistantFastPathRouterTest" test
npm --prefix pos-ui run typecheck
npm --prefix pos-ui exec tsx -- --test src/lib/assistant-lookup-routing.test.ts
```

Deployed acceptance still needs the real app: ask the screenshot phrase, check
`fastPathId=restricted_request`/`source=deterministic`, confirm the Chinese
privacy explanation, and confirm no customer-search panel opened. Local tests
alone do not establish those runtime facts.
