# 低门槛上手与门店绑定方案（v0.2 设计）

日期：2026-12-26  
状态：**v0.2.0 已实现 P0 + 大部分 P1 体验，品牌站已上线并用真实新门店验收（2026-12-26）**；原文保留作为完整目标设计。

## 0. 实现状态（对照原文）

### 已在本轮实现

- 首屏两个入口：`Create my AI workspace`（打开托管 onboarding）与 `I already have an
  Orithos store`（展开 v0.1 的门店登录 fallback）。
- 品牌站 `/assistant/start`：两步 AI_ONLY 开店（门店/自动 slug/时区外的必填项、老板账号）；
  slug 自动生成、可改、实时查重、保留字拒绝；提交 `/api/trial-signup` 时带
  `intent=AI`、`initialDataMode=empty`、`deliver=extension`。
- `/api/trial-signup` 对 AI-only 开店支持零 register、转发 `intent`；完成开店后由服务端用新账号
  换租户 token，只在 `deliver=extension` 时返回，普通网页注册不返回 token。
- 一次性 `state` nonce（`chrome.storage.session`，30 分钟过期）+ `externally_connectable`
  白名单（`orithos.com.au` / `*.orithos.com.au`）；background `onMessageExternal` 校验
  origin/state 后写 session 并消费 nonce。页面中的 "Open store setup" 等仍只走规范门店 origin。
- 交接成功后同一个 onboarding 标签页自动走 tenant 的
  `/auth/bootstrap?token=…&next=/connections`，因此扩展的 **Connect my POS** 打开的是已登录的
  `/connections`，而不是 `/login`。这条续接在真实生产注册中通过（2026-12-26）。
- 新的 AI-only 侧边栏状态：读取现有 `/api/integrations/connectors/sources` 与
  `/api/integrations/connectors/sources/{id}/readiness`，真实显示 Products / Sales / Stock /
  Costs；`no_source` / `syncing` / `partial` / `ready` 驱动 CTA 和 starter prompt。
- `Connect my POS` / `Check again`、读只读连接页 `/connections`、关闭面板后回来会重新检查；
  同步中每 20 秒静默刷新；非管理员 403 显示不可用提示，不误报“已就绪”。
- 问答后的 CTA 改造成只读 allowlist route → 规范 tenant origin 的按钮；打开/聚焦门店页；
  记录原 POS tab；侧边栏出现 `Return to my POS` 并可切回。
- 首次成功回答后（仅在当前 POS 站点可授权时）出现软性的“是否在 POS 上显示按钮”提示，而不是
  安装时或首次打开就弹 Chrome host permission。
- 测试：38 个单元测试；主 E2E 54 断言；额外 readiness E2E（mock 连接器 API）与真实
  `orithos.com.au` → 扩展的 external-message handoff E2E；品牌站 onboarding API 契约脚本。
- 真实上线验收：品牌站 `07e13de`（Dokploy Done）执行真实新注册 → handoff → `/connections` →
  侧边栏 readiness `no_source`。随后用 **SCA 的 Shopfront 商店**在独立 AI-only 子域名
  `sca-ai-qa-5d1ph.orithos.com.au` 做真实验收：POS `b6392511` 修复 `LegacyApiPolicy` 误挡
  `/api/integrations/shopfront-ai`（之前误显示永久 loading）后，Shopfront SCA 向导弹窗可保存/测试并连接；
  `INITIAL_SNAPSHOT` + `INITIAL_SALES`（2026-09-28..2026-12-26，90 天）成功 → readiness READY →
  真实 AI 问答成功。`sca.orithos.com.au` 已是 POS_ENABLED 门店，不能当 AI-only 新店重名；
  验收门店 `sca-ai-qa-5d1ph` 暂时保留，旧的无数据 QA 门店 vendor 171/172 已删除。

### 原文中尚未实现（下一步）

