# Orithos Assistant for POS — Chrome 扩展方案与实现

日期：2026-12-26  
版本：设计基线 v0.2.0；当前发布 v0.5.2（pilot）  
范围：Chrome/Chromium 116+、MV3、Orithos tenant API（无需改动 POS 后端）

## 1. 结论

不迁移 POS 的零售店，不需要为了用 AI 再换一套收银系统。给他们在 Chrome 侧边栏里加一个
**只读的 Orithos Assistant**：

1. 继续用原来的 POS 收银；
2. 用已有的 Orithos 门店账号登录（AI-only 工作区 + 已连接的门店数据即可）；
3. 在 POS 标签页旁边的侧边栏里提问，答案来自同一个 Orithos assistant；
4. 愿意的话，在一个 POS 站点上手动启用一个 `Ask Orithos` 小按钮，点它打开同一个侧边栏。

产品承诺应精确表述为：

> **保留你的 POS；让 Orithos 读取你愿意共享的门店数据；把 AI 问答放在收银员已经在的地方。**

本版不是一个“通用 POS 数据采集器”，也不声称“支持任何 POS 自动接入”。数据接入能力仍
取决于 Orithos 已有的连接器（目前真实跑通的是 Shopfront 只读链路）；扩展本身不抓取、
不登录、不导入旧 POS。

## 2. 为什么是这个方案

### 2.1 对比：网页/iframe 嵌入 vs Chrome side panel

| 方案 | 结果 |
| --- | --- |
| 在旧 POS 页面注入 iframe 打开 `app.orithos.com.au/assistant` | 租户页有 `X-Frame-Options: SAMEORIGIN`，跨域会话/第三方 Cookie 不可靠，窄屏样式也不受控。放弃。 |
| 只做一个网页 `/assistant`，让用户切标签页 | 能用，但离开 POS 标签页会打断收银/报表操作；不满足“在旧 POS 旁边”的体验。放弃。 |
| 浏览器扩展 + 原生侧边栏 | 在任意网页 POS 上都能出现，不要求旧 POS 改代码；面板宽度独立，Chrome 管侧边栏；可以用同一个租户 API。采用。 |
| 扩展抓取旧 POS DOM，把页面内容交给第三方 AI | 会把顾客信息、库存、销售暴露给扩展/第三方；DOM 脆弱，还有页面提示词注入。v0.1.0 明确不做。 |

### 2.2 对比：新建 AI 后端 vs 复用租户 assistant

**决定：复用现有 `POST /api/ai/assistant`，不新建模型网关、不复制 prompt。**

理由：

- 租户隔离、角色权限、日期/门店范围、数据截止时间、审计都在现有后端；
- 扩展只需要一个轻量 UI + 认证客户端，答案和网页版保持同一口径；
- 后端无需为了 pilot 发布新接口。

代价：

- 现有接口是整包 JSON，不是流式；本版接受。
- 现有 assistant 遇到“打开补货审核”等意图会返回 `navigate` + `ui.route`，扩展不能像 POS
  SPA 那样原地跳转；本版把它转成真实的 Orithos 新标签页 CTA（见 §5.4）。

## 3. 用户与边界

### 3.1 目标用户

- 澳洲酒类/杂货等零售店主，暂时不换收银 POS；
- 已在 Orithos 开通 AI-only 工作区，或愿意先只读连接门店数据；
- 收银员/店长在 Chrome 里操作旧 POS Web 后台，希望不切系统就能问销售、库存、补货问题。

### 3.2 三个维度不能混

这与 `2026-12-22-orithos-ai-first-pos-upgrade` 蓝图一致：

- `workspace_mode=AI_ONLY`：不要求启用 Orithos 收银；
- 权益/角色：仍由 Orithos 决定能否用 AI；
- 数据来源：旧 POS 的同步数据先进入 Orithos；扩展只请求 `surface=browser_extension`，
  不绕过租户范围。

