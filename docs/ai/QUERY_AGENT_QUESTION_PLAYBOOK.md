# Query Agent 问法地图与验收口径

更新：2026-12-26。本文记录门店用户可能怎样自然提问、当前支持的边界，以及容易混淆的相邻指标。真正回答前仍由 capability registry、slot allowlist、period/tenant guards 和现有报表模板约束。

## 状态图例

- **回答**：已有注册的只读能力能精确回答。
- **澄清**：缺少必要条件（例如排名没给时间、单品库存没给商品），应追问，不能默认今天或拿全店数据代替。
- **拒绝**：没有这个精确能力；要明确说明，不能换成相邻指标。
- **确定性/其他流程**：由已有规则或工作流处理，不归 query agent 的十项报表能力。

## 1. 销售额 / 营业额

可答问法（同一 `report_sales`，含 GST；现有答案同时提供已审计的 storewide 毛利）：

- “昨天营业额多少？”“前天生意怎么样？”“2026-12-24 收银机一共进了多少钱？”
- “帮我看看 12月24日的营收额。”“上周六的营业额是多少？”“这个月到目前为止卖了多少钱？”
- “What was our turnover on 2026-12-24?”“How much came through the till yesterday?”
- “What were the takings?”“Give me a sales summary for yesterday.”

边界：不是件数、客单价；`report_sales` 提供全店毛利，但**单品毛利排行**仍未支持。

## 2. 售出件数

- “昨天卖了多少件商品？”“2026-12-24 啤酒一共卖了多少瓶？”
- “前天 Peroni 卖出几瓶？”“How many cans of beer did we sell on 2026-12-24?”
- “What was our total units moved yesterday?”

边界：“瓶/罐/件”是计数单位，不是商品名。一个品类（如 啤酒/beer）是**品类范围**，回答应说“「beer」类商品”，不能把它写成单个 SKU。箱/盒/pack 的换算没有可靠依据，必须澄清而不是把件数当箱数。

## 3. 平均客单价 / 交易笔数

- “昨天平均每单消费多少？”“前天一共开了多少张单？”
- “What was our average docket yesterday?”“How many tickets / transactions did we have?”
- “成交多少笔？”等交易笔数问题由 `report_aov` 回答，其中包含交易笔数。

边界：不是销售额，也不是购买人数。

## 4. 商品销量排行（件数）

- “昨天卖得最好的是？”“前天销量前三的葡萄酒有哪些？”“最走量的 5 个单品是什么？”
- “哪款啤酒卖得最火？”“最畅销的是什么？”“昨天最抢手的三款啤酒。”
- “What were the top five products by units sold yesterday?”“Which beers flew off the shelves?”

单数问法（哪款…/卖得最好/最畅销/最走俏/卖得最火/最走量）应为 1 行；明确说前三/前五/前十则按 N；未说数量且不是单数问法默认 10、最多 50。`sales` 在英语商品排行里没有金额词时按件数，这一规则对 `turnover/takings/revenue` 不适用——这些是金额。

## 5. 商品销售额排行

- “昨天销售额最高的五款商品是什么？”“2026-12-24 按营业额给商品排个前三名。”
- “前天靠哪三款商品贡献的营业额最高？”“哪些商品带来的收入最多？”
- “Top 5 products by revenue yesterday.”“Rank the top 3 products by turnover on 2026-12-24.”
- “Which products rang up the most revenue?”

边界：缺少时间段必须澄清；品类销售额排行未支持；商品利润/毛利排行未支持。`营业额`、`turnover`、`takings` 在“商品 + 排行/最高/前 N”语境下应按金额，不是件数。

## 6. 品类销量排行

- “昨天哪类货卖得最多？”“前天按件数算，销量最高的品类是哪个？”
- “Which category moved the most units on 2026-12-24?”
- “Top-selling category yesterday.”

边界：只按**销量/件数**，没有品类销售额排行；不能把商品销量排行冒充品类排行。

## 7. 单品当前库存

- “现在 Peroni 还有多少瓶库存？”“Peroni 的库存还有多少？”
- “Do we have any Peroni left in stock right now?”“How much VB CAN is in stock?”
- “查一下 SKU … / barcode … 的库存。”

边界：这是当前门店快照，不是历史库存；多个商品模糊匹配时要列候选项并要求准确名称或条码，不能选一个冒充答案。`Peroni` 会匹配到 pepperoni 等非啤酒，当前安全行为是要求更精确名称。

## 8. 全店库存概况

- “目前店里一共有多少件存货？”“现在库存一共有多少件？”
- “现在库存为负数的商品有多少个？”“有多少商品是负库存？”
- “How many units are in stock altogether?”“How many products have negative stock?”

