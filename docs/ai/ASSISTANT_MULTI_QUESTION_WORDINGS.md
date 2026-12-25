# Multi-question wording coverage

This is the follow-up to [ASSISTANT_MULTI_QUESTION.md](ASSISTANT_MULTI_QUESTION.md):
same product behaviour, much wider wording coverage. The first pass proved the
architecture on 22 cases. This pass enumerates how real staff ask a compound
question and moves the live suite to **75 cases per store**.

See [ASSISTANT_REPORT_PERIOD_WORDINGS.md](ASSISTANT_REPORT_PERIOD_WORDINGS.md)
for the later month-period fix (`这一个月` / `12月`), its root cause and the
expanded 105-case-per-store verification.

## What counts as "other ways to ask"

A user can vary four independent things. We expanded and tested the axes
separately, then included combinations in the live suite.

| Axis | Supported forms | Example |
| --- | --- | --- |
| Boundary punctuation | `? ？ ! ！ 。 ； ;` newline, ASCII `...`, `…`, comma, Chinese enumeration comma, slash, pipe, two consecutive question marks | `昨天营业额多少客单价多少` (no punctuation at all) · `昨天营业额多少...客单价多少？` |
| Spoken fillers | `嗯/呃/额/啊/哦/哎`, `那个`, `好的`, `对了`, `请问一下`, `麻烦帮我查一下`, `告诉我`, `能不能告诉我`; trailing `呀/啊/吧/哦/嘛/来着` | `那个昨天营业额多少，客单价多少？` |
| List formatting | `1. / 2.`, `- `, circled `① / ②`, `第一，…第二，…`, `第一个问题：…第二个问题：…` | `1. 昨天营业额多少？2. 客单价多少？` |
| Decoration | leading/trailing emoji and decorative symbols around clauses, trailing thanks/please | `昨天营业额多少？😊 客单价多少？` |
| Traditional Chinese | common Traditional characters normalized for routing (`營業額/銷量/賣/價/單/還/與/嗎/麼/樣/問/順/時/庫/貨/後/兒/進/賬`, ...) | `昨天營業額多少？客單價多少？` · `昨天銷量怎麼樣，另外哪款啤酒賣得最好？` |
| Chinese connectors | `另外/另外再/此外/同时/以及/还有/还有一个/另一个问题/顺便…/然后(再)/接着/再者/再问…/再帮我…/对了/第二…`; list joiners `和/及/与/跟/同/、/以及/还有/再加上` | `昨天生意如何然后再看看库存一共有多少件` |
| English connectors | `and/also/plus/in addition/additionally/furthermore/moreover/besides/on top of that/while you're at it/by the way/btw/and then/what about/how about` and elliptical noun questions after `and` | `Tell me yesterday's sales and the best seller.` |
| Time frames | `今天/昨天/前天/大前天/本周/上周/本月/上个月/最近N天/过去N天`, traditional and colloquial `昨儿/前儿`; two or three coordinated days; short follow-ups | `昨天、今天和前天客单价分别是多少？` · `昨天营业额多少，今天的呢？` |
| Metrics | revenue/sales/turnover/takings/income, gross profit/margin, units/quantity sold, average ticket/order value/AOV, transaction/ticket count, inventory value, Chinese synonyms and English lowercase shorthand | `昨天销量、营业额、客单价、库存值分别是多少？` · `yesterday revenue and aov?` |
| Distributive wording | `分别/各自/各是/各多少/respectively`, including after splitting | `昨天和前天分别卖了多少钱` → `昨天卖了多少钱` + `前天卖了多少钱` |
| Context refinements | `那只看啤酒呢`, bare `啤酒呢`, `今天的呢`, `前天多少`, `那前三名呢`, `给我看前三名就行`; previous period/category/limit/metric stays in context | `昨天销量前五有哪些，啤酒呢？` |
| Multi-intent mixes | sales + ranking + quantity, category ranking + product revenue + units, sales + stock + stock value, etc. | `昨天哪个品类卖得最好，销售额最高的商品是什么，卖了多少件？` |
| English sentence shapes | `What was...? What about...?`, `Yesterday's..., plus the...?`, `Could you tell me ... and also ...?`, compressed ellipses without a repeated verb | `Could you tell me yesterday's sales and today's revenue?` |