### 3.3 v0.1.0 非目标

- 不替代/驱动旧 POS 的收银、退款、改库存、改价格；
- 不自动点击、填写、导航旧 POS 页面；
- 不把旧 POS 页面 DOM 发给 AI（后续可单独做 opt-in 的“只读当前屏幕”模式）；
- 不做 Chrome Web Store 正式上架（本版是官网托管的 unpacked pilot）；
- v0.1 原始限制：不做流式输出、跨设备历史同步、多账号同时登录。v0.5 已在输入框底部加入语音输入（优先复用门店 `/api/ai/transcribe`，未启用时尝试浏览器 Web Speech；转写文本进入可编辑草稿，不自动发送）；v0.5 仍不做流式输出。

## 4. 体验设计

### 4.1 首次使用

1. 从 `orithos.com.au/assistant` 了解方案/下载 zip，或在 `chrome://extensions` 加载
   unpacked `extension/` 目录。
2. Pin 扩展，在旧 POS 标签页点工具栏图标，侧边栏打开。
3. 输入门店地址（`skr`、`skr.orithos.com.au` 或完整门店链接）、用户名、密码。
4. 登录后看到首页：`Ask Orithos AI.`、四个 starter prompt、底部输入框。
5. 可选：右上角头像 → 设置 → `Button on your POS` → `Add button to this site`。
   Chrome 原生只询问这个站点；允许后，旧 POS 右下角出现 `Ask Orithos` 药丸按钮。

### 4.2 保留旧 POS 的视觉语言

- **品牌**：沿用 Orithos 官方 ring mark、`#f05a17` ring、`#c2410c` action orange、
  `#111b2c` ink、`#f4f7fb` canvas；设置里保留真实品牌色，不用通用紫渐变。
- **首页**：大号衬线 `Ask Orithos AI.` + 问候、半透明 quick cards、浅橙/浅蓝 wash，
  对应 `/assistant` 现有设计语言；窄面板自然变成 2×2 卡片而不是硬塞 4 列。
- **内容优先**：没有花哨聊天气泡；用户问题在右，回答在左，数据表/卡片直接嵌在回答里。
- **可信**：回答底部有 `Orithos store data · Data as of …`；读回答前能核对来源时间。
- **克制**：没有机器人头像/装饰 emoji；图标全部线性 SVG；动效只用于反馈，并尊重
  `prefers-reduced-motion`。
- **可恢复**：错误是面板内的可重试气泡，登录/网络/超时/权限拒绝/会话过期各有明确文案。

### 4.3 侧边栏宽度与主题

- 目标宽度 360–480px，最低验收 320px；首页/设置/消息在 320px 下无横向溢出。
- 支持系统暗色（`prefers-color-scheme: dark`），不依赖远程字体/图片。
- 所有操作可键盘到达：输入框 Enter 发送、Shift+Enter 换行、按钮 `:focus-visible` 可见。
- `dialog` 用原生 top-layer；`Escape` 关闭；设置里有内联 `role=status` toast。

## 5. 实现架构

### 5.1 组件图

```mermaid
flowchart LR
  subgraph POS["旧 POS 标签页（用户选择启用）"]
    CS["content/content.js\nShadow DOM 只渲染 Ask Orithos 按钮"]
  end
  subgraph EXT["Chrome 扩展（MV3）"]
    SW["background.js\nsidePanel 行为 + 动态 content script 注册"]
    SP["sidepanel.html/css/js\n登录、对话、设置"]
    ST["chrome.storage.session\nsession token + 当前 chat"]
    LP["chrome.storage.local\n偏好 + 已启用 POS origin"]
  end
  subgraph OR["Orithos tenant"]
    AUTH["POST /api/auth/token\nPOST /api/auth/token/refresh"]
    AI["POST /api/ai/assistant"]
  end
  CS -- runtime message: open panel --> SW
  SP -- permissions.request(origin) --> CH["Chrome optional host permission"]
  SW -- scripting.registerContentScripts --> CS
  SP -- Bearer token --> AI
  SP -- username/password over HTTPS --> AUTH
  SP <--> ST
  SP <--> LP
  OR --> AI
```

