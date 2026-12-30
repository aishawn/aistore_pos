# Orithos POS — UI 一致性开发规范

状态：生效（2026-12-30）

适用范围：`pos-ui` 内所有用户可见界面，包括后台管理、设置、收银/销售、总览、报表、AI 助理与 AI 面板、平台管理、弹窗、抽屉、空状态、错误状态和移动端。

本文件是 UI 开发与评审的**主约束**。新增界面和实质性修改的界面默认按本规范执行；不要因为某个旧页面是另一种写法就复制旧写法。历史文档（例如 `docs/UI_UX_HANDOFF_2026-10-14.md`、`docs/COLOR_CONSISTENCY_2026-10-24.md` 及其 UAT 文件）只作为当时状况的证据，不再作为新开发规则。

这是一份**目标和约定**，不代表当前所有页面已经全部合规。现存遗留实现按第 12 节处理，不能反过来成为新代码的先例。

---

## 1. 基本原则

1. **一致性优先于局部美感**。同一类任务使用同一套页面骨架、组件、间距、颜色语义和状态反馈。不要为单个页面引入新的按钮、卡片、表格或弹窗风格。
2. **清晰和可操作优先于装饰**。每个页面先回答：我在哪里、数据是否可信、现在能做什么。减少无意义标题、重复说明、装饰性紫色渐变和过多图标。
3. **必须覆盖完整状态**：加载、首次空、筛选无结果、失败、重试中、后台刷新、无权限/依赖不可用、提交中、提交失败、成功。不能把失败或加载中显示成“0 条数据”。
4. **金额、库存、AI 结论必须诚实展示**：不把估算值写成确定值，不把旧数据说成实时数据，不把 AI 回答伪装成实测数据。具体业务口径以 `AGENTS.md`、当前交接和对应功能文档为准。
5. **不以重构为借口扩大改动**：修一个功能时，不顺手重做整个模块。仅迁移当前改动涉及的界面；整文件迁移另行成任务。
6. **相同信息只有一种主要表达**。同一页面不要同时出现两个标题栏、两个主按钮、重复的总价/状态/空提示或重复的错误反馈。

---

## 2. 实现位置与共享组件优先级

- 页面路由放在 [`pos-ui/app`](../pos-ui/app)，共享 UI/API 代码放在 [`pos-ui/src`](../pos-ui/src)。不要为单个页面复制共享组件。
- 共享 token 和全局样式以 [`pos-ui/app/brand-tokens.css`](../pos-ui/app/brand-tokens.css) 与 [`pos-ui/app/globals.css`](../pos-ui/app/globals.css) 为准，不要在页面或局部样式中另建一份 token 表。
- 标准管理页优先使用 [`AdminPageLayout`](../pos-ui/src/components/admin/AdminPageLayout.tsx) 及其导出的按钮、搜索、空状态和底部操作栏。**不要用 `PageScaffold` 新建页面**；它只是尚未完成页面的临时占位。
- 数据状态统一使用 [`AsyncState`](../pos-ui/src/components/admin/AsyncState.tsx) 或同页既有的标准化封装。列表空状态可用 `AdminEmptyHero`（有行动入口）或 `AsyncState`（纯数据状态）；不要再引入新的“灰色大号 EmptyState”视觉。
- 密集管理表格有两种当前模式：需要统一网格/排序行为时用 [`ListTable`](../pos-ui/src/components/admin/ListTable.tsx)；需要业务自定义列或固有表头时，用带 `aria-label`、`th scope="col"`、包在 `overflow-x-auto` 中的语义化 `<table>`（`OrithosPurchaseOrdersPage`、`NativeCustomerDirectoryPage` 的方式）。两种模式都是现行实现，同一页面选用一种。[`DataTable`](../pos-ui/src/components/admin/DataTable.tsx) 的蓝底大写表头是旧的 Odoo 风格，不再用于新页面。
- 服务端分页列表统一使用 [`ListPagination`](../pos-ui/src/components/admin/Pagination.tsx)：左侧数量摘要，右侧 Previous/Next，服务端分页和页面越界修正由它负责。不要自写一套“每页 10 条”的分页条。`StockListPage` 的无限滚动是已有的专门例外，必须保留 `Load more` 按钮和加载数量 `aria-live`；不要为普通列表新造无限滚动。
- 弹窗优先使用 [`Modal`](../pos-ui/src/components/admin/Modal.tsx)、[`ConfirmDialog`](../pos-ui/src/components/admin/ConfirmDialog.tsx)、[`AlertDialog`](../pos-ui/src/components/admin/AlertDialog.tsx)。所有 dialog 必须通过共享的 `useDialogFocus` 获得焦点圈定、Escape 和焦点归还。
- 筛选和日期控件优先复用 [`FilterSelect`](../pos-ui/src/components/admin/FilterSelect.tsx)、`FilterMultiSelect`、`FormDatePicker`、`FormDateRangePicker`、`FilterDateRangePicker`。不要再手写原生 `<select>` 的视觉样式。报表周期等分段选择使用带 `aria-pressed` 的真实 `<button>`（参考 `ReportPeriodToolbar`），不要使用仅显示几个静态 `<span>` 的旧 `Segmented`。
- 设置页面顶层使用 [`SettingsPage`](../pos-ui/src/components/admin/SettingsPage.tsx)（公司、门店、用户、税务等对应页面复用该顶栏/标签/宽度），内容区可再用 `SettingsScaffold` 组织区块；不要套 `AdminPageLayout`。但 `SettingsScaffold` 内的静态 `ToggleSwitch` 只是旧展示件，不是可交互开关，不能拿来实现新设置项；新增可编辑控件必须是真实可键盘操作的控件，见第 12 节。
- [`ui/button.tsx`](../pos-ui/src/components/ui/button.tsx) 是通用的 Base UI/CVA 基础组件，不是当前后台页面的默认按钮体系。当前后台以 `AdminPrimaryButton`、`AdminSecondaryButton`、`AdminOutlineButton`、`AdminPillButton` 和 `AdminActionFooter` 为主。**同一工具栏、表单或弹窗内不要混用两套按钮视觉。**
- 局部 CSS 只给已有明确边界的区域使用（如 `assistant-workspace.css`、`platform.css`、`overview.css`、预测明细 CSS）。新增样式优先 Tailwind + 语义 token；不要用全局 `div`/`button` 选择器覆盖其他页面。

