# Chrome Web Store — Store listing填写单（Orithos Assistant for POS）

对照对象：`extension/manifest.json` v0.5.11（扩展 ID `injgkkghdcgkooopnlmohdgabneccmkg`，状态 Draft；商店文案字段沿用 v0.5.5 核对稿，上传前按当前 manifest 复核）。
核对时间：2026-12-29（本次更新上架截图与 Description；权限、隐私答案沿用原核对稿）。
Chrome Web Store 后台字段以官方文档
<https://developer.chrome.com/docs/webstore/cws-dashboard-listing> 为准。

## 1. 逐字段怎么填

| 后台字段 | 填什么 | 说明 |
| --- | --- | --- |
| Title from package | `Orithos Assistant for POS` | 自动取自 manifest，25 字符，不用改。要改标题须改 manifest 并重新上传 zip。 |
| Summary from package | `Ask Orithos AI beside the POS you already use. Sales, stock and reorder answers — no migration required.` | 自动取自 manifest，104 字符，不用改。 |
| Description | 粘贴下面第 2 节的英文全文，或复制 `docs/CHROME_WEB_STORE_DESCRIPTION_EN.txt` | 4,383 字符（含换行），远低于 16,000 上限。沿用 Sider 的 🏆 / ✅ / 编号小节层次，不添加未经证实的用户数、评分或奖项。 |
| Category | **Workflow & Planning** | 当前 CWS 分类（2023 年中改版后）没有 Productivity / Business Tools。次选 `Tools`。不要选 `Shopping`（那是网购比价/优惠券方向）。 |
| Language | **English** | 商店页文字是英文。扩展 UI 内置 English + 简体中文，在描述里说明即可，不代表要在这里选中文。 |
| Store icon | 上传 `extension/icons/icon128.png` | 128×128，橙色圆环，和工具栏图标一致。 |
| Screenshots | 按顺序上传 `docs/media/chrome-web-store/screenshot-01-ask-1280x800.png` 至 `screenshot-04-keep-pos-1280x800.png` 共 4 张 | 每张 1280×800、8-bit RGB、无 alpha；分别展示销售快照、补货建议、畅销排行和“保留原 POS”的侧栏入口。界面为带 DEMO 标识的示意重绘，见第 3 节。 |
| Global promo video | 留空 | 可选。没有真正录好的 YouTube 视频就不要填。 |
| Small promo tile | 上传 `docs/media/chrome-web-store/small-promo-tile-440x280.png` | 440×280、8-bit RGB、无 alpha。官方文档列为可选；已按规格做好，见第 3 节。 |
| Marquee promo tile | 上传 `docs/media/chrome-web-store/marquee-promo-tile-1400x560.png`（可选） | 1400×560、8-bit RGB、无 alpha。只在首页轮播位展示，不传也不影响提交。 |
| Official URL | 只在下拉里已有 `orithos.com.au` 时选它；否则留空 | 下拉只列出同一 Google 账号在 Search Console 验证过所有权的站点。不要手填。 |
| Homepage URL | `https://orithos.com.au/assistant` | 2026-12-27 实测 200，是扩展专属介绍页。 |
| Support URL | `https://orithos.com.au/help` | 2026-12-27 实测 200，标题 `Help & Support \| Orithos`。`/support`、`/contact` 都是 404，不要用。 |
| Mature content | **不勾选（No）** | 这是零售经营助手，不聚焦性/暴力/粗口/烟酒药物消费推广。 |
| Item support → Visibility | 建议打开 | 这是 CWS 内置 Support hub 的开关（Account 管理页 → Item support → Visibility）；打开后用户可在商店页提 issue/feature request，在 User Support 标签里回复。可在账号通知里打开 `Item support issue received`。若无人看管就关掉，只靠 Support URL。 |
| Payments | **计划对扩展内 AI 功能收费就选 `Contains in-app purchases`**；只有确认永久免费、没有付费功能才选 `Free of charge` | Chrome Web Store 自己的支付已停用；官方 Distribution 文档明确：即使使用第三方在站外收订阅/付费功能，也要选 `Contains in-app purchases`，商店页会显示该徽章。当前 v0.5.5 在 14 天 AI 试用结束后限制 AI 且没有站内购买按钮；若之后要靠付费恢复 AI，就应按付费功能申报，并在描述/定价页告知试用与收费安排。 |
| Visibility | 正式公开上线选 **`Public`**；只给合作店/朋友看用 `Unlisted`；内部小范围测试才用 `Private` | `Unlisted` 只是不出现在商店搜索结果，拿到链接的人仍能看，且仍可能被搜索引擎收录，不是权限控制。`Private` 只对你在设置里加的 trusted testers（或你管理的 Google Group）可见。Visibility 之后可以改；等页面、素材、Privacy 全部就绪再公开。 |