### 5.2 文件与职责

| 路径 | 职责 |
| --- | --- |
| `extension/manifest.json` | MV3；`side_panel`；`background` module；最小必需权限 |
| `extension/background.js` | 启动设置 `sidePanel.setPanelBehavior`；根据已授权 origin 同步动态 content script；处理来自 POS 按钮的打开请求 |
| `extension/sidepanel.html/css/js` | 侧边栏布局、登录、消息渲染、设置、权限/站点管理、状态提示 |
| `extension/content/content.js` | 只在用户启用的站点运行；Shadow DOM 药丸按钮；不读页面内容 |
| `extension/lib/store.js` | 门店地址规范化/保留字拒绝；只生成固定 HTTPS tenant URL |
| `extension/lib/api.js` | 登录、刷新、提问、超时、取消、一次瞬时重试、错误分类 |
| `extension/lib/storage.js` | session/local 存储 key、聊天裁剪（40 条） |
| `extension/lib/sites.js` | URL → match pattern、host 标签、Orithos 自身站点判断、已启用列表清理 |
| `extension/lib/format.js` | 表格单元格、时间/时区、卡片行列、响应裁剪、Orithos 路由白名单 |
| `extension/lib/markdown.js` | 基于 DOM 的极简 Markdown；不放任 AI 文本走 `innerHTML` |
| `extension/lib/i18n.js` | 120 个 EN/ZH 文案和 4 个 starter prompt |

### 5.3 认证链路（不保存密码）

1. 侧边栏把门店输入规范成 `slug`，只允许 `[a-z0-9-]`、禁止保留字（`app`/`www`/`api` 等）。
2. 用固定构造的 `https://<slug>.orithos.com.au/api/auth/token` POST
   `{username, password}`，`credentials: "omit"`，超时 20s。
3. 返回的 `{accessToken, refreshToken, expiresIn, user}` 只保留白名单字段（id/name/
   username/roleCode/workspaceMode），整个 session 进 `chrome.storage.session`。
4. 登录后清空密码输入框；任何存储、日志、聊天消息里都没有密码。
5. `chrome.storage.session.setAccessLevel({accessLevel:"TRUSTED_CONTEXTS"})`；content script
   永远拿不到 token。
6. 提问前若 token 距过期 <30s，先 `POST /api/auth/token/refresh`。若 `/assistant` 返回
   40100/40102 等过期标记，刷新再重试一次；刷新也失败则回到登录页并提示会话过期。
7. 用户主动退出：清 `orithos.session.v1` 与 `orithos.chat.v1.<store>`，清空内存、重置
   表单；页面上的 demo 会话和真实账号 scope 分离。

> 为什么不是 cookie 流：侧边栏跨源取租户 BFF 的 HttpOnly cookie 依赖第三方 Cookie
> 行为；扩展通过 Bearer token 直连同一 API 更可控，也天然不碰浏览器会话 cookie。

### 5.4 提问与答案

请求：`POST https://<store>.orithos.com.au/api/ai/assistant`

```json
{
  "question": "Show me this week's sales performance",
  "threadId": "opaque-from-previous-answer",
  "surface": "browser_extension",
  "responseLanguage": "en",
  "responseLength": "standard"
}
```

`Authorization: Bearer <accessToken>`。`threadId` 只从服务端响应回传；新对话会清空。

- **超时**：120s；用户可点停止（`AbortController`），停止后消息列表出现可重试气泡。
- **瞬时失败**：网络错误或 502/503/504/50200 自动退避 1.2s 重试一次；禁用 AI（50301）
  不重试。
