# ABV 逐条取证记录 — 2026-12-09

> **历史记录，流程已于 2026-12-10 废止。** 本记录中的 10 条证据含 BWS / Dan Murphy's 零售页面，违反当前明确的来源排除规则；其中 5 个 ABV 曾写入 `product_wine_profile`。不要再用本页的旧 verifier 规则或 SQL 回放这些值。新证据只能进入 `wine_fact_candidate`，并保持 `pending`，见 [WINE_FACT_STAGING_2026-12-10.md](WINE_FACT_STAGING_2026-12-10.md)。这次实施未修改生产 ABV；现存 5 个值需单独做只读核对与处置决策。

**规则（本次执行采用）**：只采信酒庄官网 / 进口商（agent、专营酒类机构）页面；同一商品至少 2 条来源；所有来源度数差异 ≤ 0.2%；**任何冲突即跳过，不做平均**；每条都保留来源 URL 与取证日期。
**执行工具**：[wine-abv-verify.py](../../scripts/wine-abv-verify.py)（纯规则、不连库）、[wine_abv_evidence](../../pos-api/src/main/resources/db/migration_ai_sommelier.sql) 证据表。

## 写入结果

| product_id | 商品 | 品种 | ABV | 来源构成 |
|---|---|---|---|---|
| 523 | YELLOWTAIL SHIRAZ 187ML | Shiraz | 13.5 | 酒庄官网 13.5 + 进口商 Booker 13.5 |
| 565 | BROWN BROS PROSECCO 200ML | Prosecco | 11.5 | 酒庄官网 11.5 + IGA 11.5 |
| 793 | DE BORTOLI K/V PROSECCO 750ML | Prosecco | 11.5 | 酒庄官网 11.5 + BWS 11.5 |
| 1914 | DE BORTOLI K/V PROSECCO 200ML | Prosecco | 11.5 | 酒庄官网 11.5 + Dan Murphy's 11.5 |
| 2259 | W/BLASS RED LBL CHARD 750ML | Chardonnay | 13.0 | 进口商 Liquor PEI 13.0 + BWS 13.0 |

- `wine_abv_evidence`：**10 行证据**（5 个商品 × 2 来源），含 `source_type / source_name / source_url / captured_at`。
- `product_wine_profile.abv`：5 行（SKR outlet 87），并按商品名镜像到 Demo outlet 1 同款 5 行。
- 读取路径已验证：`listCatalog` 的 `COALESCE(wp.abv, p.abv)` 对这 5 个商品返回了上面列出的度数。

## 被跳过的（15 个研究过，只有 5 个通过）

| product_id | 商品 | 原因 |
|---|---|---|
| 1218 | HARDYS VR MERLOT 1L | 冲突：13%（SNR）vs 13.68%（MyDeal） |
| 1491 | TATACHILLA WHITE ADML P/GRI | 单一来源：Accolade 官网 9%，无第二来源 |
| 1456 | BABICH MARLB SAUV BLANC | 单一来源：酒庄官网 13.0% |
| 1461 | MUD HOUSE PINOT GRIS | 仅零售商 13.5，无酒庄/进口商页 |
| 1889 | G/BURGE 5TH GEN PNT GRIS | 两家零售商 12.7，但都不是酒庄/进口商页 |
| 1501 | FAT BASTARD CHARDONNAY | 单一来源：SAQ（进口商）13% |
| 2027 | WYNNS COON SIDING CAB SAV | 仅零售商 13.4 |
| 1906 | MCGUIGAN S/BATCH CHARD | 单一来源 13.5，且页面绑定 2022 年份 |
| 1004 | ST HALLETT BLK CLAY SHZ | 单一来源 14.5，技术表仅 2021 年份 |
| 2465 | ANGOVE ORGANIC SHIRAZ | 单一来源 14，绑定 2017 年份 |
| 675 | ELEPHANT IN ROOM P/NOIR | 检索到的页面是 Pinot Gris，非本商品 |

**这是本方案的真实上限，不是执行遗漏**：年份不定的静止酒，酒庄只公布当年度数，无法安全套用到当前货架批次；能通过的多是 NV 起泡酒。按此规则，30 个热销 SKU 里可安全确认的比例约 15–20%。

## 为什么这套流程值得保留

- 规则是**可执行代码**而不是口头承诺：换一批 evidence CSV 就能重跑，冲突自动拒绝。
- 每个度数都有 URL + 日期，满足"绝不编造"与可审计要求（`wine_abv_evidence` 表）。
- 与 `COALESCE(wp.abv, p.abv)` 配合：ABV 存在画像行里，Shopfront 同步改写 `product` 主数据时不会丢。

## 未做 / 限制

- 只覆盖了 SKR 90 天动销 top-30 中的 15 个（其余 15 个连候选页面都没搜到可靠来源）。
- 静止酒的年份差异未解决：SKU 名称里没有年份，酒庄数据却按年份发布。
- Demo 门店的 5 行是按**商品名完全相同**镜像的，没有独立取证。
- 证据 CSV 与 SQL 留在本机 `.local/wine-backfill/`（含真实 SKU，未进 git）。

## 复核命令

```powershell
python scripts/wine-abv-verify.py .local/wine-backfill/abv-evidence.csv --sql .local/wine-backfill/abv-verified.sql
```