---

## 3. 颜色与主题

### 3.1 必须使用的语义层

组件中优先使用 `--oh-*` 语义变量（或 Tailwind 中映射到它们的语义类）；底层品牌值在 `brand-tokens.css` 一处维护。**禁止在新代码中写死十六进制、rgb、Tailwind 调色板名（`rose-*`、`red-*`、`blue-*` 等）来表达品牌或状态颜色。** 例外只能是指定的 token 文件、打印/小票样式，或无样式的第三方嵌入，并且要加注释说明原因。

| 用途 | 首选 token/表达 |
|---|---|
| 工作区背景/页面画布 | `--oh-surface`；管理页由 AppShell 的 `.oh-workspace-main` 提供背景，页面根节点不要重复铺色或覆盖 wash |
| 卡片、弹层、输入底色 | `--oh-surface-elevated`（与页面画布区分）；嵌套层用 `--oh-surface` 或 `--oh-surface-muted` |
| 正文 / 次要文字 / 元信息 | `--oh-text` / `--oh-text-secondary`（或 `--oh-muted`） |
| 占位符、禁用文字 | `--oh-placeholder`；不能用它替代正文或标签 |
| 分割线、边框 | `--oh-border`；强调边框/控件悬停用 `--oh-border-strong` |
| 主操作、选中导航、焦点强调 | `--oh-primary`；悬停 `--oh-primary-hover`；浅底 `--oh-orange-light` |
| 链接、文字型品牌操作 | `--oh-orange` / `--oh-orange-dark`（即 `--brand-link` 语义），不要用亮橙 `--brand-orange` 写小字号正文 |
| 主按钮上的文字 | `--oh-on-inverse` 或 `--brand-on-control`；深色主题下由 token 决定，不能写死白色/黑色 |
| 成功、完成、已付款 | `--oh-success` / `--oh-tile-green-*` |
| 需要注意、待处理、临期 | `--oh-warning` / `--oh-tile-orange-*` |
| 错误、失败、删除/危险操作 | `--oh-danger` / `--oh-tile-red-*` |
| 中性信息、帮助、普通提示 | `--oh-info` / `--oh-tile-blue-*`；品牌蓝不是主操作色 |

规则：

- 亮橙 `--brand-orange` 只作品牌识别或大图形，不用于小字号文字，也不作为大面积背景压住正文。
- **主操作永远是橙系主色**。不要用绿色、蓝色或紫色的模块色替代“保存/创建/提交/确认”。
- 模块色（蓝、绿、紫、青、灰、粉等）只用于模块标识、图表系列、带图标的状态/统计块；不能单独承载“成功/失败”含义，也不能拿来抢主按钮。
- 每种状态同时给出文字（必要时加图标/形状），不能只靠红绿颜色区分。状态词在同一业务中保持一致，例如失败不要一处写 “Failed”、另一处写 “Error” 表达同一含义。
- 危险操作的确认按钮必须是危险语义色；普通取消/关闭按钮用中性样式。不要把删除做成和保存一样的橙色主按钮。
- 现有 `ConfirmDialog`、部分采购/错误横幅中的 `#e2231a`、`rose-*`、`#00a3ee` 等属于遗留内联样式。可以继续调用组件，但**不要复制这些颜色类**；修改该组件时再统一迁到语义 token。
- 只使用 token 文件中已定义并实际生效的变量。现有少数位置引用了未定义的 `--oh-primary-soft`、`--oh-surface-subtle`、`--oh-text-muted`，不要复制或继续扩展这类“看起来像 token、实际无值”的写法。不要新增 `--sf-*` 兼容别名；它只用于旧代码迁移。
- AI 工作区是视觉上的有意独立区域：其局部样式使用 `app/assistant-workspace.css` 自己的 `--ai-*` 语义层（并定义 `.dark` 覆盖），不要在 AI scoped CSS 里混用 `--oh-*`，也不要把它的玻璃拟态/大圆角复制到后台页面。AI 工作区仍遵守状态反馈、可访问性、文案和数据诚实规则。