- **服务端扩展专用 grant / 撤销页**：当前沿用 v0.1 的门店 Bearer token，扩展只在本地约束
  规范 origin；没有新增 `POST /api/auth/extension/exchange`、`extension_grant` 数据库表或
  `设置 → 已连接的设备/扩展` 撤销 UI。token 的租户校验仍由现有后端负责，不能把本文的
  "audience-bound grant" 当作已完成。
- **多门店切换**：当前 Chrome 会话仍只保存一个 active store。品牌页与 token 已带门店身份，
  但扩展没有 session map / 门店选择器 / “添加门店并保留旧会话”。这需要后端门店列举接口与
  一轮扩展状态改造，未在本轮交付。
- **用户自定义时区/GST/营业时间**：AI_ONLY 开店用后端默认；门店设置可在现有 Orithos 里后续
  修改。本轮没有把这些字段接入 onboarding 表单。
- **服务端 typed actions / route registry**：扩展端对现有 `ui.route` / `card.cta.route` 做
  allowlist 适配（stock/replenishment 等，见 `extension/lib/actions.js`），但没有改后端
  assistant 响应 schema；`highlightProductIds` 之类新参数还没有后端支持。
- ~~品牌站上线~~：已上线；`/assistant`、`/assistant/start`、0.2.0 下载均 200 并已通过真实注册验收
  （见交付报告 §4/§5）。
- 自定义域名 ownership 验证、旧 POS 适配器级深链、当前屏幕读取等 P2 项未做。

## 1. 先给结论

用户路径应当是：

> **安装扩展 → 创建/登录 Orithos 身份 → 创建或确认自己的门店（自动获得子域名） →
> 在 Orithos 页面授权只读连接旧 POS 并等待同步 → 看到“数据就绪” → 回到旧 POS
> 标签页的侧边栏提问 → 需要操作时跳到该门店的 Orithos 页面查看/确认 → 回到原来的 POS 标签页。**

这条路径里有三个互相独立、不能混在一起的“授权”：

1. **Orithos 身份**：你是谁（用户名/邮箱、密码或 passkey）；
2. **门店数据授权**：你允许 Orithos 读取哪家店的哪些 POS 数据、用于什么；
3. **Chrome 站点权限**：Chrome 允许扩展在哪个旧 POS 网站上显示 `Ask Orithos` 小按钮。

第 3 项只是“让按钮出现”的本地权限，**不决定 AI 能看哪家店的数据**。AI 看哪家店，只由
Orithos 服务端的账号/门店授权决定；页面的域名、URL 或页面内容都不能改变这个决定。

## 2. 推荐的首次路径

目标：用户只做 **3 个决定**（新用户/老用户、连接哪个 POS、确认门店信息），其余自动填好。

### 步骤 0：点开扩展

侧边栏第一屏不再一上来就要求输入 `https://xxx.orithos.com.au`。改为两个入口：

```text
把 Orithos AI 放到你已经在用的 POS 旁边

[ 我是新用户，创建我的 AI 工作台 ]   ← 主按钮
[ 我已有 Orithos 门店，登录 ]        ← 次按钮
```

补充链接：`先了解方案` → `orithos.com.au/assistant`。

**不要在侧边栏里重做完整的注册页。** 点击后打开一个带上下文的 Orithos 网页：

```text
https://orithos.com.au/assistant/start?source=chrome&state=<random>&ext=<extensionId>
```

网页负责注册、密码管理器、passkey/验证码、条款和 POS 授权页；注册成功后通过一次性的
handoff code 把“门店 + 受限扩展授权”交回扩展（见 §4）。这样以后改注册流程不需要频繁更新扩展包。

### 步骤 1：创建或确认门店（自动分配子域名）

新用户只填最少字段：

- 店铺名称（例如 `Northside Wine & Spirits`）
- 门店显示名（默认 = 店铺名）
- **门店地址 slug**（自动从名称生成，允许改，例如 `northside-wine`）
- 时区（默认 `Australia/Melbourne`，可按州/门店改；其余 GST、币种等默认 `en-AU`/AUD）

界面直接显示结果：