- **答案渲染**：
  - 纯文本/Markdown → 安全 DOM 渲染，只允许指向 `*.orithos.com.au` 的链接；
  - `table.columns/rows` → 可横向滚动、表头 sticky、最多显示 40 行，超出提示剩余行数；
  - `cards` → 标题/类型/摘要/最多 3 个条目；与顶层回答重复的摘要/条目会去重；
  - `parts`（复合问题）→ 分节显示；
  - `dataAsOf/reportTimeZone` → 按门店时区格式化并显示来源；
  - `writeRequests` → 只提示“Orithos 没有改动你的 POS”，不执行任何写操作；
  - `ui.route` / `card.cta` → 只接受以 `/` 开头的同源租户路径；生成 `target="_blank"
    rel="noopener noreferrer"` 的 `Open …` 按钮。**不会改变当前 POS 标签页。**
- 对 `navigate` 类回答（如 “Opened replenishment review.”），面板文案改为
  “Replenishment is ready to open in Orithos.” 并给出真实按钮，避免“已打开但没打开”
  的假成功。
- 复制回答：`clipboardWrite`，toast 反馈。
- 历史：最多 40 条 per browser session；刷新/面板重开可恢复，重启 Chrome 不保留。

### 5.5 可选 POS 按钮（最小权限的核心）

1. 安装时 `host_permissions` 只有 `https://*.orithos.com.au/*`；
   `optional_host_permissions` 是 `http(s)://*/*`，需要用户主动授权。
2. 用户打开设置 → 当前 tab 若是普通 POS 页面（非 chrome://、非 Orithos 站点），显示
   `127.0.0.1`/`pos.example.com` 等 host 和 `Add button to this site`。
3. 点击时**在用户手势内**调用 `chrome.permissions.request({origins:["https://host/*"]})`。
   用户拒绝 → 不改任何状态，toast 说明“Chrome 未授予访问权限”。
4. 允许后：把该 origin 写入 `enabledSites.v1` → background 同步
   `chrome.scripting.registerContentScripts([{id:"orithos-pos-launcher", matches:[...],
   js:["content/content.js"], runAt:"document_idle", persistAcrossSessions:true}])` →
   对当前 tab `executeScript` 立即注入（幂等 guard 防重复）→ POS 右下角出现按钮。
5. 用户点按钮 → content script 只发 `{type:"ORITHOS_OPEN_PANEL"}` → background 调
   `chrome.sidePanel.open({tabId})`；失败时显示本地 hint，不抛错到页面。**按钮不读取、
   不上报页面内容。**
6. 页面刷新后由 Chrome 持久动态脚本自动注入；移除时 `permissions.remove`、更新列表、
   unregister、发 `ORITHOS_REMOVE_LAUNCHER` 消息，POS 页面回到原样。
7. 站点权限若被用户在 Chrome 设置里收回，`permissions.onRemoved` → `syncSiteScripts()`
   会清理本地列表并注销脚本；面板 `storage.onChanged` 刷新 UI。

> 测试时的自动化说明：真实 Chrome 的 optional host permission 是浏览器原生气泡，
> Playwright 无法点它。因此 E2E 仅在临时拷贝的测试构建中把 `http://127.0.0.1/*`
> 预加到 host_permissions，以便跑完授权之后的完整流程。**发布 manifest 保持所有 POS
> host 为 optional**，`npm run check` 会检查这一点。

关于 `tabs` 权限：Chrome 的 `activeTab` 只在用户点扩展图标后对那个 tab 生效；一旦用户
在侧边栏开着时切到另一个 POS tab，`tab.url` 就读不到，也没法请求那个 origin 的权限。
为了让“切换 POS 标签页后仍可管理按钮”稳定工作，本版声明 `tabs` 读取当前活动 tab 的
URL。代码只查当前窗口的 active tab，不枚举历史、不上报。隐私声明里逐项写明；Web Store
上架时这是需要在 listing 中解释的权限。

### 5.6 安全与隐私不变量