## 2. Description 全文（直接复制）

以下全文共 4,382 字符（粘贴时不含文件末尾换行），远低于 16,000 上限。
同一全文也保存在 `docs/CHROME_WEB_STORE_DESCRIPTION_EN.txt`，修改时两处保持一致。

写法参考 Sider 的 emoji 层次：先说明“在原 POS 旁使用”的场景与核心价值，再用 🏆 四条收益、
编号功能段和每段 ✅ 证据点收束，最后保留 Read-only / Before you install / Getting started。
只使用当前版本已实现的能力，不写未经验证的用户数、评分或奖项，不写 “works with any POS”、
“places orders”、“real-time” 等超出 v0.5.5 的承诺。

```text
Ask Orithos AI beside the POS you already use. Sales, stock and reorder answers — no migration required.

Orithos Assistant brings your store's AI into Chrome's side panel, right beside the checkout you already work in. Ask about sales, stock and reordering in plain language, and get clear answers grounded in your own connected Orithos store data.

🏆 Built for the way you already work
✅ Keep your POS. No new checkout, no migration, no extra tab to manage.
✅ See the number first. Sales snapshots lead with the figure that matters.
✅ Know what needs attention. Turn recent sales and verifiable stock into clear reorder suggestions.
✅ Stay in control. Read-only by design, with the data source and reporting period shown in your answers.

—— WHAT YOU CAN DO WITH ORITHOS ——

1️⃣ Ask your store anything
Type a question such as "What were my total sales today?", "Which products are selling well?" or "What should I reorder?" — then read the answer beside your POS.
✅ Sales, product ranking and replenishment answers come as structured briefs, not walls of text.
✅ The key figure or first action leads, and data gaps are called out clearly.
✅ Copy an answer with one click when you need to keep a number.

2️⃣ See a clear sales snapshot
Start with the latest imported business day: takings, sales count, average sale, top sellers and stock warnings.
✅ Key figures, date range and data source at a glance.
✅ As your history finishes loading, fuller answers and your first detailed report unlock.
✅ If you ask before the history is ready, Orithos tells you honestly instead of guessing from one day.

3️⃣ Reorder with confidence
See what is out of stock or low, what needs ordering, and which products need attention.
✅ Suggested quantities use recent sales pace, a cover target and verifiable stock.
✅ Negative, missing or stale stock is excluded from suggested quantities and flagged for review.
✅ Open the full replenishment view in Orithos when you are ready.

4️⃣ Find your best sellers
Rank products by units sold and see the sales value behind them.
✅ Spot the top products for the period you ask about.
✅ See units and sales value together.
✅ See how far ahead the leader is when the data supports it.

5️⃣ Make it work beside your checkout
The panel stays beside your POS tab and never navigates it away. "Return to my POS" takes you back.
✅ Optional "Ask Orithos" button on the POS sites you choose, enabled one site at a time.
✅ Type or press the microphone to dictate a question; edit the transcript before sending.
✅ English or 简体中文. Choose concise, standard or detailed answers. Adapts to light and dark themes.

—— READ-ONLY BY DESIGN ——
The extension is a read-only view. It does not change stock, prices or sales, and it does not read or send the text, forms, screenshots, cookies or customer data of your POS page. It does not log in to or import data from your POS.

When you ask a question, the extension sends the question, your selected answer options and your Orithos session token to your own Orithos store at the *.orithos.com.au address you signed in to. Responses are used only to answer you and show your reports. There is no advertising, analytics or third-party tracking, and no remote code is loaded. Tokens and chats are kept in Chrome's session storage and are cleared on sign-out or when Chrome restarts. Voice is recorded only after you press the microphone button; the clip is sent to your store's transcription service, or handled by Chrome's speech recognition where available.

—— BEFORE YOU INSTALL ——
✅ You need an Orithos store account with access to the assistant. If you still use another POS, that normally means an AI-only Orithos workspace whose store data (products, stock, sales) is connected read-only.
✅ Supported POS connections depend on your POS. Orithos reads the data it already has from your connected store.
✅ Answers follow the permissions of the Orithos account you sign in with.
✅ Requires Chrome 116 or newer.

—— GETTING STARTED ——
1️⃣ Click the Orithos Assistant icon to open the side panel.
2️⃣ Create an AI workspace, or sign in with your existing Orithos store.
3️⃣ Keep your POS open and start asking. Add the "Ask Orithos" button to a POS site only if you want it.

Orithos Assistant is built for retail owners and their teams. It complements the Orithos web app — it is the same assistant, in Chrome's side panel.
```