```text
你的门店主页将是
https://northside-wine.orithos.com.au
之后 AI 打开的销售、补货、商品页面都在这里。
```

服务端行为：

1. 校验 slug（`[a-z0-9-]`、不以连字符开头/结尾、长度限制、保留字拒绝）；
2. 唯一性检查，并在创建工作区的同一事务里占位，避免两个人抢同一个地址；
3. 直接创建 **AI_ONLY 工作区**（不创建假收银机、假库存、假销售）；
4. 返回规范化的 `storeId/outletId/tenantSlug/storeOrigin`；扩展只保存这些规范值。

老用户：输入/粘贴门店地址或由品牌站登录页找到门店；不需要重新创造子域名，复用已有
`<slug>.orithos.com.au`。如果该账号名下有多家店，进入一个“选择门店”页面。

> **不要把 slug 设置藏在高级设置里**，也不要把整段 `https://…` 让用户手写。自动生成、
> 允许改、实时检查、当场预览，是兼顾上手速度和用户自主性的做法。

### 步骤 2：授权读取旧 POS 数据（在 Orithos 网页完成）

从侧边栏的状态卡点 `连接我的 POS`，打开托管在 Orithos 网页的连接页（可放在
`orithos.com.au/connect` 或租户 `/<store>/connections`）。界面写清楚：

```text
连接你的 POS 数据
连接后 Orithos 可以：读取你的商品、库存、销售和成本（只读）
Orithos 不会：改价、改库存、替你在原 POS 收银
你可以随时在 设置 → 数据连接 中断开

[ 连接 Shopfront（只读） ]   [ 其他 POS（登记等候名单） ]
```

关键规则：

- 旧 POS 的账号/密码/Token **只交给 Orithos 的后台同步 worker**；扩展、侧边栏、AI prompt
  都不接触这些凭据；
- 只对支持只读 API/连接的 POS 展示“连接”；没有真实适配器的 POS 诚实显示“暂未支持/等候名单”，
  不承诺“任意 POS 一键接入”；
- 授权页记录：连接的 POS、授予的数据范围、操作人、授权时间、上次同步时间/覆盖情况；
- 数据连接按门店 outlet 隔离，不能跨商户/跨门店读取。

### 步骤 3：等待同步并在侧边栏显示“数据就绪度”

同步期间侧边栏显示一张状态卡，而不是让用户对着空白聊天框猜：

```text
正在读取 Northside Wine 的数据
✓ 商品目录        ✓ 当前库存
✓ 销售（最近 56 天）  … 成本/供应商 正在补
目前可以问：销售表现、库存、热销商品
暂时不能答：利润建议（缺成本）

[ 同步完成后通知我 ]   [ 查看连接详情 ]
```

就绪度不要求“全有或全无”：

| 已有数据 | 可以回答的范围 | 不能回答/必须说明 |
| --- | --- | --- |
| 商品 + 库存 | 库存现况、缺货 | 没有销量不能算补货量 |
| 商品 + 库存 + 56 天销售 | 销售表现、库存、补货建议（有数据依据的部分） | 缺成本不能给利润/毛利结论 |
| 再加上售价/成本/税 | 价格、毛利空间 | 缺交期/MOQ 不给精确采购到货日 |
| 数据不完整/过期 | 只回答已覆盖部分，并显示数据时间 | 不假装完整、不拿假数据补齐 |

同步完成后，把 starter prompt 换成基于已覆盖数据的可选问题：

```text
数据已就绪 · 数据截至 今天 09:42
[ 本周销售表现 ]  [ 哪些商品缺货 ]  [ 本周热销前五 ]  [ 哪些商品该补货 ]
```

这一步是“问答成功率/用户上手速度”的核心：用户不该在第一问才发现没有数据或没有成本。

### 步骤 4：回到旧 POS 标签页开始问

侧边栏顶部始终显示门店徽标，例如 `Northside Wine · 已连接`，点击可看：

- 门店主页（规范 URL）
- 数据连接状态/数据截至时间
- 切换/添加门店
- `在 Orithos 中打开`（跳完整助手）