- **CSP**：`default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline';
  img-src 'self' data: https://*.orithos.com.au; connect-src 'self
  https://*.orithos.com.au; object-src 'none'; base-uri 'none'`。无远程脚本/内联脚本。
- 不接受来自页面的任意 URL 去 fetch；`store.js` 只允许规范的 slug 拼固定域名。
- `sanitizeOrithosRoute` 拒绝 `//host`、反斜杠、控制字符、超过 512 字符、非 `/` 开头；
  再用 `new URL(route, base)` 检查 `https:` 与 hostname；避免开放重定向/外部跳转。
- AI 文本不以字符串拼 HTML；`renderMarkdown` 用 `createElement` + `textContent`。
  代码片段、链接 label 走纯文本/受限 anchor；未知协议/外站链接只显示文字。
- 不读取 POS DOM；shadow DOM 只包含按钮、说明和样式；content script 在所有 tab 上默认不加载。
- 消息与 token 在 `chrome.storage.session`；local 只有非敏感偏好/站点列表。
- 捕获并隐藏底层 provider/stack；用户只看到归类后的可恢复信息。

## 6. `orithos.com.au/assistant` 品牌站入口

新增静态路由：`app/[locale]/(landing)/assistant/page.tsx` + CSS module。

### 6.1 功能

- Hero：`Ask your store. Keep your POS.` + 左文右图（真实侧边栏设计概念图）。
- 表单：输入 store 地址 → 服务端 `resolveAssistantStore` 校验 → `redirect` 到
  `https://<store>.orithos.com.au/assistant`。这是服务端 307，不是客户端任意跳转。
- 解释 3 步流程、4 个能力点、Chrome pilot 下载/安装步骤、4 条 FAQ。
- 下载链接：`/downloads/orithos-assistant-extension-0.5.2.zip`（同时有 `.sha256`）。
- 顶部/底部复用现有 landing 的 Header/Footer；`proxy.ts` 把 `/assistant` 加入
  `publicPages`；`sitemap.ts` 加入该路径。
- canonical/OG 用 `createPageMetadata`；locale 只有 `en`，所以无需翻译表。

### 6.2 URL 安全

`resolveAssistantStore` 与扩展的 `store.js` 同逻辑：

- 只接受 `[a-z0-9-]` label（1–63，不以 `-` 开头/结尾）；
- 拒绝 `app`、`www`、`api`、`admin` 等保留字；
- 输入可以是 `skr` / `skr.orithos.com.au` / `https://skr.orithos.com.au/assistant`；
- 重定向目标只由校验后的 slug + 固定 `orithos.com.au` 构造，避免 open redirect；
- 错误在表单内 `role=alert` 显示，并保留用户输入。

### 6.3 诚实文案

FAQ 明确：

- 不迁移 POS 也能用，但需要 Orithos 账号与 assistant 访问权限；
- 扩展不会改 POS，也不会读取页面内容；
- 数据接入取决于支持的连接器，不是“任意 POS 一键接入”。

## 7. 关键失败模式与处理

| 场景 | 处理 |
| --- | --- |
| 门店地址空/保留字/非法 | 登录页字段级错误，不发请求；`app` 等不会外发 |
| 用户名/密码错误 | 只有 `form-error`，焦点回密码框并 select；不显示 token/堆栈 |
| 登录 502/网络断开 | 登录自动重试一次（800ms）；仍失败显示可读文案 |
| AI 网络/502 | 自动重试一次（1.2s）；仍失败显示错误气泡 + `Try again` |
| access token 过期 | 先 refresh 再重放一次；refresh 失败回到登录页并提示 |
| AI 关闭（50301） | 明确说明“AI 未为该门店启用”，不伪装为网络问题 |
| 用户停止/超时 | `AbortController` 中断，消息可重试；120s 硬超时 |
| Chrome 拒绝站点权限 | 列表不变、无按钮、toast 解释 |
| 已授权站点被收回 | `permissions.onRemoved` 触发同步，清列表、注销脚本 |
| 页面刷新/关闭 | 持久动态 content script 按 origin 自动重注入；关闭面板聊天仍在 session |
| 侧边栏被调窄到 320px | 320×720 暗色实测无横向溢出；聊天空态可纵向滚动 |
| AI 输出 HTML/坏链接 | Markdown 只做 DOM 文本节点；链接限制在 Orithos host；表/卡片不信任字段类型 |
| 导航意图“Opened…” | 改文案 + 真实 CTA；不假装执行 |