## 3. Graphic assets 已生成，待上传

官方规格（Chrome 文档：<https://developer.chrome.com/docs/webstore/best-listing>）：

- Store icon：128×128。当前 `extension/icons/icon128.png` 合格（128×128，32bpp，可直接上传）。
- Screenshots：1280×800 或 640×400；JPEG 或 24-bit PNG、**无 alpha**；至少 1 张，最多 5 张。
- Small promo tile：440×280；JPEG 或 24-bit PNG、**无 alpha**（官方列为可选）。
- Marquee promo tile：1400×560；JPEG 或 24-bit PNG、**无 alpha**（可选，只在首页轮播位展示）。

### 3.1 可上传成品（位于 `docs/media/chrome-web-store/`）

| 上传顺序 | 文件 | 规格 | 画面、功能与价值 |
| --- | --- | --- | --- |
| Screenshot 1 | `screenshot-01-ask-1280x800.png` | 1280×800，24-bit RGB，无 alpha | `01 / 04`，**Ask your store, anything.** 右侧放大展示 Sales snapshot：A$31,579.35、751 笔交易、A$42.05 平均客单、A$6,535.63 毛利，以及 **Orithos POS report / 21–27 Dec 2026 / Data as of** 的来源和时点。三条左侧卖点对应结构化回答、可核对的数据口径、可直接提问或语音输入。 |
| Screenshot 2 | `screenshot-02-reorder-1280x800.png` | 1280×800，24-bit RGB，无 alpha | `02 / 04`，**Know what to reorder.** 右侧展示 Replenishment suggestions：199 items need order、21-day cover、三项 Out of stock 及建议订购量 77 / 67 / 59、Partial data 标记、Open replenishment 入口，以及负库存/陈旧库存不参与建议量的说明。 |
| Screenshot 3 | `screenshot-03-top-sellers-1280x800.png` | 1280×800，24-bit RGB，无 alpha | `03 / 04`，**See what's selling.** 右侧展示 Top products by units sold：前五名单、销量与销售额、30 units ahead of #2 的领先幅度，以及统计区间和数据来源。 |
| Screenshot 4 | `screenshot-04-keep-pos-1280x800.png` | 1280×800，24-bit RGB，无 alpha | `04 / 04`，**Keep your POS. Add the answers.** 左侧为示意 Retail POS 结账界面，右侧为 Ask Orithos AI 侧栏及四类入口（Restock priorities / Analyse sales / Review purchase needs / See top sellers）；同时展示可选 Ask Orithos 按钮、只读提示和 English / 简体中文。 |
| Small promo tile（可选） | `small-promo-tile-440x280.png` | 440×280，24-bit RGB，无 alpha | 深蓝底、橙色圆环标、`Orithos` / `ASSISTANT FOR POS` / `Your store, answered.` / `Sales · Stock · Reorder`。 |
| Marquee promo tile（可选） | `marquee-promo-tile-1400x560.png` | 1400×560，24-bit RGB，无 alpha | 同系列品牌深色横幅：`#151C28 → #1C2738` 外层底色、官方 `#F05A17` 橙色圆环、`#FB923C` 标题强调；三个标签为 `Read-only by design` / `Works in Chrome's side panel` / `Grounded in your store data`，右侧为标注 DEMO 的暖白示意侧栏。 |

这六张成品都由 `source/export-assets.py` 实际导出并校验：尺寸准确、8-bit RGB truecolor
（PNG color type 2）、不含 alpha。Screenshots 上传前四行，顺序即 01 → 04（02 重排、03 排行、
04 保留原 POS，构成“看数据 → 做补货 → 找畅销 → 融入现有流程”的叙事）。上传时请选
`chrome-web-store/` 下的成品，不要选 `source/_raw-*`、旧版 `legacy/` 或 `previews/`（仅作预览）。

### 3.2 设计取舍、可读性与 DEMO 标识