新用户在步骤 1–3 完成后，扩展把用户带回打开过的旧 POS 标签页；如果找不到就打开一条
提示“回到你的 POS 标签页，点击工具栏的 Orithos 图标即可”。不自动关用户的 POS 标签页。

### 步骤 5（可选、延后）：在旧 POS 页面显示按钮

第一次刚安装时**不要**立刻弹 Chrome 的 host permission 请求。等用户至少成功完成过一次
问答后，在回答底部/设置里再问：

```text
想在这个 POS 页面右下角常驻一个「Ask Orithos」按钮吗？
只会在你选中的这个 POS 网站上显示，不读取页面内容。
[ 显示按钮 ]   [ 以后再说 ]
```

这就是 v0.1 已有的站点级授权：`chrome.permissions.request({origins:["https://pos.example.com/*"]})`。
它只负责按钮的展示；**和 AI 数据授权没有任何关系**。

## 3. 用户路径状态机

```text
[未安装] → [已安装/未登录]
     │                 ├─ 新用户 → [创建 AI 工作台 + 子域名] → [未连接数据]
     │                 └─ 老用户 → [登录/选门店] ────────────────┐
     │                                                              ↓
     │                             [数据同步中] → [部分就绪] → [就绪]
     │                                                              ↓
     └──────────────────────────────→ [可在旧 POS 旁问答]
                                                    ↓
                                         [可选：启用页面按钮]
                                                    ↓
                                     [问答 → CTA 到门店页面查看/确认]
                                                    ↓
                                         [返回旧 POS 标签页]
```

对老用户：如果该店已连接过 POS 且数据可用，直接落在 `[就绪]`，不再要求重复连接/同步。
对没有数据的新用户：允许打开聊天，但显示就绪度而不是假装能答经营问题。

## 4. “怎么确保是用户授权的商店网站？”

### 4.1 数据授权不由页面 URL 决定

即使侧边栏是在 `wrong-store.com` 的旧 POS 页面上打开的，扩展也不能因此读取另一家
Orithos 门店的数据。规则是：

```text
当前页面 hostname / tab.url  ──只用于──→ 是否允许显示 Ask Orithos 按钮（Chrome 本地权限）

Orithos 扩展授权 grant / token ──才决定──→ 能查哪家店、哪个 outlet、哪些数据
```

因此：

- 扩展在本地只记录 `activeGrantId` 和 `lastPosTabId`，不根据 `tab.url` 去猜 store；
- 所有 assistant 请求发到 grant 里的**规范门店 origin**，带这个 grant 的 token；
- 用户切换到另一家店必须显式从“已授权门店列表”里选；扩展重新向服务端换取该店的 token/grant，
  不能只是改 UI 标题；
- 如果用户把某家 Orithos 门店的地址粘贴给扩展登录，登录响应里的 `subdomain/redirectHost`
  必须与请求使用的一致，否则拒绝建立 session。

### 4.2 v0.2：把普通登录 token 升级成可撤销的“扩展专用授权”

v0.1 使用门店登录得到的 Bearer token，范围仍由服务端权限控制；这对 pilot 够用。但更严谨的
做法是让用户在网页上明确同意一次：

```text
允许 Orithos Assistant for Chrome 访问：
✓ 查看 Northside Wine 的销售、库存、报表与补货建议
✓ 打开这家店的 Orithos 页面（只打开，不替你提交任何更改）
✗ 不能修改价格、库存、顾客或收银数据

设备：Chrome on Windows · 2026-12-26
[ 允许 ]   [ 取消 ]
```

服务端生成一条 `extension_grant`：

```json
{
  "grantId": "eg_...",
  "userId": 12,
  "storeId": 34,
  "vendorId": 5,
  "outletId": 9,
  "tenantSlug": "northside-wine",
  "storeOrigin": "https://northside-wine.orithos.com.au",
  "scopes": ["assistant.read", "orithos.open"],
  "createdAt": "...",
  "lastUsedAt": "...",
  "revokedAt": null
}
```