### How the boundaries are found

1. **Hard sentence boundaries** from punctuation/newlines (with list-dot and decimal
   protection), including ellipsis and circled-list boundaries.
2. **Question-level conjunctions** such as `以及/并且/而且/同时` only when both
   sides are already complete analytical questions.
3. **Comma/、/slash/pipe clauses** only when every clause has an analytical and
   an interrogative cue. Strict separators also require a direct domain cue, so a
   time list like `昨天、今天和前天` is never mistaken for three questions.
4. **ASR recovery**: a split is accepted only when the left side ends in a
   question expression (`多少`, `几`, `如何`, `怎么样`, `哪些`, `是谁`, ...,
   optionally with spoken particles) and the right side starts a new analytical
   question with its own interrogative cue. A same-report pair such as
   `昨天营业额多少毛利多少` is kept together because one `report_sales` response
   already returns both figures.
5. **Coordinated frames**: two or more time terms or metrics in a list are
   distributed one per question; `分别/各自` is then removed. Metrics are grouped
   by report family, so sales + gross profit does not create duplicate requests.
   Revenue + ticket count also stays on the sales report because that template
   already includes both. `respectively` pairing two lists is deliberately not
   Cartesian-expanded.
6. **Explicit connectors** (`另外`, `还有…`, `顺便…`, `plus`, `and the best seller`,
   ...), followed by a final spoken-boundary and metric/time pass on each part.
7. **Context follow-ups** are left intact for the existing conversation logic;
   only an omitted date is injected internally from the previous resolved period.
   Live stock/value clauses never get a historical date injected.

Every split is followed by the same `looksAnalytical` check. A message containing
a non-analytical or action clause is kept on the original path instead of returning
only the convenient half of the request.

## Guard rails expanded in this pass

| Guard | Examples | Result |
| --- | --- | --- |
| Mixed-unit or mixed-period choice | `昨天销量和营业额哪个高？` · `昨天和今天营业额哪个高？` | one `comparison_clarification`, no ranking or total substitution |
| Difference/comparison wording | `昨天销量比前天多了多少？` · `昨天营业额和今天营业额相比怎么样？` | same concrete clarification; does not answer only one date's revenue |
| Mixed units versus profit | `昨天销量和利润哪个高？` | clarification, no unit/revenue guess |
| Cross-result pronoun/category reference | `昨天销量前五是谁，它们的销售额分别是多少？` · `昨天哪个品类卖得最好，该品类最畅销的商品是什么？` | deterministic `reference_clarification`; asks for the concrete category/product instead of ranking the whole store or returning an irrelevant custom-report message |
| Product/category enumeration | `昨天销量前五的商品有啤酒、红酒和白酒吗？` | not split into questions; one ranking request |
| Mixed analytics + action | `昨天销量怎么样，顺便帮我找一下Amstel` | not split; never silently drops the action half |
| Same-report metrics | `昨天营业额和毛利分别是多少` · `昨天营业额、毛利和交易笔数分别是多少` | kept as one sales report because it already includes the requested figures |
| Price/margin wording | `毛利率是多少` is not treated as gross profit merely by substring | existing report guard remains authoritative |

The pronoun case is intentionally a clarification rather than a fabricated set.
Cross-result computation is not enabled by splitting: every reported number still
comes from one existing native report. A later enhancement can carry concrete
product/category IDs from the first result, but it should not guess them.

## Live wording suite

The runner now contains two sets:

- `assistant-multi-question-cases.mjs`: the original **22** cases (18 answerable
  including one single control + 4 guards).
- `assistant-multi-question-expanded-cases.mjs`: **53** new cases (45 answerable
  + 8 guards).

Total: **75 cases per store**:

- **63 answerable** = 62 compound cases plus one single-template control;
- **12 guards**;
- **142 independently evaluated answer parts** per store.

New live coverage by group (per store): ASR/fillers 8, additional connectors 4,
Traditional/mixed 3, coordinated frames 5, ticket counts 2, context follow-ups 4,
multi-intent 2, English expanded 17, guard 8. Added to the original groups
(ranking, revenue ranking, period, sales, qty, AOV, category, stock, catalogue,
dead stock, search and follow-up).