- **先大字，再展示功能。** 左栏是主视觉：标题 64px（主系列；第 4 张双行标题 54px），
  说明 21.5px，三条 ✅ 卖点。右栏是放大的产品界面：关键金额/数量 36–38px，侧栏标题 22px，
  正文与商品名 17–19px；相较原来整窗 1280 宽的单一截图，主要信息不再挤在微小界面缩略图里。
- **四个主题，四种价值。** 01 快速读懂本周销售；02 从“缺什么”走到“订多少”；03 看清畅销与
  领先幅度；04 回答“要不要换系统”——不换 POS，只把助手贴到侧栏。不是同一界面的四色变体。
- **品牌色对齐品牌站深色主题。** 外层品牌框改用 Orithos 官方 dark tokens：底色
  `#151C28 → #1C2738`（面板 `#202A38`）、标志圆环 `#F05A17`、大标题强调 `#FB923C`、
  弱橙文字 `#FDBA8C`、正文 `#EDF2F8` / `#F8FAFC`。主要实心操作（付款、Ask Orithos、
  Open replenishment）使用 `#BD4C20` 配白字，对比度 4.98:1；02 的底色不再带青绿偏移。
  内侧浅色产品界面仍保留实际扩展的暖白表面与墨色文字，不整体改成品牌站的冷白浅色，
  也不改字体、版式或内容。Marquee 横幅使用同一套外层品牌色与官方圆环，面板内仍是暖白示意界面。
- **为 640px 展示宽度预检。** 已在 2×2 拼图里把四张缩到 640×400 查看：标题、三条价值点和
  手机小窗里最需要第一时间读到的主金额（A$31,579.35 / 199 / 108 units）仍能读到；具体表格行在商店
  大图或放大后阅读。未通过堆叠微小文字或缩小界面来塞更多功能。
- **为什么不直接 AI 生成界面图。** 生成式图片容易把商品名、金额、按钮和产品结构画错，
  与真实扩展能力不一致，也可能造成“真实商户数据”的误解。本组采用 HTML/CSS 按真实侧栏的
  信息结构、字段和已实现功能重绘，再用本机 Chrome 按 1280×800 精确渲染，保证像素、文字、
  品牌色一致且可复现。AI 生图没有介入正文和界面。
- **明确标注 DEMO。** 右栏始终是 `DEMO STORE`；左栏 POS 为示意结账界面（商品为演示数据）；
  页脚明确写 **DEMO STORE AND ILLUSTRATIVE POS**。商品选用了通用品类名（咖啡、燕麦奶等），
  没有使用真实商户、个人姓名、客户数据、真实竞品标识、评分、奖项或用户数。
- **文案与真实能力对齐。** 销售/排行/补货的版式、字段、字段值（如 Partial data、lead time
  not recorded、gross profit、A$ 金额与数量）与 `extension/lib/i18n.js`、`README.md` 和
  `deliverables/2026-12-27-assistant-extension-ux/evidence/` 中的真实界面证据一致。数据是为
  上架图构造的示意 Demo，不代表任何真实门店的经营数字，也不是实时数据的承诺。

### 3.3 复现与源文件

- 共享视觉样式：`source/screenshot-series.css`；四张源稿：`source/screenshot-01-ask.html`、
  `screenshot-02-reorder.html`、`screenshot-03-top-sellers.html`、`screenshot-04-keep-pos.html`。
- 渲染（在 `source/` 下执行，先安装 `playwright`，使用本机 Chrome）：

  ```powershell
  node render.mjs screenshot-01-ask.html 1280 800 _raw-screenshot-01.png
  node render.mjs screenshot-02-reorder.html 1280 800 _raw-screenshot-02.png
  node render.mjs screenshot-03-top-sellers.html 1280 800 _raw-screenshot-03.png
  node render.mjs screenshot-04-keep-pos.html 1280 800 _raw-screenshot-04.png
  python export-assets.py
  ```

- `source/render.mjs` 按精确 viewport 以 1× 截图；`source/export-assets.py` 校验并导出
  small tile、marquee 和四张 screenshots。`source/promo-small.html` 保持原样；
  `source/promo-marquee.html` 与四张截图共享同一套外层品牌色，面板内保留暖白示意界面。
- `previews/gallery-1312x832.png` 把四张成品缩到 640×400 做 2×2 拼图，只用于检查小店页
  展示尺寸下的可读性和看整体叙事，**不是上传素材**。
