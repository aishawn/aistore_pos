# 酒类画像回填执行记录 — 2026-12-09

**做了什么**：用生产同款解析逻辑（`WineLexicon`）把 2,295 个 wine-like SKU 解析成结构化画像，写入 `product_wine_profile`（`source='parsed'`）。**只写这一张表，不改商品主数据、不改价格/库存、不改 Shopfront 同步字段。**

## 结果

| 指标 | SKR (outlet 87) | Demo (outlet 1) |
|---|---|---|
| wine-like 商品 | 2,295 | 2,295 |
| 解析出具体画像 | **1,663（72%）** | 1,663 |
| 仅能落到通用默认（跳过） | 587 | 587 |
| 非酒类被过滤 | 45 | 45 |
| 写入行数 | 1,663 | 1,663 |
| 幂等重跑 | 0 新增 | 0 新增 |

写入后库内 `product_wine_profile` 共 **3,326 行，全部 `source='parsed'`**（此前为 0）。`source != 'curated'` 的语义使这些行仍标记为 `inferred=true`，UI 的"推断值"提示不变。

### 画像分布

| 酒型 | 行数 |
|---|---|
| red | 1,021 |
| white | 579 |
| sparkling | 47 |
| rosé | 15 |
| fortified | 1 |

Top 品种：Shiraz 390、Pinot Noir 198、Cabernet Sauvignon 182、Chardonnay 182、Sauvignon Blanc 142、Pinot Grigio 88、Merlot 73、Pinot Gris 47、Riesling 45、Prosecco 45。

## 顺带修的两件事

1. **候选集截断（上一轮）**：`listCatalog` 原来 23 条 `name LIKE` + `LIMIT 800`，而实际有 2,295 个 wine-like → 已改品种正则 + `LIMIT 4000`，真库验证返回 2,295 行。
2. **澳洲 POS 名称缩写**：`SHZ / CHD / CAB SAUV / S/BLANC / SSB / P/GRIGIO / SPK` 这类缩写之前完全解析不出来。已在 `WineLexicon.normalize` 加入整词展开（多词组合优先，正常单词不动），并加了真实 SKU 名称的回归测试。没有这一步，回填覆盖率会从 72% 掉到约 20%。

## 可回滚

```sql
-- 只删本次生成的解析行；已策展的 curated 行不受影响
DELETE FROM product_wine_profile WHERE source = 'parsed';
```

## 关于 ABV / 产区 / 年份的自动获取（未写入）

试过唯一合规的公开数据源 **Open Food Facts（ODbL）**：12 个热销酒款里有 9 个能按条码匹配到商品，但**全部没有 ABV 字段**（`nutriments.alcohol_100g` 对葡萄酒基本为空）。OFF 只能确认商品身份，给不了度数。

再用公开搜索抽查了 5 个热销 SKU，能查到度数，但**来源之间互相矛盾**，且与年份/规格绑定：

| SKU | 查到候选 | 冲突 |
|---|---|---|
| De Bortoli KV Prosecco 200ml | 11.5%（酒庄官网） | 无冲突，酒庄自述 |
| McGuigan Single Batch Rosé 750ml | 13%（酒庄英国站） / 12.5%（零售商） | **冲突** |
| Chandon Brut NV 750ml | 12.5%（IGA） / 12%（IWSC，美国瓶） | **冲突 + 市场不同** |
| Angove Organic Shiraz 750ml | 14%（2017 年份） | 年份绑定，当前年份未知 |
| Hardys VR Merlot 1L | 13.68%（2022 年份） / 13%（另一零售商） | **冲突** |

结论：**ABV 不能靠抓取自动写进生产库**。原因不是技术，是数据责任：
- 单一来源写错 = 向顾客/监管提供了错误酒精度；
- 同一 SKU 多来源冲突 40%，无法自动裁决；
- 现有表只有 `source` 一个字段，不能表达"这个 ABV 来自哪个页面、哪一年份"的逐字段溯源。

## 建议的 ABV 正规路径（按可靠性排序）

1. **供应商商品文件**（Metcash/ILG 主数据）——本来就有 ABV，且是门店的法定供货依据。POS 里已有 `product.metcash_msc` 字段，说明这条链路存在。拿到 CSV 我可以直接写导入器。
2. **酒标背面拍照 → 现有 `WineLabelVisionService` → 员工确认**——合规、可审计，覆盖动销 top-50 半天可完成。
3. **Wine-Searcher API**（付费）——有官方接口，但要预算与法务确认。
4. ✗ 抓 Vivino / Dan Murphy's / BWS：无授权、TOS 禁止、品鉴词有版权，且 ABV 数据本身也不可靠。

## 限制

- 画像的"干度/酒体/单宁/橡木/果香"仍是**品种风格先验**，不是这款酒的真实品鉴词；`inferred=true` 保持诚实标注。
- 587 个 SKU 名称里没有任何品种/产区/年份信息（如 `19 CRIMES RED BLEND`），只能等人工或外部数据补齐。
- 产区仅 60 行、年份 35 行——名称里很少写产区；这部分同样依赖供应商数据或酒标。
- 生成的 SQL 与 TSV 留在本机 `.local/wine-backfill/`（含真实 SKU，未进 git）。
