# Report period wording: the "this month / 12月" regression

This is a follow-up to [ASSISTANT_MULTI_QUESTION_WORDINGS.md](ASSISTANT_MULTI_QUESTION_WORDINGS.md).
The compound-question pipeline was working; the remaining defect was in the
report-period vocabulary used before/inside it.

## Observed failure

On the `000d476b` runtime, two store questions at the same time returned a
wrong-period result for SKR:

| Question | Runtime before fix | Answer |
| --- | --- | --- |
| `这一个月哪一款卖得最好` | report period `2026-12-25`–`2026-12-25` | SKR: "所选期间没有已完成销售记录…" |
| `12月哪一款卖得最好` | report period `2026-12-25`–`2026-12-25` | SKR: the same no-data answer |

The control `这个月哪一款卖得最好` used `2026-12-01`–`2026-12-25` and
correctly returned **CARLTON DRAUGHT CAN 375ML, 407 units** on SKR. The data and
the ranking query existed; only two spellings of the period were missing.

Demo made the same bug easier to see because it had a sale on the 25th: the
same two questions returned the **one-day** ranking (169 units of C/DRY) instead
of the month-to-date ranking (1011 units). On SKR that day had no completed
sale, so the wrong one-day window surfaced as an empty "no data" message.

## Root cause

The intent was already correct (`report_top_product`); this was not a missing
sales row, sync problem or ranking SQL error.

1. `ReportPeriodResolver.fromQuestion` had a whitelist of period words. It knew
   `这个月`/`本月`/`this month`, but not `这一个月` or a month name such as
   `12月`/`十二月`/`December`.
2. When no period phrase matched and the classifier supplied no usable date,
   the resolver's documented default applied: **today only**. That is why both
   stations showed `2026-12-25`–`2026-12-25`.
3. The same vocabulary was copied in other pipeline stages. A wider live run
   found a second, related bug: `AssistantQuestionDecomposer.inheritPeriod`
   did not regard month wording as an explicit period. In a compound turn such
   as `这一个月营业额多少？12月客单价多少？` it prefixed the second clause
   with the first clause's resolved dates. The injected ISO range then beat
   the named month. `过去一个月…` was similarly replaced by the prior clause's
   full-month range. The fix therefore covers both the resolver and the
   inheritance check instead of only adding two synonyms to the leaf parser.

## Period semantics now implemented

All windows use the bound store timezone (`Australia/Melbourne`) and inclusive
business dates; the internal upper bound remains exclusive at next midnight.

| Form | Resolved window | Examples |
| --- | --- | --- |
| Current month, relative | First day of this month through **today** (month-to-date) | `本月/本月份`, `这个月/这个月份`, `这一个月/这月`, `当月/当前月/当前月份`, `this/current month`, `month to date`, `month-to-date`, `MTD` |
| Previous calendar month | Full calendar month | `上个月/上一个月/上月/前一个月/前月`, `last/previous/prior month` |
| Two calendar months ago | Full calendar month | `上上个月/上上月/上上一个月`, `month before last` |
| Named month without year | Full calendar month, latest occurrence not in the future | `12月`, `12月份`, `十二月`, `十二月份`, `December`, `Dec`; in Dec 2026 `12月` is Dec 2026, in Jan 2027 it is Dec 2026 |
| Named month with explicit year | Full named month including leap years | `2026年12月`, `2026年度十二月份`, `二〇二五年十二月`, `December 2025`, `December of 2025`, `Dec, 2025` |
| Named month with relative year | Full named month | `今年12月`, `去年十二月`, `前年12月`, `明年1月`, `上一年12月`; `this/last/previous/next/coming December` |
| Rolling N months | Trailing window ending today: `today.minusMonths(N).plusDays(1)` through today | `过去一个月`, `最近12个月`, `过去三个月`, `past two months`, `last 6 months`, `previous 3 months` |
| Existing single date/ranges | Unchanged single day or explicit range | `12月14日`, `2025年12月14日`, `December 14`, explicit ranges |

### Deliberate boundaries

- A bare month means the **whole calendar month** (`12月` on Dec 25 is
  `2026-12-01`–`2026-12-31`), while a relative current-month phrase means
  month-to-date (`这一个月` is `2026-12-01`–`2026-12-25`).
- A month plus a day is still a single day; `12月14日` is not widened to
  December.
- `一个月` / `12个月` as a duration is not treated as January/December.
  A prefix such as `过去/最近/past` is required for the rolling interpretation.
- Bare English `may` is ambiguous with the modal verb. Without a year or a
  prefix such as `this/last`, it is only accepted when visibly capitalised as
  `May` and is not followed by a pronoun/auxiliary (so `May I see…` and
  `How may sales improve?` are not month reports).
- Invalid day-months such as `31 February` remain invalid/fallback instead of
  becoming a whole-month February range.
- `本月/这个月` retains its pre-existing month-to-date behaviour. Adding more
  synonyms must not turn it into a full-month or rolling window.

## Layers changed

| Layer | Change |
| --- | --- |
| `ReportPeriodResolver` | Deterministic parsing for relative/named/rolling months; whole-month helper; optional Chinese/Arabic/English year; explicit month beats missing model slots; calendar guardrails |
| `AssistantFastPathRouter` | Recognises month periods for deterministic sales, AOV and total-quantity routes, including Chinese/English names and rolling months; does not steal product rankings; bare modal `may` excluded |
| `AssistantQuestionDecomposer` | Calls `ReportPeriodResolver.mentionsMonthPeriod` before injecting a prior clause's dates, so a later month clause keeps its own wording; added regression coverage for both single and compound turns |
| `evaluate-assistant-multi-question.mjs` | New `period` suite; month period tokens computed from the Melbourne business date at run start; `all` includes base + expanded + period (105 cases/store) |