- 旧版单图 `screenshot-ai-today-1280x800.png` 和其 HTML 已归档到
  `docs/media/chrome-web-store/legacy/`，不再由导出脚本处理，也不应上传；旧源稿的图片路径已改到
  `../source/_retouched-source.png`。较早的 `docs/media/legacy-pos-with-orithos-assistant.png`
  （1440×900）、`sales-answer-en.png`（420×900）、`home-zh-dark-320.png`（320×720）仍是旧
  概念/竖图/文章插图，不符合商店尺寸，不要上传。

## 4. Homepage 与隐私政策 URL（本次已改）

1. **Homepage URL**：`https://orithos.com.au/assistant`（保持不变，是扩展专属页）。
   原页面写着 "Pilot builds are installed unpacked in developer mode; a Chrome Web Store
   listing is planned."，主 CTA 还是下载 zip，和 Draft 商店页互相矛盾。本次在品牌站分支
   `codex/cws-listing-20261227` 改了：
   - 移除 pilot/unpacked/developer mode/planned 文案和 zip 下载 CTA；
   - 主 CTA 改为 "View on Chrome Web Store"，直链
     <https://chromewebstore.google.com/detail/injgkkghdcgkooopnlmohdgabneccmkg>；
   - 安装三步骤改成 Chrome Web Store 安装 → Orithos 登录/创建工作区 → 从 POS 标签打开侧栏；
   - 增加独立隐私通知链接和 "How is my data handled?" FAQ；
   - `src/proxy.ts` 把 `/assistant/privacy` 加入 `publicPages`，`src/app/sitemap.ts` 加该路由。
   代码构建通过后需合入 `main` 并由 Dokploy 部署，**部署后要实测线上页面已无旧文案、
   商店按钮有效、隐私页返回 200**，才能把此条视为完成。
2. **Privacy 标签页的 Privacy policy URL**：填 **`https://orithos.com.au/assistant/privacy`**。
   不要填旧的 `https://orithos.com.au/privacy`：那是 "Website Privacy Notice"，主要讲 pilot
   application form，没有扩展到 Chrome 扩展。
   新页面 `src/app/[locale]/(landing)/assistant/privacy/page.tsx` 是按
   `orithos-assistant-extension/PRIVACY.md`（v0.5.4）发布的专用通知，包含：单一用途、
   收集/发送什么、问题幂等标识与请求诊断头、store readiness、语音（云端转写与 Chrome
   Web Speech 回退）、Chrome session/local 存储分别存什么及何时清除、逐项权限、保留期限、
   不卖数据/不投放广告/不做画像、Chrome Web Store Limited Use 声明、删除/退出/联系
   `info@orithos.com.au`。旧 `/privacy` 不改、继续作为网站通知。
3. **Official URL**：只有 Search Console 已验证 `orithos.com.au`、下拉里可选时才选；
   否则留空，不要直接手填或把 Homepage URL 当成已验证所有权。
4. **Support URL**：保留 `https://orithos.com.au/help`（实测 200）。`/support`、`/contact`
   是 404，不要填。

## 5. Privacy 标签页逐项答案（英文可直接粘贴）

以下对应 CWS 后台 **Privacy practices** 页。具体控件名称以页面为准；提交前由账户持有人确认
内容与实际代码/商务安排一致，再点 Save。

### 5.1 Single purpose description

```text
Orithos Assistant for POS provides a Chrome side panel for signed-in Orithos users to ask questions about their own store's sales, stock and reordering, and to read the answers. It supports sign-in, store readiness checks, optional user-initiated voice input, copy and report notifications. An optional Ask Orithos button can be shown on POS sites the user explicitly selects. All other permissions only support this single purpose.
```

### 5.2 Permission justifications