### 3.2 深色主题

应用通过 `.dark` 覆盖同一组品牌/语义变量。新公共组件不得假设页面永远是白底：不要写死 `bg-white`、`text-black`、`bg-slate-950` 或 `border-neutral-200`（除非第三方/打印固定版面）。改动共享组件、导航、弹窗、表格或全局 canvas 时，要确认浅色和深色两套 token 都不会失去对比度。注意当前深色模式包含一层为旧硬编码类准备的兼容覆盖，且部分旧状态边框 token（如 `--oh-tile-*-border`）没有完整深色覆盖——不要依赖这层兼容补丁作为新代码的配色方案；新增/改动的状态块必须实际检查深色效果。不能验证的主题范围要在交付说明里如实写出。

---

## 4. 排版、间距、圆角与层次

### 4.1 字体与字号

使用全局字体栈（Source Sans 3 → Segoe UI → Avenir → 系统无衬线字体），不要在页面里写内联 `font-family` 或引用新的 Web 字体。

| 角色 | 规格 | 用法 |
|---|---|---|
| Display | 28px / 700 / 1.15 | 总览问候语、单个大数字等英雄区；一个页面最多一个主要 display |
| KPI | 24px / 700 / 1.2 | 指标卡数字、计数块；用 `tabular-nums` |
| Title | 18px / 650 / 1.25 | 页面/区块标题；`AdminPageLayout` 自己生成 `h1` |
| Body | 16px / 500 / 1.45 | 正文、POS 商品/订单信息、主要说明 |
| Label | 14px / 500 / 1.4 | 次级标签、导航、按钮（管理页紧凑工具条可用 13px） |
| Meta | 13px / 500 / 1.4 | 真正的时间、来源、辅助说明；不要把所有正文都缩成 13px |

- 优先使用 `.oh-type-display`、`.oh-type-kpi`、`.oh-type-title`、`.oh-type-body`、`.oh-type-label`、`.oh-type-meta`，不要为每个页面重新定义一套字号。
- 图标和次要文字使用 `aria-hidden` 当它们只是装饰；可交互的纯图标按钮必须有 `aria-label` 或可见文字。
- 金额、数量、百分比、日期/时间使用等宽数字（`tabular-nums`），金额和数量在表格中右对齐，单位/币种清晰可见。格式遵循领域 helper：报表使用 `src/components/reports/report-format.ts` 的 `reportMoney`/`reportNumber`/`reportPercent`；AU 账本日期使用 `src/lib/au.ts` 的 `formatAuDate`/`formatAuDateTime`；门店时间展示使用 `src/lib/retail-date.ts` 的 `formatStoreDateTime`/`formatStoreEpoch`（传入来源时间与门店时区）。只有需要 `StoreDateTimeSettings` 的业务表单才使用 `src/lib/store-date-time.ts` 的同名 `formatStoreDateTime`；两套签名不同，不要混用。**不要在组件里新写 `$${Number(x).toFixed(2)}`、裸 ISO 日期字符串或自行改动业务精度**；缺失值统一显示 `—`。新增领域格式先落共享 helper，再用于页面。
- 缩写、全部大写的表头只在紧凑表格中出现（`ListTable` 的表头已处理）；正文标题不要整句大写。

### 4.2 间距与页宽

- 以 4px 为基本节奏，常用间距 8/12/16/20/24。管理页使用 `AdminPageLayout` 的 `p-5 md:p-6`（紧凑模式 `p-4 md:p-5`），不要每页写 `p-3` 或 `p-8` 之类随意值。
- 管理列表和 POS 页面允许全宽；表单正文可限制阅读宽度（现有设置页为 `max-w-6xl`，表单字段常用 `max-w-md`），但不要让行内操作按钮跟着被截断。
- 区块间距 16–24px，卡片内边距 12–16px。不要叠三层卡片；优先用“页面 → 区块卡片 → 行/字段”两层。
- 头部按钮、搜索和筛选组必须允许换行（`flex-wrap` + `gap`），不能在 390px 下撑出横向页面滚动。
- 页面底部要为 AI 浮动入口和移动设备安全区留空间：管理页用 `AdminPageLayout` / `AdminActionFooter` 的内置预留，不要自己再放一个浮动按钮或把底部操作盖在 AI 按钮下。

### 4.3 圆角、边框、阴影

- 卡片、输入、按钮、弹窗使用统一直角半径 `--oh-radius`（8px）；不要在同一层级一半用 2px 一半用 16px。
- 只有筛选 chip、标签、分段选择、头像、状态圆点等使用完整胶囊/圆形；常规主按钮不要都做成胶囊。`AdminPillButton` 只用于既有筛选/快捷操作场景，不替代主按钮。
- 层级靠“背景 + 1px 边框 + 轻阴影”表达：卡片 `--oh-shadow-card`，弹窗用更明显的 overlay 阴影；输入框不加阴影；不要用彩色发光阴影。

---

## 5. 页面骨架与布局模板

### 5.1 AppShell 的职责