边界：回答正库存件数/商品数和负库存异常数；**不能**回答“完全没库存/零库存/缺货商品数量”，那需要另一个未注册指标。也不能用全店概况回答“库存数量最多的商品排行”。

## 9. 库存资金占用

- “哪几个商品占用的库存资金最多？”“库存资金占用最高的商品有哪些？”
- “Which products are tying up the most cash in inventory?”“库存值最高的商品。”

边界：固定前 8 个，不支持自定义前几名；成本覆盖不足会标 `incomplete`。用户说“前五/前 10/top 5”时应拒绝并提示固定前 8 的措辞，不能悄悄给 8 行。答案会给出已知成本的库存小计、覆盖商品数、未计价/停用商品提示，因此该总额同样受成本覆盖限制。

## 10. 滞销商品

- “哪些商品卖不动？”“最近哪款酒滞销了？”“店里有哪些压了很久卖不动的货？”
- “哪些啤酒最近 60 天一瓶都没卖出去，但还有库存？”
- “Which stocked products had zero sales in the last 14 days?”

默认回溯 30 天；用户明确说 60/14 天按该窗口；同时要求有库存且期间销量为 0。问“卖得最差”是不同指标，不支持。包含“但还有库存”的同一句不能被分句器拆成“库存页面”。

## 11. 连续追问

同一 thread 内可继承上一个有效报表上下文：

- `2026-12-24 按销量排前三的商品有哪些？` → `那啤酒呢？` → `按销售额呢？` → `只看前五名` → `那 2026-12-23 呢？`
- 应分别变成：`report_top_product` + limit=3 → 加 category=beer → 切 `report_top_product_revenue` → limit=5 → 换日期，其他过滤保留。
- `按销售额排前五的商品是什么？` 缺时间 → 澄清；`那只看葡萄酒` 保留 tentative capability 和 limit，同时仍缺时间；`2026-12-24` 才执行。
- 有待澄清状态时，简短的槽位补充（例如上面的“那只看葡萄酒”）会先交给 query agent；不能被“葡萄酒”这类词抢到推荐工作流。
- `2026-12-24 哪个商品卖得最好？它现在还有多少库存？` 是两个子问题，第二个应使用第一个的商品焦点/明确名称；无法继承时应追问，不查全店。

## 12. 常见拒绝边界（应 fail closed）

- 员工、收银员、供应商、品牌、客户排行 → `unsupported`，不改用商品排行。
- 单品毛利/利润、赚多少钱排行、品类销售额排行、预测、原因分析 → `unsupported`/已有 scope guard。
- 两个日期/两个品类“哪个更高/outperform/outsell” → 比较澄清（包括 “Did beer outsell wine on …?”）；不能只答其中一边、加总成另一个问题或跳到葡萄酒推荐。
- 完全没库存商品数 → 拒绝；不能答负库存数或目录商品数。
- 库存数量最多排行 → 拒绝；不能答全店库存概况或库存资金占用。
- “最差/卖得最少” → 拒绝；不能倒序用销量排行。
- “箱/盒/pack 多少件” → 澄清；没有可靠箱规换算。

## 13. 隐私与非报表

- 电话、邮箱等客户联系方式 → 现有权限/隐私边界拒绝或需明确客户目录查询；不会把电话交给 planner。
- “有多少人买”/最近购买最多用户 → linked-customer 数据限制；不是销量/交易笔数。
- 问候、教程、导航、改价、删数据等 → 不是只读报表能力，走原有流程或拒绝写操作。

## 14. Web 回归的验收要点

对每个问法，除了看最终 `answer`，还应检查：

1. `intent`/`fastPathId` 与实际能力一致；`evidence.outcome` 为期望的 answered/needs_clarification/unsupported；
2. 日期、品类、商品、limit 等 slots 不丢条件，答案数字与报表行数/口径一致；
3. 单数排行只有 1 行；自定义库存值名次被拒绝；品类件数文案写的是品类范围；
4. 复合答复每个 `parts[i].evidence` 独立；整体 coverage 只在所有子答完整时为 complete；
5. 拒绝时不出现相邻报表的数字，不改成另一个问题；
6. 比较相邻问法：营业额 vs 销量、revenue vs units、stock summary vs stock ranking、stock value vs stock quantity、storewide gross profit vs product margin。

UI 验证只使用 SKR 当前门店、只读问题；测试请求会进入现有聚合指标，不能当作自然用户采纳率。指标里 `providerReportedCostUsd` 缺失时是 null（未知），不是 $0。