| 后台的权限项 | 直接粘贴的 justification |
| --- | --- |
| activeTab | `Used only when the user invokes the extension on the active tab, so it can act on the tab the user chose. It is not used to read page content.` |
| alarms | `Runs a once-per-minute readiness check only for a signed-in AI-only workspace so the user can be notified when their first snapshot or 30-day report is ready. Checks stop when ready, expired or signed out.` |
| clipboardWrite | `Writes an assistant answer to the clipboard only when the user presses "Copy answer". The extension never reads the clipboard.` |
| notifications | `Shows up to two local Chrome notifications per store when the first snapshot and then the full 30-day report are ready. Clicking opens the user's own signed-in report; no notification content is sent to Orithos for this feature.` |
| scripting | `Registers or injects the optional "Ask Orithos" launcher only on a POS origin the user explicitly enables in the side panel. The script only renders a button that opens the side panel. It contains no credentials or chat data and does not read page content.` |
| sidePanel | `Displays the Orithos store assistant in Chrome's side panel beside the page the user is already using.` |
| storage | `Keeps sign-in tokens, store identity and the current chat in chrome.storage.session (cleared on sign-out or Chrome restart). Keeps small preferences, explicitly enabled POS origins and readiness notices already shown in chrome.storage.local.` |
| tabs | `Reads the active tab's URL to show which site the user is on and whether an optional POS button is available; messages the user's POS tab to add or remove that button; opens the user's signed-in report when they click a notification. Tab URLs are not logged, sent to Orithos or sold as browsing history.` |
| Host permission justification（**一个输入框，合并填写下面整段**） | `Required host access (https://*.orithos.com.au/*): Connects only to the user-selected Orithos store: sign-in and token refresh, AI capability checks, store readiness, asking the assistant, and user-initiated voice transcription. Required to authenticate and deliver the assistant's answers from the user's own store.`<br><br>`Optional host access (https://*/* and http://*/*): Requested one origin at a time, only after the user explicitly chooses "Add button to this site". Used solely to register or remove the optional Ask Orithos launcher on that chosen POS origin. No site access is requested at install; the user can remove a site or revoke access at any time.` |

**注意：2026-12-27 实际后台里没有单独的 `Optional host permissions` 输入框**，只有上面的
`Host permission justification*`。该框对主机访问统一说明；把 `host_permissions` 与
`optional_host_permissions` 两段合在一起粘入这一个框（整段约 700 字符，低于 1,000 上限），
不要再找第二个框。`optional_host_permissions` 仍要保留在 `manifest.json` 中。

如果后台另问 **Remote code**：选 **No**（未使用远程代码；JS/CSS 都打包在扩展内）。
如果只接受较短字段，先保留每项第一句，不要用 "used for functionality" 这种空话。

### 5.3 Data usage：勾哪些

按扩展 0.5.4 的实际数据流，建议勾选：

| 数据类别 | 是否勾 | 对应事实 |
| --- | --- | --- |
| Personally identifiable information | 勾 | 登录后获得并在侧栏显示的 name、username、user ID；状态里保存用户主动提交的店名等。 |
| Financial and payment information | 勾（保守如实） | 用户询问的销售、营业额、成本、利润、库存金额等会出现在回答和报告中；扩展不处理银行卡号、不收款、不提供信贷。 |
| Authentication information | 勾 | 用户输入的 Orithos 登录密码、签发的 access/refresh token、会话。密码不写入扩展存储或日志；token 存 session storage。 |
| Personal communications | 勾 | 用户主动输入的问题、语音转写文本、AI 对话答复及当前会话线程；用户可只浏览不提问。 |
| Health information | 不勾 | 不请求也不处理健康数据。 |
| Location | 不勾 | 没有地理位置权限/功能。 |
| Web history | 不勾 | 只在本地临时读取当前标签页 URL 来识别当前站点；不记录访问历史、不向 Orithos 发送浏览历史。 |
| User activity | 不勾 | 没有分析、点击流、鼠标/滚动/键盘日志或网络监控。 |
| Website content | 不勾 | 不读取 POS 页面文本、表单、截图、Cookie 或页面资源；可选的 DOM 脚本只加一个按钮。 |

**不要勾"不收集任何数据"**。同时确认页面上的 Limited Use 三句声明均勾上（大意）：
不向第三方出售/转让用户数据（除单一用途所需）；不将数据用于无关目的；不用于判断
信用度或放贷。提交前逐句读一遍；若后台措辞与这里不一致，以实际页面为准并如实作答。

### 5.4 整套 Privacy 标签的保存顺序

1. Privacy policy URL 填 `https://orithos.com.au/assistant/privacy`。
2. 填 Single purpose，保存/自动校验通过。
3. 逐个保存 permission justifications；`host_permissions` 和 optional host permission 都要填。
4. Data usage 如实勾选上面四类，完成 Limited Use 认证；Remote code = No。
5. Save → 回到 Store listing 确认 Homepage URL → 等审核要求全部字段变绿。

## 6. 其它仍在用户手里的提交项

- Distribution：先选 Unlisted 给试点，还是 Public；可限定地区。
- Test instructions：审核员需要一个可登录的 Orithos 测试店（store 地址 + 用户名 + 密码），
  以及复现步骤：点图标 → 登录 → 提问；AI-only 店还要等导入/历史 ready。不要把真实客户账号写进去。