要求：

- token / grant 在服务端与 `storeId/outletId` 绑定；**后端在解析租户时校验请求的
  Host/tenant 与 grant 的 store 一致**。不能只靠扩展端拼“正确”的 URL。
- `assistant.read` 只读；`orithos.open` 只用于打开页面，不等于允许写。写操作仍然回到
  Orithos 网页中由用户正常确认。
- 用户在 `设置 → 已连接的设备/扩展` 可以看到、撤销；撤销后旧 refresh token 立即失效。
- token 的受众（audience）可绑定到扩展 ID；token 不写进页面 DOM、不给 content script。

### 4.3 网页 → 扩展的安全交接

推荐用 **一次性 handoff code**，而不是让用户在侧边栏重复输入密码：

1. 扩展生成随机 `state` 和短期 `code_verifier`，打开带 `state` 的 Orithos 托管页面；
2. 网页完成注册/登录/授权后，向扩展发送
   `{ type: "ORITHOS_HANDOFF", state, code }`（仅允许来自白名单 Orithos origin 的
   `externally_connectable` 消息）；
3. 扩展核对 `state`、`sender.origin` 是否在允许的 Orithos 域名内；把 code 交给后端
   `POST /api/auth/extension/exchange`（code 60 秒过期、一次使用、绑定 verifier）；
4. 后端返回该 grant 的短期访问 token（及可选 refresh token）；扩展把它放在
   `chrome.storage.session`，重新渲染“门店已连接”。

任何非 `orithos.com.au` / `*.orithos.com.au` 发来的 handoff 消息一律忽略；这不是“页面 URL 授权”，
而是对可信注册流程的认证握手。

### 4.4 Chrome 站点权限的边界

启用旧 POS 按钮时，Chrome 只给扩展一个 origin 的 host permission：

- 该权限只允许扩展在这个 origin 的页面运行 `content.js` 和显示按钮；
- `content.js` 不包含 token、不读页面 DOM/输入框/表单，只发 `ORITHOS_OPEN_PANEL`；
- 即使恶意页面伪造点击，最多只能尝试打开已经由用户启用的侧边栏，拿不到任何数据；
- 站点权限随时可以在设置里移除；移除后扩展注销动态脚本并清除本地 enabled 列表。

如果多个门店共用同一个旧 POS host（例如同一套 SaaS 上的不同商户），**不能按 hostname
自动判断是哪个 Orithos 门店**：页面 URL 只代表“这里可以显示按钮”，当前 AI 门店仍是用户
在扩展里明确选择的那家。面板顶部的门店徽标必须始终可见。

## 5. 自定义门店资料：先自动填好，再让用户确认

“让用户先自定义好”是对的，但不要变成一张长注册表。建议拆成：

### 5.1 开店时（必填/可改）

- 店铺名 → 自动生成 slug
- 门店显示名
- 时区（默认 Melbourne，可改）
- 门店类型（酒类/杂货/便利/其他；影响 starter question 和文案）

### 5.2 首次同步后（自动预填，用户可改）

- 币种、GST、会计/税制设置（已有默认）
- 营业时间、周末/公共假日（后续可选；影响“今天/本周”的口径）
- 数据来源/连接状态、数据截至时间
- 默认回答语言/回答长度（扩展本地偏好）

### 5.3 这些资料怎么被用

- 门店名/时区/币种用于 AI 报告口径、日期边界、金额显示和来源标签；
- `storeOrigin`（slug）用于所有 CTA/深链和“在 Orithos 中打开”；
- 如果以后修改 slug：旧域名 301 到新域名、grant 的 `storeOrigin` 更新、扩展重新拉取
  context；历史聊天中不缓存绝对 URL。

不要为了“自定义”先问交期、MOQ、供应商条款等只有连接数据后才知道的字段；先给价值，再逐步补充。

## 6. 问答后的操作：跳到哪个页面、怎么回来

### 6.1 三种目标，优先级不同