## 8. 验证记录

> 本节保留的是 **0.2.0 阶段**的历史证据，数字与链接以当时为准；当前版本的测试数、
> 打包产物与版本说明见 [README](../README.md) 的 Develop and test / Version。

详细证据见：
`../deliverables/2026-12-26-legacy-pos-assistant-extension/evidence/e2e-evidence.json`、
`REPORT.md`、`e2e-run.log`。

- **单元测试**：`npm test` → 38/38 通过（store 规范化、权限、登录/刷新/提问/重试/超时/
  abort、Markdown 安全、store action allowlist、readiness 映射、handoff session、响应裁剪、i18n parity 等）。
- **静态检查**：`npm run check` → 通过（12 个 JS，manifest 最小权限、CSP、可选 POS host、
  无 eval/无关绝对 URL）。
- **真实 Chromium E2E**（159.0.8154.6，unpacked extension，420×900）：
  54 项断言通过；2 个真实 AI 问题（库存补货 ~0.9s，销售 ~2.1s）；0 console/page error；
  10 张截图；覆盖：新用户 onboarding 入口与 state、老用户登录、真实问答、数据表、allowlist
  CTA 打开规范门店页、Return to POS、复制、settings、语言切换、320px 暗色、POS 可选按钮
  启用/刷新/点击/移除/权限清单/脚本注册/注销、退出清理。
- **补充 E2E**：readiness（mock 连接器 API 的 no_source → partial → ready，starter prompt
  随能力变化）与 handoff（真实 orithos.com.au origin 的 external message → 存 session → chat，
  重复 nonce 被拒）。品牌 onboarding API 契约脚本验证 AI-only payload、服务端 token 交接、
  浏览器注册不返回 token、保留字拒绝。
- **E2E 的授权边界**：仅测试构建在临时目录为 `http://127.0.0.1/*` 预授权；
  发布 manifest 的所有 POS host 仍是 optional（`npm run check` 验证）。
- **打包**：`dist/orithos-assistant-extension-0.2.0.zip`（19 files，63,030 bytes），
  SHA-256 `777a55d81a0240e529129a3da440f4cba6781e41ccdbc93dc25e07d4f7b2b693`。
- **Brand 页**：`tsc --noEmit --incremental false` 通过；`next build --webpack` 通过（route
  `ƒ /[locale]/assistant` 存在）；`next start` + 本地视觉 QA 通过（200、307、alert、图片/下载、
  移动端无溢出、0 console error）。**线上已部署并验收**：品牌站最终 commit `07e13de`
  （Dokploy Done，Webpack + 4096 MB Node heap）；`/assistant`、`/assistant/start` 与 0.2.0
  下载均 200。真实注册已走通 onboarding → `/connections`，详见 `REPORT.md` §4/§5。

> 测试中 06 的 POS 画面是本地 fixture（现在 header 已改为中性的 Retail POS），不是真实
> 商户数据。真实账号的 E2E 截图只在本地 evidence，不进入公开品牌站点；品牌站用
> `preview-panel-home-420.png` 的 demo-safe 版本（`Hello, Sam.` / `DEMO`）。

## 9. 发布与上线路径

### 9.1 本版 pilot（unpacked + 品牌站下载）