The backend unit matrix adds 13 new test methods with 94 exact positive split
assertions and grouped negative guard/list cases. Together with the pre-existing
decomposer/answer/router tests and the full backend suite, these run offline in
seconds and are the first line of regression defence before live acceptance.

## Final deployed results

Functional code tip for this pass: `f79a72e4`. It builds on the first delivery
`d73aea05`; intermediate tested slices were `cabbe93c` (surface/connector wording),
`f3a6db7a` (terse time follow-ups), `db18ae10` (rankings after date inheritance),
`56920c26`/`d2046ce5` (pronoun guards) and `f79a72e4` (deterministic quantity
total + unit-as-category guard).

Runtime on Demo and SKR was `f79a72e4` for the measurements below. Evidence was
collected before the final documentation/tooling-only commit.

| Check | Demo | SKR |
| --- | ---: | ---: |
| 75-case wording suite | **75 / 75** | **75 / 75** |
| Answerable (62 compound + 1 control) | **63 / 63** | **63 / 63** |
| Guards | **12 / 12** | **12 / 12** |
| Compound answer parts checked | **142** | **142** |
| Independent SQL checks for ranking/qty parts | **30 / 30** | **30 / 30** |
| Compound end-to-end median | **1131 ms** | **1557 ms** |
| Compound end-to-end P95 | **2610 ms** | **2970 ms** |
| Compound end-to-end max | **3380 ms** | **4481 ms** |

Additional parity checks on the same runtime:

- Existing 121-case diversity suite: Demo **114/114 + 7/7 guards**, SKR
  **114/114 + 7/7 guards**. One Demo latency outlier (8179 ms, answer still
  correct) was removed by a clean rerun (max 2297 ms).
- Full backend Maven suite: **1783 tests, 0 failures, 0 errors, 4 skipped, 299
  suites** (`.local/ai-multi-question/full-tests-expanded-f79-summary.txt`).
- Independent SQL oracle checked every product-unit ranking, product-revenue
  ranking and quantity series in the 75-case run against `ai_rpt_sale_item` and
  `ai_rpt_product`, read-only: **60/60** (30 per store).

Evidence (ignored local files):

- `.local/ai-multi-question/final-f79a-demo-r2/demo.json` (clean Demo 75/75)
- `.local/ai-multi-question/final-f79a/skr.json` (clean SKR 75/75)
- `.local/ai-multi-question/final-f79a-reconciliation.json` (60/60)
- `.local/ai-multi-question/expanded-regression-121-f79a-demo-r2/demo.json`
- `.local/ai-multi-question/expanded-regression-121-f79a/skr.json`
- `.local/ai-multi-question/expanded-probe-round3.tsv` (offline splitter probe)

During concurrent deployments a few requests returned transient 502/504 or a
latency-only miss; those were not counted as answer-quality passes. The table is
the clean rerun, not a relaxation of the checker. `--suite=expanded`, `--suite=base`
or `--suite=all` selects the set; every timed request remains bounded by its
per-case budget.

## Run the wording suite

```powershell
node scripts/ai-eval/evaluate-assistant-multi-question.mjs --suite=expanded \
  --stores=demo,skr --env-file=.env --output-dir=.local/ai-multi-question/run
python scripts/ai-eval/reconcile-assistant-multi-question.py \
  --demo=.local/ai-multi-question/run/demo.json \
  --skr=.local/ai-multi-question/run/skr.json \
  --env-file=.env --output=.local/ai-multi-question/run/reconciliation.json
```

Useful focused classes:

```powershell
mvn -q "-Dtest=AssistantQuestionDecomposerTest,AssistantQuestionDecomposerExpandedTest,ReportAdhocRouterTest,ReportPeriodResolverTest,FollowUpSupportTest,AssistantFastPathRouterTest,FillReportSlotsNodeTest" test
```

## Remaining boundary

The matrix is a large combinatorial regression set, not a claim that every
possible sentence is covered. New product names, new languages or genuinely new
metrics still need intent/slot/report support. Splitting alone cannot make an
unsupported calculation safe. The policy is unchanged: answer each supported
question from its native report; keep no-support checks specific; never fill a
missing answer with a different metric.