| 操作目标 | 方案 |
| --- | --- |
| 查看/确认 Orithos 数据（销售报表、库存、补货建议、价格建议、采购草稿） | 打开或聚焦该门店的规范页面：`https://<tenantSlug>.orithos.com.au/<route>` |
| 修改数据（改价、下采购单、调库存） | 只打开该门店的对应页面/草稿，由页面内正常确认；扩展从不提交写请求 |
| 回到旧 POS 完成操作 | v0.2 不做自动点击；先保留原 POS 标签页打开，面板提供“返回 POS” |

“跳转到 POS 店页面”如果指 **Orithos 里的门店页面**，v0.2 就能做得很顺；如果指**旧 POS 自己的
管理页面深链**，需要每个 POS 适配器登记可信的路由模板（例如商品详情 URL），不能靠 LLM 猜 URL，
也不能模拟点击/填表。首期建议只做 Orithos 门店页面深链。

### 6.2 CTA 的契约（不要相信 LLM 输出任意 URL）

assistant 响应新增或规范化一组 typed actions，由服务端/动作注册表生成：

```json
{
  "actions": [
    {
      "id": "open_replenishment",
      "label": "Review replenishment in Orithos",
      "routeId": "stock.replenishment",
      "params": { "highlightProductIds": [101, 208] },
      "mode": "open_orithos"
    }
  ]
}
```

- 扩展只认识 allowlist 里的 `routeId` 和少量安全参数（IDs、日期范围）；
- 目标 URL 由 `grant.storeOrigin + routeRegistry[routeId]` 构造；任何 `javascript:`、外站、
  `//evil`、不在 allowlist 的 path 一律拒绝；
- `params` 做类型、长度、ID 白名单校验；不得放顾客姓名/电话/支付信息；
- 目标必须来自同一个 grant 的 storeOrigin，不能跳到另一家店或任何外部网站；
- 服务端也可以继续返回兼容的 `ui.route`；v0.1 的路径白名单逻辑保留作为第二道检查。

### 6.3 打开与返回

1. 用户点 `Review replenishment in Orithos`；
2. 扩展在新标签页打开门店对应页面（如果该店页面已开着，则聚焦那个 tab）；
3. 侧边栏保留在窗口中，顶部出现 `已打开 Orithos · 返回我的 POS`；
4. 点“返回我的 POS”用之前记录的 `lastPosTabId` 调 `chrome.tabs.update(tabId,{active:true})`，
   若原 tab 已不存在则提示/不操作；
5. 用户可以在 Orithos 页面查看、确认或取消；任何写操作仍由页面正常鉴权/确认；
6. 答案原文中的“Opened …”继续改写成“ready to open”，不假装已经打开。

### 6.4 示例：从问答到落地页

```text
问：哪些商品该补货？
答：18 个商品需要补货……（数据来源/数据时间）
    [ 在 Orithos 查看补货清单 ]

点按钮 → 新标签页：
https://northside-wine.orithos.com.au/stock/replenishment?highlight=101,208

侧边栏：
已打开 Orithos 补货审核 · [ 返回我的 POS ]
```

这里用户看到的不是通用首页，而是已经定位到相关实体的页面；回跳成本也低。

## 7. 需要补的技术模块（基于现有 v0.1）

### 7.1 前端/扩展

- 首屏改成 `创建我的工作台 / 登录已有门店`，移除对完整密码注册表单的依赖（保留 v0.1
  token 登录作为 fallback）；
- 新增 onboarding 状态管理：`unauthenticated → workspace_created → connecting → syncing →
  partial_ready → ready`；
- `externally_connectable` 白名单 + state/code handoff；一次性 code 换 token；
- 门店徽标、门店切换、连接状态/数据时间/就绪度卡片；
- 显式 `grantId/activeStore`；切换门店必须重新授权/重新拉 context；
- typed action 渲染：`打开/聚焦`、`返回我的 POS`；
- 可选的“首次问答后再询问是否添加 POS 按钮”。

### 7.2 品牌站/注册