1. Brand 页面、图片、zip 一起发布到 `orithos.com.au/assistant`。
2. 用 `npm run package` 生成 zip，并复制到 brand `public/downloads/`。
3. 给 3–5 个 AI-only 门店老板/店长试点。首轮观察：
   - 登录成功率和登录失败原因（不记密码）；
   - 问答成功率、无答案/权限错误比例；
   - 是否点 CTA、是否开启 POS 按钮、是否移除权限；
   - 320px 窄屏和暗色是否可用。

### 9.2 Chrome Web Store（后续）

- 准备 privacy policy URL（`orithos.com.au/privacy` 或本仓库 `PRIVACY.md` 的公开版本）；
- listing 解释 `tabs`、`scripting`、`clipboardWrite`、optional host 权限的用途；
- 上传 zip（或打包 `.crx` 前的 source zip），填 data-use 表单：
  - Authentication information: 用于登录同门店 Orithos，不用于广告/画像；
  - Personal communications: 用户问题；
  - Website content: **不收集**（v0.1.0 不读页面）；
- 不要求 `<all_urls>` 安装时权限；用 optional permission 的 UX 已经支持。
- 商店发布前需要真实 Chrome UI 的权限气泡验收（本机自动化只覆盖预授权测试构建）。

### 9.3 版本升级

- `manifest.version` 与 package version 同步；zip 名带版本；
- 每次升级保留 `chrome.storage.session` key 兼容，新增 i18n key 做 parity 测试；
- 后端 assistant 契约变更先跑 `tests/api.test.mjs` 与真实 E2E。

## 10. 已知限制与下一步

### 10.1 必须让销售/客服说清楚的限制

- **不是数据连接器**：只对已有 Orithos 账号/已连接数据的门店有意义；没有连接的旧 POS
  不会自动长出数据。
- **不读当前 POS 屏幕**：所以用户若问“这个页面上的数字为什么这样”，AI 只能基于 Orithos
  已同步数据回答，不能直接分析 POS 当前可见页面。
- **没有真正的流式**：复杂问题等待期间只显示进度文案，不逐字输出。
- **Suggestion CTA 依赖 `ui.route` 白名单**：未返回 route 的卡片不会自动导航。

### 10.2 下一版优先级

1. **Chrome Web Store**：先跑真实权限气泡 + 真实 POS 站点人工验收，再上传。
2. **“只读当前屏幕”opt-in 模式**：只在用户点“分享屏幕文本”时抓取**当前页可见文本的
   脱敏摘要**，截图预览确认后才发送；默认关闭。必须单独评估 PII、prompt injection、合同
   风险，不能偷偷变成默认行为。
3. **流式 / 取消/重试体验**：接 backend 的 SSE 或 chunk 协议（需要后端协作）。
4. **多门店切换**：当前一个 session 只绑定一个 store；可支持 keyring 保存多个授权（仍
   只限 chrome.storage.session）。
5. **AI-only 连接器覆盖**：把“可用数据层”做成 onboarding 状态：已连接/缺哪些数据/
   哪些问题可以答，而不是让用户猜。
6. **数据脱敏与审计看板**：仅聚合事件（不含问题原文/顾客数据），并遵循现有 AI 指标口径。

## 11. 复现与文件索引

| 事项 | 命令/文件 |
| --- | --- |
| 单元测试 | `npm test`（当前版本 79 tests；0.2.0 时为 38） |
| E2E（真实 AI + 本地 POS fixture） | `npm run test:e2e` |
| 发布前静态检查 | `npm run check` |
| 打包 | `npm run package` → `dist/orithos-assistant-extension-0.5.2.zip` |
| 证据/截图 | `../deliverables/2026-12-26-legacy-pos-assistant-extension/evidence/` |
| 品牌页（worktree） | `../orithos-brand/.worktrees/assistant-start-ux-20261227/src/app/[locale]/(landing)/assistant/` |
| 品牌页预览图 | `../orithos-brand/.worktrees/assistant-start-ux-20261227/public/images/orithos-assistant/preview.png` |
| 下载 zip | `../orithos-brand/.worktrees/assistant-start-ux-20261227/public/downloads/` |