## Wording coverage added

The new live set is
`scripts/ai-eval/assistant-multi-question-period-cases.mjs`: **30 cases per
store** = 27 single-question controls + 3 compound turns. It covers:

- the two screenshot questions and Chinese-numeral month names (`十二月`, `十二月份`);
- year-prefixed months (`2025年12月`, `去年12月`, `2026年12月`) and the
  latest-not-future rule when the current date is in another month;
- relative/rolling months (`上上个月`, `过去一个月`, `过去两个月`, `past two months`);
- English month names, abbreviations and explicit years (`December`, `Dec 2025`,
  `December of 2025`, `average ticket in December`);
- the same period words across **ranking, sales, average ticket, quantity**;
- month-relative wording passed through total-quantity detection;
- three compound turns where each part has its own calendar window:
  `这一个月营业额多少？12月客单价多少？`,
  `上个月营业额多少？这个月哪一款卖得最好？`,
  `12月营业额多少？过去一个月卖了多少件？`.

New deterministic unit tests add named/relative month windows, Jan/Dec wrap,
English names, rolling months, invalid-date precedence and modal `may`; the
decomposer test guards against inherited dates overriding a later month clause.

## Final verification

Functional code and measured runtime: `8eda78c4cf8c0b435edc1e61215388f43fe960b1`.
Both Demo and SKR reported this SHA for backend and frontend after the final
functional push. All measurements below are from clean runs on that runtime.

### Screenshot regression before/after

| Store | Question after fix | Report period | Result |
| --- | --- | --- | --- |
| SKR | `这一个月哪一款卖得最好` | `2026-12-01`–`2026-12-25` | **CARLTON DRAUGHT CAN 375ML**, 407 units, AUD 1215.68 |
| SKR | `12月哪一款卖得最好` | `2026-12-01`–`2026-12-31` | same month leader: 407 units |
| Demo | `这一个月哪一款卖得最好` | `2026-12-01`–`2026-12-25` | **C/DRY 330ML**, 1011 units, AUD 2735.33 |
| Demo | `12月哪一款卖得最好` | `2026-12-01`–`2026-12-31` | same: 1011 units |

The no-data SKR response is gone; the SKR answer now matches its month-to-date
ranking. Demo's wrong one-day count is also gone. Both answers are deterministic
`report_top_product` results, timezone `Australia/Melbourne`.

### Suites

| Check | Demo | SKR |
| --- | ---: | ---: |
| New month-period suite | **30 / 30** | **30 / 30** |
| Single period cases (27) | **27 / 27** | **27 / 27** |
| Compound period cases (3; 6 parts) | **3 / 3** | **3 / 3** |
| Full multi-question suite (base 22 + expanded 53 + period 30) | **105 / 105** | **105 / 105** |
| Full answerable (65 compound + 28 single) | **93 / 93** | **93 / 93** |
| Guards | **12 / 12** | **12 / 12** |
| Compound answer parts | **148** | **148** |
| Independent SQL: final full run | **46 / 46** | **46 / 46** |
| Independent SQL: new period subset | **15 / 15** | **15 / 15** |
| Existing 121-case diversity regression | **114 / 114 answerable + 7 / 7 guards** | **114 / 114 + 7 / 7** |
| Full backend Maven suite | **1795 tests / 299 suites, 0 failures, 0 errors, 4 skipped** | same code |

Final 105-case latency (end-to-end; includes mixed cases, not only this fix):

| Metric | Demo | SKR |
| --- | ---: | ---: |
| Compound median | 1028 ms | 1395 ms |
| Compound P95 | 2853 ms | 2978 ms |
| Compound max | 3570 ms | 3777 ms |

Independent SQL aggregates (read-only against `ai_rpt_sale_item` / `ai_rpt_product`)
covered every product-unit ranking, product-revenue ranking and quantity series
in the recorded responses: **92/92** across both stores (46 each). In the
month-only subset that was **30/30** (15 each: 9 unit-ranking + 6 quantity parts).
For cases with a native expectation, sales and AOV parts were checked separately
by the runner against the native overview API for the same period; all passed.

### Evidence (ignored local files)

- `.local/ai-multi-question/period-initial-demo.json` — `000d476b` before fix (wrong Dec-25 window)
- `.local/ai-multi-question/period-initial-skr.json` — `000d476b` before fix (wrong Dec-25 empty window)
- `.local/ai-multi-question/final-month-8eda/demo.json` — final Demo 105/105
- `.local/ai-multi-question/final-month-8eda/skr.json` — final SKR 105/105
- `.local/ai-multi-question/final-month-8eda-reconciliation.json` — independent SQL 92/92
- `.local/ai-multi-question/period-8eda/demo.json`, `period-8eda/skr.json` — focused 30/30 each
- `.local/ai-multi-question/period-8eda-reconciliation.json` — month subset SQL 30/30
- `.local/ai-multi-question/final-month-diversity-8eda/demo.json`, `skr.json` — 121-case regression
- `.local/ai-multi-question/full-tests-month-period-2-summary.txt` — backend summary

## Remaining boundaries

This round covers month vocabulary and the routing/inheritance seams it exposed.
It does not make arbitrary calendar arithmetic or unsupported aggregation safe:
quarter/year-only windows (`今年`, `Q4`), arbitrary comparisons across periods,
cross-result entity references and unsupported metrics are still outside this
fix. Existing guardrails and native report templates remain the source of truth;
when a period is ambiguous or unsupported, the system must not silently answer
for a different window.