[`AppShell`](../pos-ui/src/components/AppShell.tsx) 统一负责侧边栏、顶栏、跳过导航链接、登录/路由守卫、AI 浮层、更新提示和全局 provider。页面**不要重复渲染**侧边栏、Header、品牌顶栏或全局通知。

- 登录、注册、密码恢复、平台管理、控制面等符合 `CHROMELESS` 的页面不套主壳。
- `/dashboard`、`/overview`、`/assistant`、`/customer-display` 使用自己的页面 chrome（不显示普通侧边栏/Header），不要在内部再嵌一次 Admin 壳。
- `/`、`/sell`、`/register` 和硬件设置在桌面默认收起侧边栏以给 POS/配置留宽度；不要改变这个壳层策略来给单个页面“省空间”。
- 页面主内容使用 `main` 语义（AppShell 已提供 `#main-content` 和 skip link）；保留 `tabIndex={-1}` 的焦点目标和 `oh-workspace-main` 的画布背景。

### 5.2 管理页面模板

标准的管理列表/CRUD 页优先从 [`AdminPageLayout`](../pos-ui/src/components/admin/AdminPageLayout.tsx) 开始：

```tsx
<AdminPageLayout
  title="Purchases"
  subtitle="..."        // 只在需要解释范围/数据口径时写
  count={total}
  actions={<><AdminSecondaryButton … /><AdminPrimaryButton … /></>}
  search={<AdminSearchInput … />}
  filters={<FilterSelect … />}
  toolbar={…}
>
  {/* 内容卡片；或 fullBleed 仅用于内容自身已经是完整表格/画布的页面 */}
</AdminPageLayout>
```

- 每个页面只能有一个主要 `h1`，由页面模板输出；业务组件内部用 `h2`/`h3` 建立层级。
- 标题用领域名词，不用营销口号；副标题只写范围、数据来源、时区或下一步，不写重复解释。计数只在“当前筛选下的结果数”有意义时显示，并配正确的单复数/标签。
- 主操作放在 `actions` 的最右侧，次操作在它左侧；同一页面只有一个主操作。搜索、筛选、工具栏在内容之上，不要把一个筛选器散落在卡片里。
- 默认内容包在模板卡片中；只有表格自身具有完整边界或需要整宽时用 `fullBleed`，不要用 `fullBleed` 逃避 padding。
- 加载、错误、空状态放在内容槽里，保留页面标题和主操作，使用户仍能理解上下文；不能整页白屏或只剩一个红字。
- 需要页面自有顶栏的既有模块（订单、客户、库存/补货、报表等）可以保留“页面自有 header”模式：`h1` 使用 `oh-type-title`，副标题用 `oh-type-meta` 或 14px muted 文案，右侧仍是次要在左/主操作在右，正文 `p-4 md:p-6`。这不等同于可以再造一个 AppShell；同一页面不得再叠一层 `AdminPageLayout`。

### 5.3 列表页

1. 模板头部：标题/范围、结果计数、主创建操作。
2. 搜索与筛选：有明确标签、可清空、可组合；修改筛选把页码重置到 1；刷新与筛选请求不能互相覆盖（注意 race 保护）。
3. 表格：使用 `ListTable` 或同页已统一的语义化 `<table>`（`aria-label`、`th scope="col"`、外层 `overflow-x-auto`）。默认有时间序列语义的账本按时间顺序展示（`ListTable` 用 `defaultSort={false}`），只有业务需要时才默认按列排序。排序列的 `aria-sort`、键盘按钮和方向图标由对应表格负责。
4. 数据状态：`AsyncState` 处理首次加载/失败/空；后台刷新失败时保留上次成功内容，并明确提示“可能是旧数据”，不要清空列表（参考 `OdooSupplierDirectoryPage` 的既有做法）。筛选后无结果要显示区别于“尚未创建任何数据”的文案，并给出清空筛选/新建入口其中之一。
5. 分页：`ListPagination` 放在列表下方，隐藏在没有结果时；不要同时显示“Showing …”和另一套自定义分页计数。无限滚动/`Load more` 仅用于已有此设计的 `StockListPage` 类列表，并保留按钮回退。
6. 行操作：放在最后一列，文字先于图标；每个行的同名图标按钮必须有包含行标识的 `aria-label`（例如 `Edit supplier Acme`）。禁止 hover 才出现的唯一编辑/删除入口。
7. 表格内的长文本允许换行或横向滚动，不要把关键字段压成 8px 字或省略号到不可读；滚动条应出现在表格容器内，不是整个页面。

### 5.4 详情、创建与编辑

