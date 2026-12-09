# 酒类画像覆盖率审计（只读）— 2026-12-09

> **快照说明：**本报告在同日后续 ABV 回填前执行，后续曾向 5 个商品写入 ABV；这些旧值的来源组包含当前明确排除的零售商。请不要把下文“with ABV = 0”当作当前线上状态。该历史写入尚未在本次候选层改造中处置，见 [ABV 逐条取证历史记录](WINE_ABV_EVIDENCE_2026-12-09.md) 与 [新候选层](WINE_FACT_STAGING_2026-12-10.md)。

**环境**：Dokploy 上的 live POS 账本（`45.63.26.89:5432`，db `postgres`，PostgreSQL 18.7）。
**方式**：只读会话（`set_session(readonly=True)`），无业务写入，未读取客户/支付数据。
**脚本**：[audit-wine-profile-coverage.sql](../../scripts/audit-wine-profile-coverage.sql)（本机无 psql，用 [audit-wine-profile-coverage.py](../../scripts/audit-wine-profile-coverage.py) 执行同一份 SQL）。
**库内门店**：outlet 87（vendor 55，SKR）、outlet 1（vendor 1，Demo）、outlet 203（vendor 1，空目录）。

## 结果

| 指标 | outlet 87 (SKR) | outlet 1 (Demo) | outlet 203 |
|---|---|---|---|
| 在售商品（ACTIVE） | 10,875 | 10,875 | 0 |
| 有 region | 0 | 0 | 0 |
| 有 vintage | 0 | 0 | 0 |
| 有 abv | 0 | 0 | 0 |
| 有 volume_ml | 4,984 | 4,984 | 0 |
| 有 description | 4,422 | 4,422 | 0 |
| `product_wine_profile` 行数 | **0** | **0** | 0 |
| 口味维度（dryness/body/tannin/oak/varietal/food） | 全 0 | 全 0 | 全 0 |
| wine-like 商品（与推荐器同款关键词） | 2,294 | 2,294 | 0 |
| wine-like 中有 description | 1,063（46%） | 1,063 | 0 |
| `ai_sommelier_feedback` 事件 | 0 | 0 | 0 |

两个门店是同一份镜像目录（10,875 行完全一致），outlet 203 为空记录。

## 关键发现

1. **推荐 100% 依赖名称推断。** `product_wine_profile` 一行都没有，所以"干度/酒体/单宁/橡木/果香"全部来自 `WineLexicon` 的品种模板；同品种不同酒款得分完全一样。
2. **ABV 过滤现在必然返回空。** `product.abv` 全为 0 条，而无酒精请求按设计拒绝"ABV 未知"的商品 —— 这是上一步的安全规则，不是 bug。要启用无酒精/低醇推荐，必须先录 ABV（酒标背面、供应商 tech sheet、或门店合规录入）。
3. **region / vintage 也全空**，所以卡片上不可能出现产区/年份，只能靠名称解析。
4. **46% 的 wine-like 有 description 可解析，54% 只能靠名字**（如 `19 CRIMES CAB SAUV 750ML`、`HARDYS VR MERLOT 1L`）。
5. **原候选查询会截断。** `listCatalog` 原来是 23 条 `name LIKE` + `LIMIT 800`，只覆盖 2,294 个 wine-like 的约 35%，且按字母序截断 —— 字母靠后的酒款永远不会被推荐。已改为品种正则 + `LIMIT 4000`（新 SQL 实测返回 2,295 行，无截断）。
6. **反馈表为空**，`liked/bought/rejected` 学习闭环目前没有任何数据。
7. 热销榜前列是啤酒/预付卡/牛奶等非酒类；按酒类过滤后，90 天动销 top-30 全部缺 region/vintage/abv（`DE BORTOLI K/V PROSECCO 200ML` 125 件、`MCGUIGAN S/BATCH ROSE` 116 件等）。

## 对下一步的含义

- **Phase 1（名称解析回填）可以立刻做**：2,294 个 SKU 里 100% 有名称、46% 有描述，足以解析出酒型/品种/容量；产区/年份/ABV 需要外部数据源。
- **ABV 是硬缺口**：无酒精、低醇、以及"这款多少度"的事实问答都卡在这里。优先给动销 top-50 补 ABV。
- **反馈闭环无数据**：`/sommelier` 的 like/bought 按钮要么没被使用，要么没接到真实用户流量；在做学习排序前先确认埋点是否真的上报。

## 如何查看（门店页面）

登录后打开 `/sommelier/catalogue`（或从 `/sommelier` 首页进入）：

- 顶部汇总：酒款数、有画像的数量与覆盖率、有 ABV、已策展
- 搜索：名称、品牌、品类、品种、产区、条码
- 筛选：缺 ABV / 缺产区 / 缺年份 / 只有通用画像 / 无画像 / 仅策展 / 仅解析
- 每张卡片的 Missing 徽标列出缺口；**Add details** 跳到策展页并自动搜索该商品
- **Export CSV** 导出当前筛选结果，作为补资料清单

接口（只读、按 outlet 隔离）：

```
GET /api/ai/sommelier/catalogue?q=&missing=abv|region|vintage|varietal|profile&source=curated|parsed|none&limit=&offset=
GET /api/ai/sommelier/catalogue/export?q=&missing=&source=
```

2026-12-09 复核：`all 2,294 / parsed 1,663 / curated 0 / none 631`。

## 复现

```powershell
cd orithopos-master
python scripts/audit-wine-profile-coverage.py --outlet 87
python scripts/audit-wine-profile-coverage.py --outlet 1 --outlet 203
```

## 限制

- 只覆盖一个时间点的快照（2026-12-09），未验证今晚同步后是否变化。
- `wine-like` 用的是关键词/正则近似，和 Java `WineLexicon.looksLikeWine` 不完全等价（后者还会剔除啤酒、烈酒、食品和称重商品）。
- 未执行任何写入、DDL 或业务操作。