- `/assistant/start`：接收 `source=chrome` 和 `state`，注册/登录成功后完成扩展授权页并发送
  handoff；
- 复用现有 AI-only 注册流程，增加：
  - slug 自动生成、检查、确认、子域名预览；
  - 完成注册后直接展示该门店子域名；
  - `连接 Chrome 助手` 入口，让网页先注册的用户也能一步连到扩展。

### 7.3 POS 后端

建议新增的最小接口/字段：

| 能力 | 目的 |
| --- | --- |
| `POST /api/auth/extension/exchange` | 一次性 handoff code + verifier 换扩展专用 grant/token |
| `GET /api/extension/context` | 返回授权门店、`storeOrigin`、角色、`workspace_mode`、数据就绪度、数据时间 |
| `POST /api/extension/grants/{id}/revoke` 或用户设置页撤销 | 让用户随时收回某设备的扩展授权 |
| 登录/token 响应返回规范 `subdomain/redirectHost/storeId` | 扩展不需要猜/写死门店地址 |
| assistant 响应的 `actions[]`（typed） | 从 LLM 自由文本升级为路由注册表驱动 |
| 同步状态/覆盖度接口（如果已有 `/api/sync-health`，复用并裁剪） | 驱动“能问什么/不能问什么”的就绪度 UI |

后端必须校验 grant 的 store 与请求 tenant/Host 一致；扩展端 URL 白名单只能作为第二道防线。

### 7.4 暂不纳入

- 全平台统一的“一个邮箱帐号管理所有门店”的账户体系重构（先支持一店一登录 + 多店选择接口；
  如果要做，另立账号/身份项目）；
- 自定义域名（后续 DNS TXT/CNAME 验证 + 证书 + allowlist）；
- 旧 POS 任意页面的自动深链/自动点击；
- 读取旧 POS 页面文本/截图（应做独立的 opt-in “当前屏幕”模式并先评估隐私/提示词注入风险）。

## 8. 需要优先验收的场景

1. 新用户从侧边栏开始：不输入完整域名，3 个决定内创建 AI 工作空间并拿到子域名；
2. 子域名自动生成后可改、被占用/保留字有明确错误、创建成功后扩展顶部门店徽标正确；
3. 用户授权的是自己的门店和只读范围；staff/非 owner 不能越权连接 POS；
4. 账号 A 的 token 在账号 B 的租户域名上被服务端拒绝；切换门店必须重取授权；
5. 同步中/部分就绪/就绪三种状态都真实反映数据，不显示无依据的“已就绪”；
6. 用户在错误的网页/旧 POS 标签页打开侧边栏，AI 仍只回答其授权门店的数据；
7. CTA 只能打开授权门店的 allowlist 页面；非法 route/外站/`javascript:` 被拒绝；
8. 点 CTA 后新标签页落在对应门店页面；侧边栏“返回我的 POS”能切回原 POS 标签页；
9. 2 个门店的账号能明确选择和切换，不把 A 店问答/CTA 串到 B 店；
10. 撤销扩展授权/断开 POS 连接后，旧 token/旧 tab 的请求立即失效。

## 9. 实施顺序建议

**P0（最影响上手）**

- Web-assisted 注册/登录 + 一次性 handoff；
- 自动 slug/子域名 + 创建后规范 store 信息；
- 首屏 `新用户/老用户` 两个入口；
- 数据就绪度状态卡（复用现有连接器/同步 health）。

**P1（体验闭环）**

- 扩展专用 grant + 撤销页；
- 多门店选择/切换；
- typed actions + 规范门店 CTA + “返回我的 POS”；
- 首次问答后再询问是否添加 POS 按钮。

**P2（再扩张）**

- 自定义域名 / 多店统一身份；
- 旧 POS 适配器级深链模板；
- 显式 opt-in 的“当前屏幕上下文”模式。

一句话：**让用户在 3 个决定内得到“这是我自己的店、数据已经就绪、答案能落到我的店页面”
的确定感，而不是先看一张长注册表或一个空白聊天框。**