- 详情页：沿用 `OrderViewPage`/`ProductViewPage` 的页面模式——粘性顶栏包含返回控件、实体名/单号 `h1`、状态 pill 和关键标识，右侧是次操作与主操作；正文 `p-4 sm:p-6`，内容常用 `max-w-[1440px] space-y-4/5`，明细按区块卡片组织，长页可用右侧锚点导航（桌面）和横向滚动标签（移动）。元数据放摘要区，不要整页塞进一个多列表格。
- 创建/编辑页：字段必须有可见标签（占位符不是标签）、必填标记、帮助文本和清晰的错误归属。字段间距和输入高度按第 6.2 节；提交按钮位于表单底部/固定操作栏，**取消在左、保存在右**，保存是主按钮。
- 短小、单一目的的操作可用 `Modal`；字段多、需要多段校验或已经有独立路由的任务用页面，不要不断把新表单塞进 520px 弹窗。需要展示大量上下文时不要用弹窗。
- 提交中禁用重复提交并用 `busy`/loading 文案（按钮文字要变化，如 “Saving…”），不要只把按钮变灰。失败保留用户输入、定位到字段/顶部错误摘要；成功要有可感知的状态变化，不能只关闭弹窗而无反馈。
- 有未保存改动的表单/编辑页必须接入现有 `useUnsavedChanges`：保留 dirty 状态/checker，离开动作（取消、返回、页面内跳转、关闭含未保存内容的弹窗/抽屉）都要经过 `confirmNavigation` 或等价的同一确认流程，不能绕过；Sidebar 导航已接入该确认，新增导航入口要自行接入。当前 provider 不是全局 `beforeunload` 拦截器，浏览器刷新/关闭如业务上必须拦截，要单独接入并验证（参考现有盘点页的实现）。不要用浏览器原生 `confirm()`/`prompt()`/`alert()`。

### 5.5 设置页

- 用 `SettingsPage` 作为顶层（负责 Settings 标题、顶部标签、返回/子标签和 `p-4 pb-24 md:p-6` 的外边距），其内部区块可复用 `SettingsScaffold` 的版式与间距。
- 设置页不要套 `AdminPageLayout`，也不要把列表的紧凑 13px/44px 行样式搬进设置长表单。设置行采用更宽松的 52px 控件高度和 16px 文字，以保证配置可读性。
- 但不要直接拿 `SettingsScaffold` 里的静态 `ToggleSwitch`、硬编码示例时间 `STAMP`、只能显示不能点的 `Segmented` 来实现新表单。新设置项必须使用真实可交互、可 Tab 到达、带 label 和状态的控件；可以只复用它的行容器/字段排版和真实表单组件。
- 每个设置页只保留一种保存策略（即时保存或显式保存）；同一页不能有的字段即时保存、有的字段要按按钮保存却没有说明。危险配置操作要有确认和失败回显。

### 5.6 收银、总览、AI、平台等专用界面

- **收银/销售（`/`、`/sell`、`/register`）**：优先操作速度和触摸可达性。保留宽布局与默认收起侧边栏，不要套后台列表 padding/密度；主要行动（加入购物车、收款、完成）在所有目标视口始终可达，不能挤到不可见或依赖 hover。金额、税费、找零等关键数字沿用现有结账/打印规则，UI 不得自行重算或改写业务精度。
- **总览（`/overview`、`/dashboard`）**：沿用自身的启动器/顶栏和 `overview.css` 的画布层级；不要在内部添加普通后台 Header/Sidebar。KPI、卡片和启动器保持同一圆角、阴影和文字层级。
- **AI 助理**：沿用 `assistant-workspace.css` 和既有 composer；可读性优先，输入区在桌面/移动端高度自适应。建议/回答/预览卡必须有明确标题、来源/时间范围、可执行动作和失败状态；不要把模型输出装成普通实测数据。AI 的只读/写边界、确认和预览流程不得在换皮时被绕过。
- **平台管理**：使用 `platform.css` 的独立视觉范围，但仍继承品牌 token、语义状态色、可访问性、焦点和弹窗规则；不要把平台专属的窄布局复制到门店后台。
- **打印/小票/条码标签**：由现有 `@media print`、`.receipt-overlay`、`.barcode-label` 和 @page 规则控制。不要为了屏幕对齐改动这些打印规则；打印版要单独验证。

---

## 6. 交互组件细则

### 6.1 按钮与操作层级

- 一个区域只给一个最高层级主操作；不把“查看/编辑/删除”都做成填充主按钮。主操作用 `AdminPrimaryButton`；次要操作（取消、筛选、批量次要动作）用 `AdminSecondaryButton` 或 `AdminOutlineButton`；表格行内操作用 `AdminRowActions` 的文字链接模式。危险操作在页面/行内用 danger 语义的 outline 或文字样式，最终确认按钮才用 filled danger；不要用亮绿色当编辑按钮的“常规”颜色，也不要在新页面使用旧 `RowActions` 的硬编码颜色。
- 按钮顺序：次要在前、主要在后；底部操作栏右对齐，使用 `AdminActionFooter` 的 AI/安全区预留。不要在表单里左右两组保存按钮。
- `AdminNavyButton` 现有外观已是橙系，不要因为名字再加回深蓝。`AdminPillButton` 仅用于紧凑的筛选/快捷启动；不要让它扩散成通用按钮。
- 禁用状态必须能解释原因（可见 tooltip/说明或相邻提示），不能只靠降低透明度；提交中的按钮必须同时有 loading 状态和防重复提交。
- 图标按钮（关闭、刷新、删除）最小可点击区域 44×44px（管理按钮和弹窗关闭按钮已有实现）；表格/筛选紧凑工具条中的文字控件可较小，但不得变为唯一入口且移动端必须有足够的触摸区域。图标旁有文字时，图标统一从 lucide-react 或现有 `components/icons` 取，不混用 emoji 代替功能图标。

