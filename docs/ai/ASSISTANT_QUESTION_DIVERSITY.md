# Assistant question diversity evaluation

This evaluation complements unit tests and the short smoke matrix with realistic
ways store staff ask about sales and stock. The goal is not to prove that every
sentence works, but to find whole classes of missed wording before users do.

## Cases

The corpus is in
[`scripts/ai-eval/assistant-question-diversity-cases.mjs`](../../scripts/ai-eval/assistant-question-diversity-cases.mjs).
It contains **121 cases**: 114 answerable questions and 7 accuracy guards.

| Group | Cases | Examples / what it exercises |
| --- | ---: | --- |
| Product ranking wording | 32 | 最畅销、最热卖、最受欢迎、销量冠军、最抢手; top-selling, hottest, number-one seller, plural best sellers; traditional Chinese, emoji, mixed language |
| Ranking periods | 17 | 昨晚, 大前天, 这个月, 上星期, 上周末, 过去三天, 最近一周, last seven days, explicit ISO/Chinese dates |
| Sales / profit wording | 23 | 营业额、流水、卖了多少钱、毛利、生意怎么样; takings, made, revenue, gross profit, how did we do |
| Units and average ticket | 12 | 卖了多少件、多少瓶啤酒、wine units; average ticket, transactions, 几单、几笔 |
| Category ranking | 4 | 哪类、哪个品类、category sold best, English and Chinese |
| Stock, catalogue, dead stock, search | 15 | positive units, negative stock, inventory value, product lookup/count, dead stock, product search |
| Revenue-ranked products | 5 | 销售额最高的五款商品、红酒销售额最高; top products by revenue; three/five/ten limits |
| Multi-turn refinement | 6 | 那今天呢、那前天呢、那上周呢、只看啤酒、给我看前三名就行 |
| Accuracy guards | 7 | profit/worst/staff/cross-store rankings, case/box units, weather, delete request |

Each answerable case declares the expected intent, resolved store-timezone date
range, result limit, category class and/or search text. Expected dates are mapped
from the current `Australia/Melbourne` date at run time, so cases do not expire.

## How to run

The runner uses only Node's built-in `fetch`, logs in with the existing local
environment file, and never writes credentials to its output.

```powershell
# Full run on both stores
node scripts/ai-eval/evaluate-assistant-question-diversity.mjs

# One store / one group / one case
node scripts/ai-eval/evaluate-assistant-question-diversity.mjs --stores=demo
node scripts/ai-eval/evaluate-assistant-question-diversity.mjs --groups=followup
node scripts/ai-eval/evaluate-assistant-question-diversity.mjs --id=rank-zh-revenue-wine

# Optional independent read-only SQL oracle after a live JSON result exists
python scripts/ai-eval/reconcile-assistant-question-diversity.py `
  --demo .local/ai-question-diversity/final-3c840a54-demo/demo.json `
  --skr .local/ai-question-diversity/final-3c840a54-skr/skr.json `
  --env-file .env `
  --output .local/ai-question-diversity/reconciliation.json
```

The Node runner checks HTTP success, intent, fallback use, resolved period, store
timezone, limit, category, search text, days, chat-only routing and latency
(default 5 seconds). For total sales and average ticket it compares the answer
with `/api/reports/native-overview`; for unfiltered revenue rankings it compares
the ordered revenue sequence with the same native endpoint. The Python oracle
independently reconciles every product-unit ranking, revenue ranking, quantity
series and category ranking, including category-filtered requests.

## First live baseline and fixes

The initial run against Demo on build `81f736b4` passed **89 of 109 answerable**
questions and **4 of 8 guards**. The failures clustered into root causes rather
than isolated phrases:

| Example failure | Root cause | Fix |
| --- | --- | --- |
| `昨天卖得最多的三款商品` returned one row | Chinese numeral before `款` was not parsed as a limit | Quantifier-aware limit parser and singular/plural best-seller rules |
| `昨天哪款红酒最畅销` opened wine recommendations | `REPORT_CONTEXT` omitted ranking synonyms, so the workflow router ran first | Report wording checked before wine/spirit/grocery navigation |
| `昨天哪款啤酒最受欢迎` showed Boatrocker (1) instead of C/DRY (169) | Category filter used case-sensitive `LIKE '%beer%'` against `BEER` | PostgreSQL `ILIKE`; expanded category aliases for red wine, cider, snacks, drinks, spirits |
| `昨晚`, `过去三天`, `这个月`, `上星期`, `上周末` resolved to today/last week | Missing relative-time synonyms and word-number parsing | Extended `ReportPeriodResolver`; `上周末` no longer consumed by `上周` |
| `Which wines are slow-moving recently?` was a sommelier navigation | Slow-moving was not a report keyword | Added to report routing context; "recently" defaults to 30 days |
| `现在有多少种商品是负库存` returned catalogue size | Broad product-count shortcut matched `有多少…商品` | Negative-stock wording excluded from product count |
| `昨天销售额最高的商品` answered by units | No saved-revenue ranking template existed | Added native `report_top_product_revenue` (`SUM(amount) DESC`), answer formatting and tests |
| `昨天利润最高的商品` showed total-store sales | Generic yesterday-profit shortcut matched it | Product-level profit ranking excluded and sent to unsupported-report clarification |
| `昨天哪家门店营业额最高` showed this store's sales | Cross-store comparison not classified as restricted | Added cross-store comparison restriction |
| `昨天总共卖了多少箱` ran unit report | Individual-unit template cannot convert packs | Specific unit clarification before classification |
| `那只看啤酒呢` / `给我看前三名就行` changed the period | Follow-up retained filters but not always prior context | Limit-only refinement reuses prior intent/period/category; ILIKE fixes filtered rows |

## Final live results

Deployed runtime **`3c840a543a26096ea3d64294cec545c0c90b2423`** (latest code commit
for this evaluation), both Demo and SKR:

| Metric | Demo | SKR |
| --- | ---: | ---: |
| Answerable cases | 114 / 114 | 114 / 114 |
| Accuracy guards | 7 / 7 | 7 / 7 |
| Report end-to-end latency median | 957 ms | 1024 ms |
| Report p95 | 2382 ms | 2220 ms |
| Report max | 3735 ms | 3438 ms |
| Independent SQL/report oracle checks | 68 / 68 | 68 / 68 |

The 136 oracle checks comprise product-unit rankings, revenue rankings, daily
quantity series and category rankings compared with independent read-only SQL;
sales, AOV and unfiltered revenue ranking numbers also matched the native
overview inside the Node runner. Zero rows are accepted only when the database
also has no matching category sales (for example red wine on SKR that day).
The results are point-in-time and the suite is a regression floor, not a claim
that every possible paraphrase has been enumerated.

## Guardrails retained

- Supported report answers remain deterministic SQL/formatting; the fast model
  only selects an allowed intent and slots, with a strict JSON Schema.
- Unsupported metrics get a specific clarification rather than a different
  metric's result. No per-product profit, per-staff, cross-store or pack-size
  figures are fabricated.
- All business data reads are read-only and scoped to the authenticated outlet.
  Test accounts in local `.env` are used for read-only GET/POST assistant calls;
  no business rows or settings are written by the runner or the SQL oracle.