### 6.2 表单控件与筛选

- 标签在控件上方或左侧，13–14px；控件使用 `min-h-11`（设置行 52px）；桌面输入文字可用 14px，移动端输入用 16px（`text-base`）以避免 iOS 自动放大；焦点使用 `--oh-primary` 边框/ring，不能靠浏览器默认蓝框混搭。
- 搜索框用 `type="search"`，有 `aria-label` 或可见 label；按需防抖，但输入值不能被请求返回覆盖；搜索清空按钮要有标签。
- 筛选模式在同一面板内保持一致：跨字段组合筛选用明确的 “Apply filters”/“Clear all” 和已应用条件摘要，单一搜索框可 250–300ms 防抖即时查询（对应页已有模式就沿用）。不要把即时搜索与需要点击 Apply 才能生效的字段混在一起却不说明；应用/清空筛选后页码回到 1，并把已应用条件保留在页面状态或 sessionStorage，刷新不丢。
- 错误提示紧邻字段（`role="alert"` 或 `aria-describedby` 关联），服务端错误在表单顶部给出摘要并尽量映射到字段。不要只用一个 toast 说“保存失败”而不说明哪个字段/能否重试。
- 日期、时间、时区、金额、税额、库存精度等业务口径不在 UI 规范里重新定义；使用项目提供的 formatter/context/API 数据。展示完整时间时用门店时区，不显示 UTC 裸时间，不重新引入 Adelaide 时区。

### 6.3 弹窗、确认与抽屉

- `Modal`：标题必须有 `aria-labelledby`，视口高度不超过 `100dvh - 2rem`，正文区滚动、footer 始终可见；手机左右 padding 16px、桌面 24px。关闭按钮 44×44px 且有 `“Close dialog”` 标签。点击遮罩默认**不关闭**表单弹窗，防止误触丢失输入；需要点击遮罩关闭时显式传 `closeOnOverlayClick`。
- `ConfirmDialog`：用于删除、作废、合并、取消订单等有后果的动作。标题是动作+对象，正文说明后果（尤其是否可恢复）；按钮文案用具体动词（“Delete supplier”），不要只有 “OK”。有 `reason` 要求时在确认前校验非空；繁忙时禁止关闭/重复确认；错误在该对话框内显示，不丢上下文。默认 variant 必须是 `danger` 给危险操作。
- `AlertDialog`：用于阻断当前任务并需要用户知晓/选择的信息提示；不是装饰性 welcome modal。自动弹出只能用于必须立即知道的状态（登录、权限、未保存离开），不要打扰正常浏览。
- 不支持可嵌套的 dialog；需要的子流程改为抽屉、页面或先关闭当前 dialog 再打开下一个。抽屉（如预测明细、购物车）必须保留标题、关闭按钮、焦点圈定和返回触发点的焦点。
- 不使用原生 `window.confirm`、`window.alert`、`window.prompt`。不要为单个弹窗写新的 overlay/focus trap。

### 6.4 状态反馈、空状态与错误恢复

- 加载：`AsyncState loading` / aria-busy / `role="status"`，延迟超过约 3 秒才显示“仍在加载”类慢状态（可复用现有 `.slow-status`），不要闪一下骨架又变内容。局部刷新不应把整个表单/页面清空。
- 失败：错误文案要包含发生了什么和用户能做什么（Retry/Clear filters/检查依赖）；使用 `role="alert"` 并在有重试动作时禁用重复重试。依赖（供应商、门店、权限）加载失败时不能展示可能误导的可提交表单。
- 空：首次空显示“还没有 X”+唯一主要建立入口；筛选无结果显示“没有匹配结果”+清空筛选。不要把空状态写成一个让人不知道该做什么的灰色句子。
- 失败保留旧数据时，要在同一区域明确标出“这是上次成功结果，可能已过期”，且错误不覆盖数据。不能把过期数据当作实时数据。
- 成功：优先在触发处给出明确结果（状态变更、行更新、就地确认，或上下文里的 `role="status"` 提示），不要只靠 toast/短暂闪现。项目目前没有通用 toast/Toaster 库，**不要为单个功能引入新 toast 依赖**；shell 级横幅/通知由 `AppShell`、`FrontendUpdateNotice`、`SampleDataBanner` 等现有入口负责。
- aria-live 只用于确实需要播报的状态变化，避免每个表格行/每个小图标都播报。

---

## 7. 响应式与设备

- 管理页基线目标视口：390px（手机）、768px（平板/窄窗口）、1440px（桌面）；高风险页面（收银、表格、AI composer）按现有 UAT 习惯补 320px。新增或改动的 UI 至少自查这些宽度，不只看 1440。
- 不出现页面级横向滚动；表格允许在自身容器内横向滚动，底部操作栏和筛选器改为换行/纵向排列。使用 `min-w-0`、`flex-wrap`、`dvh`、`env(safe-area-inset-*)`，不要写死 `100vh` 或假定没有刘海/底部 home indicator。
- 移动端导航抽屉由 `AppShell` 统一处理，页面不得再添加 hamburger 或移动底部导航。遮罩、body 滚动锁定、Escape 和返回导航都按壳层现有行为。
- 移动端可操作区域：主要按钮、分页、弹窗操作和图标按钮至少 44px 高/宽；次要文字链接允许较小但必须有足够间距；不要把 hover 才能看见的操作（hover-only 菜单/提示）作为唯一入口。
- POS 设备既有的大触摸密度和收银键盘操作优先保持；不要因为“和后台一致”把收银按钮缩小到后台表格按钮尺寸。

---

## 8. 无障碍与键盘

1. 语义优先：页面 `main`/`h1`/`h2`、按钮用 `<button>`、链接用 `<a>`；不要用 `div` 模拟按钮却漏掉键盘/role/tabIndex。表格使用 `ListTable` 或具备表格语义的现有控件。
2. 每个输入都有可访问名称（label/`aria-label`），必填/错误/帮助通过 `aria-required`、`aria-invalid`、`aria-describedby` 等关联；错误有文字说明，不只红色边框。
3. 焦点必须可见且不被移除：遵循全局 `focus-visible` outline 2px + offset 2px / ring 规则；不要 `outline-none` 后不提供替代样式。弹窗打开焦点进入、Tab 被圈定、Escape 关闭、关闭后返回触发按钮，统一用 `useDialogFocus`。
4. 纯图标按钮有 `aria-label`；装饰图标 `aria-hidden="true"`；排序按钮有标题/可访问名称；可展开控件有 `aria-expanded`/`aria-haspopup`。
5. 对比度：正文/交互文本满足 4.5:1，大号文本/非文本图形满足 3:1；不确定时用现有主题 token，不叠加低对比透明色。不要只用颜色表示错误、选中、状态或图表系列。
6. 动画/过渡要尊重 `prefers-reduced-motion`（全局已有规则）；新增 JS 动画也要能直接关闭或不依赖动画理解。
7. 页面有标题层级和跳过导航；顶部更新提示/样例数据横幅不得抢焦点或阻断 Tab 顺序。固定浮层不得遮住可操作的 footer/键盘焦点控件（`AdminActionFooter` 和 `AdminPageLayout` 已为 AI 入口留位）。
8. 可用 `@axe-core/playwright`（项目已有依赖）或既有可访问性 UAT 做检查；工具无报错不等于人工键盘流程通过，关键流程需要实际 Tab/Escape 验证。

---

## 9. 文案、数据展示与 AI 边界

- 产品界面默认英文（en-AU）并与当前页面术语保持一致；同一实体不要在不同页面叫不同名字。中文只用于内部文档/说明，不突然混入 UI 文案（除非已有语言上下文/用户输入）。
- 文案短、具体、面向动作：标题用领域名词，说明写范围和下一步；避免 “Oops!”、“Something went wrong”、空泛的 “Welcome to your dashboard” 或重复标题的段落。错误要给可执行下一步。
- 状态、数量、金额、时间、来源必须来自已有 API/状态模型/格式化工具。UI 不发明价格、库存、税率、供应商、门店时区，也不把缺失值显示成 0 或猜测值；缺失值统一显示 `—`（领域文档另有明确空值文案时从其规定）。加载中/失败时不要显示 0。
- 时间序列、同步状态、AI 结论要显示必要的“截至/更新时间/数据范围”。有数据新鲜度差异时（缓存、后台刷新、同步滞后）必须明确标出，不能用“刚刚更新”包装旧数据。
- AI 回答/卡片与普通业务数据视觉上要可区分：标明 AI/建议/估算/预测，以及所依据的时间范围和来源；预测的 U50/P50/P80、估计成本、缺失交期等口径沿用功能文档，不在 UI 里悄悄去掉不确定性标签。AI 不能通过换皮被写成“已确认建议”或绕过预览/确认写入流程。
- AI 不可用/额度不足/未配置时显示明确原因和替代路径（重试、设置、手动进入页面）；不要把服务端失败显示成空回答。AI-only 工作区的导航/只读提示仍由现有 gate/Notice 管理，不在页面里绕过。

---

## 10. 新增 UI 的决策清单

开始写页面前按顺序确认：

1. 这是管理列表、设置、收银、总览、AI 还是平台页面？选对应的唯一样板/壳，不跨模板拼装。
2. 标题、计数、主操作、搜索/筛选、内容区、分页是否各只有一个？是否已使用共享模板和按钮？
3. loading/error/empty/stale/disabled/busy/success 是否都设计并实现？
4. 所有颜色是否走语义 token，所有数字/日期/金额是否走共享 formatter 和门店时区？
5. 弹窗是否必要、是否可键盘操作/返回焦点、提交失败是否保留输入？
6. 390/768/1440 是否可用，固定 AI/底部栏/安全区是否不遮挡，触摸区域是否足够？
7. 是否误加了第二个 Header/Sidebar、第二套按钮、旧表格、旧空状态或硬编码蓝色/红色/白色？
8. 是否影响业务口径、权限、只读/写路径或 AI 预览？有则按 AGENTS 更严格的业务验证和真实环境边界执行。

---

## 11. 验证与交付

- 纯 UI 改动优先跑 `npm run typecheck`、改动文件的定向 `npx eslint <files>`、相关单测；不要为了 UI 文案/样式默认启动本地生产构建（遵循 AGENTS 的 owner preference）。需要运行页面验收时记录环境、视口、路径、浅/深色与结果；本地静态检查通过不等于线上验收通过。
- 视觉/响应式验收至少覆盖 390、768、1440 三个宽度（高风险收银/密集表格补 320），以及键盘 Tab/Escape、错误重试、空/加载和至少一个相关业务状态。共享弹窗/全局 CSS 改动要回归所有主要使用处，不能只测触发它的新页面。
- 交付说明中分别写清：改了什么、哪些是本地检查、哪些是线上/人工验证、尚存遗留和未验证范围。不要只用“编译通过”宣称 UI 已验收。
- 发布/提交/部署边界以根 `AGENTS.md` 为准：只提交任务范围文件，不夹带无关脏文件；推送后按当前流程核对部署状态和运行 SHA。UI 规范本身不会授权绕过权限、业务写入或部署验收。

---

## 12. 现存遗留与迁移规则

当前代码中仍存在以下历史模式。它们可以继续工作，但**不是新代码模板**：

| 遗留模式 | 新代码/迁移目标 |
|---|---|
| `PageScaffold` 60px 临时页头 | 实际页面使用 `AdminPageLayout` / `SettingsPage` 等对应模板；完成后删除占位 |
| `DataTable` 蓝底大写表头、旧字号 | `ListTable`（浅色表头、清晰分隔、可排序/响应式容器） |
| `EmptyState` 仅灰色大号提示 | 列表数据空用 `AsyncState` 或 `AdminEmptyHero`，要带可行动作/区分筛选无结果 |
| `ConfirmDialog` 内硬编码 `#00a3ee` / `#e2231a` 与旧蓝/红类 | 保留其确认语义和 focus trap；改动时迁到 `--oh-primary`/`--oh-danger` 等语义 token，不在新组件复制这些值 |
| `EntityFormModal` 等旧弹窗的硬编码蓝色按钮 | 使用 `AdminPrimaryButton` 或同页统一按钮；新弹窗优先 `Modal` |
| `RowActions` 旧组件的硬编码蓝/绿/红 | 使用 `AdminRowActions` 的语义 token 版本，或同页已统一的语义化 action 样式 |
| `SettingsScaffold` 的静态 `ToggleSwitch`、硬编码 `STAMP`、非交互 `Segmented` | 只复用版式/行容器；新设置项用真实可交互控件，时间来自状态/API，分段选择用可聚焦的 button 组 |
| `ui/button.tsx` CVA 按钮与后台 `Admin*Button` 混用 | 当前后台统一用 `Admin*Button`；不要同一区域混搭，通用基础组件升级另行处理 |
| 页面内 `text-rose-*`、`bg-red-50`、`#...` 等直接颜色 | 迁移到语义 token；仅处理本次改动的区域，禁止整文件顺手重做 |
| `AdminNavyButton` 旧名称/旧深蓝视觉 | 视觉已归品牌橙，新增不使用深蓝按钮；命名迁移单独进行 |
| 单页专属的全局 CSS/宽度/字号 | 复用共享模板和 scoped CSS；真正的新系统模式先改共享组件和本规范，再推广页面 |

迁移时遵循：**先改共享组件/规范，再改一个代表性页面验证，最后分批推广**；不要在每个功能 PR 里各自造一套“统一”。如果某个旧页面需要大改才能合规，在交付中把它列为后续迁移项，不要为了“看起来一致”扩大当前任务。

---

## 13. 参考实现（先读这些）

- 页壳、顶栏、侧栏、AI 浮层：`pos-ui/src/components/AppShell.tsx`
- 管理页骨架、按钮、搜索/计数卡片、底部栏：`pos-ui/src/components/admin/AdminPageLayout.tsx`
- 加载/失败/空/依赖失败：`pos-ui/src/components/admin/AsyncState.tsx`
- 列表分页：`pos-ui/src/components/admin/Pagination.tsx`
- 密集表格与排序：`pos-ui/src/components/admin/ListTable.tsx`
- 弹窗/确认/提示：`pos-ui/src/components/admin/Modal.tsx`、`ConfirmDialog.tsx`、`AlertDialog.tsx`
- 设置页：`pos-ui/src/components/admin/SettingsPage.tsx`、`SettingsScaffold.tsx`
- 筛选/日期：`pos-ui/src/components/admin/FilterSelect.tsx`、`FormDatePicker.tsx`、`FormDateRangePicker.tsx`
- 品牌与语义 token：`pos-ui/app/brand-tokens.css`、`pos-ui/app/globals.css`
- 近期统一过的列表/分页示例（用于行为、状态和分页参考，不表示它们的每一处颜色/圆角都已达标）：`pos-ui/src/components/OrithosPurchaseOrdersPage.tsx`、`OdooSupplierDirectoryPage.tsx`、`NativeCustomerDirectoryPage.tsx`

以上组件与文件是当前实现的主要参考；若实现与本规范冲突，以本规范为新代码目标，并在对应任务中修正共享组件或记录明确的迁移项。
