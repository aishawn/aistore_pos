# Chrome 扩展 0.5.11 发布验证记录

验证日期：2026-12-31（Asia/Shanghai）

发布候选：`dist/orithos-assistant-extension-0.5.11.zip`

- 大小：136,696 bytes；34 个条目；`manifest.json` 位于 zip 根（无 `extension/` 外层目录）
- SHA-256：`71a0eb80934109fd02204dcf25ee4bb87208f1cd2d436b676962111f7743bbf4`
- 版本：`0.5.11`（`manifest.json` 与 `package.json` 一致）
- 运行时环境：SKR / Demo 的 `/api/public/version` 在验证时 frontend/backend 均为
  `2a717f8a4d3d87c7f82c9f6977a347b063df63b6`
- 浏览器：Chrome 159.0.8154.113（Windows，Playwright 启动）

## 结论

本地发布门禁通过，可作为 Chrome Web Store 上传候选：

| 门禁 | 结果 |
|---|---|
| Node 单元测试 `npm test` | 138 通过 / 0 失败（按本次提交的测试文件计；本地工作区另有 1 个未跟踪的历史草稿测试文件 6 项也通过，未纳入提交） |
| 静态检查 `npm run check` | 通过（25 JS 文件，manifest 0.5.11） |
| 发布包校验 `npm run package:verify` | 通过（根 manifest、无禁止文件、hash 匹配） |
| 发布级 E2E `npm run test:release` | 15 checks / 0 失败（真实 Chrome + 解压发布包 + 真实 SKR 登录 + mock 边界） |
| 扩展 E2E `npm run test:e2e` | 通过：54 checks，2 个真实 AI 问答，10 张截图 |
| 体验 E2E `npm run test:ux` | 通过：49 checks，17 张截图，9 个助手响应 |
| 就绪度 E2E `npm run test:readiness` | 通过，0 console errors |
| 语音权限 E2E `npm run test:voice-permission` | 通过：21 checks，5 张截图 |
| 外部登录 handoff `npm run test:handoff` | 通过（重放被拒绝） |
| 门店地址登录 UI `store-address.visual.mjs` | 通过，11 张截图 |

证据根目录：`orithopos-master/deliverables/2026-12-31-assistant-release-validation/evidence/`
（`release/`、`regression/`、`unit-tests.log`、`static-check.log`、`package-verify.log`）。

## 测试设计矩阵

### A. 发布包与合规

| 用例 | 验证内容 | 结果 |
|---|---|---|
| PKG-01 | zip 与 `.sha256` 一致 | 通过 |
| PKG-02 | 解压后 `manifest.json` 在根，版本 0.5.11、MV3，无外层 `extension/`，含 sidepanel/background/icons | 通过 |
| 单测 `package.test.mjs` | 平铺包通过校验；旧的包裹 `extension/` 的 zip 被拒绝 | 2 项通过 |
| `npm run check` | manifest 权限/隐私/安全不变量、JS 语法与静态检查 | 通过 |

### B. 干净 Chrome 首次加载（真实运行）

从 zip 解压目录以 unpacked 方式在全新 profile 加载：

| 用例 | 验证内容 | 结果 |
|---|---|---|
| LIVE-01 | Chrome 读到扩展名、版本 0.5.11、MV3、side_panel | 通过 |
| LIVE-02 | 真实 SKR 账号登录成功并进入聊天主界面 | 通过 |

### C. 真实数据问答（SKR，2026-12-31 / 门店时间 2027-01-01）

| 用例 | 输入 | 期望 | 实际 |
|---|---|---|---|
| LIVE-03 | 中文“昨天卖得最好的商品是哪个？” | 中文回答；`responseLanguage=auto`、`surface=browser_extension` | 中文，返回“单品销量排行”（BRICK LANE HI FI LAGER 355ML，A$114.00 / 36 件） |
| LIVE-04 | 中文“明年销量预测” | 中文说明预测边界，不越界预测 | “可以预测门店级的未来净销售额和净销量…目前门店预测支持 1–28 天。” |
| LIVE-05 | 中文“哪些产品滞销了？”（未给时间） | 中文给出明确统计区间与结果 | 中文，最近 30 天（2026-12-03 至 2027-01-01）滞销表 |
| LIVE-06 | 中文“销量预测？”→“那未来7天呢？” | 先中文澄清时间范围，再完成 7 天预测 | 中文澄清 → “门店级预测（未来 7 天，2027-01-01 至 2027-01-07）…” |
| LIVE-07 | 英文“Which products are out of stock?” | 英文回答缺货/补货建议 | 英文“Replenishment suggestions / Partial data”，列出 Out of stock 商品 |
| LIVE-08 | 上述真实会话 | 无未捕获页面异常 | 0 page errors |

补充：上一轮（同一发布周期内）已对助手后端做过 23 个场景 × SKR/Demo × 网页/扩展两个入口的
真实数据问答矩阵（92 个场景-入口、116 轮对话），均 HTTP 200 / `code=0`，覆盖中英文、
相对日期、销量排行、滞销、预测边界与澄清后续问、追问细化、无关问题拒答，证据在
`orithopos-master/.local/ai-open-probe/out/`，并已记录到腾讯文档分表
`10_第八轮_修复与验证`。本轮在发布包内复核的是与本次改动/发布风险直接相关的问答。

### D. 设置与偏好

| 用例 | 验证内容 | 结果 |
|---|---|---|
| MOCK-01 | 设置回答语言为 `简体中文`，存储为 `zh`，请求携带 `responseLanguage=zh` | 通过 |
| MOCK-02 | 重新加载侧栏后面板保持 `zh` | 通过 |
| 既有 UX E2E | 设置页回答语言/答案风格、叠加层开关、语言切换、退出登录清理会话与聊天 | 通过 |

### E. 输入健壮性、安全与故障恢复

| 用例 | 验证内容 | 结果 |
|---|---|---|
| MOCK-03 | 输入上限 4000 字符；空 Enter 不发送；Shift+Enter 换行；超长被阻止并提示 | 通过 |
| MOCK-04 | 回答中含 `<img data-xss onerror>`、`javascript:` 链接、外部域名链接、安全 Orithos 链接 | 无脚本执行、危险元素 0、仅保留 orithos.com.au 路由链接、粗体正常渲染 |
| MOCK-05 | 模拟 HTTP 503：自动重试 1 次（共 2 次请求）→ 错误提示 `role=alert` → 点击 “Try again” 恢复成功；重试携带相同 `clientTurnId` 与 `responseLanguage=zh` | 通过 |
| LIVE-08 / 既有 E2E | 页面错误、控制台错误 | 0 page errors / 0 console errors |

### F. 既有功能回归（真实 Chrome）

| 套件 | 覆盖摘要 | 结果 |
|---|---|---|
| `extension.e2e.mjs` | 干净安装、引导、保留字门店拒绝、真实 SKR 登录、starter prompts、库存回答→打开 `/stock/replenishment`、新对话、销售表现简要回答、来源、复制、设置、叠加层添加/移除、中文切换、320px 暗色无横向溢出、退出登录清理 | 54 checks 通过 |
| `ux.e2e.mjs` | 销售/排行/补货结构化回答卡、中文补货、491/320 宽度、暗色、语音 UI、模拟转写、语音取消/失败/禁用转写 | 49 checks 通过 |
| `readiness.e2e.mjs` | 无数据源 → partial 同步 → first snapshot + 90 天历史等待提示（且不广告可点击推荐问）→ deep ready；0 console errors | 通过 |
| `voice-permission.e2e.mjs` | 真实 Chrome 麦克风权限允许/拒绝/关闭/重试/Web Speech 回退 | 21 checks 通过 |
| `handoff.e2e.mjs` | `orithos.com.au` 外部消息握手、后台校验、写入 `storage.session`、打开聊天；重放拒绝 | 通过 |
| `store-address.visual.mjs` | 门店地址分字段登录 UI、中文占位/提示/保留字本地化、无未捕获错误 | 11 张截图，通过 |

## 本轮发现并修复的问题

| 问题 | 影响 | 修复 |
|---|---|---|
| 0.5.11 zip 把内容包在 `extension/` 目录下，旧清单还要求“zip 只含 extension/” | **发布阻断**：Chrome Web Store 要求 `manifest.json` 在 zip 根，上传会被拒 | `scripts/package.mjs` 改为平铺根目录打包；新增 `scripts/verify-package.mjs` 与 `npm run package:verify`；新增 `tests/package.test.mjs`；更新 README/历史清单说明 |
| `extension.e2e.mjs` 报告版本写死 `0.5.4`，`helpers.mjs` 默认环境文件路径多套了一层仓库目录（导致 live 检查被跳过） | 会产出错误版本元数据且漏跑真实登录 | 版本读取 `manifest.json`；helpers 先找 `orithopos-master/.env`，再兼容旧布局 |
| `readiness.e2e.mjs` 仍断言旧版 checklist UI（`.readiness-check`、旧标题/旧按钮）且未 mock `/api/ai/config/client` | 回归误报失败（旧契约/真实 404） | 按当前 readiness 单卡 + snapshot 契约更新断言/fixtures；mock AI client config；console 错误附带来源定位 |
| README / 试点清单停留在 0.5.4 / 0.5.10 / 101 tests，商店填写单仍写 0.5.5 | 发布操作口径不一致 | 更新到 0.5.11、144 tests、新命令、新安装方式与平铺 zip 要求 |
| 次要副本目录 `v1/orithos-assistant-extension/dist/` 仍是旧的嵌套 zip | 可能误传旧产物 | 已用新平铺 zip + `.sha256` 覆盖同步 |

本轮没有修改扩展运行时源码（`extension/` 下文件与 0.5.11 源码一致）；接口、问答修复与
后端改动在上一轮已完成并部署，运行时 SHA 为 `2a717f8a`。

## 未由本轮自动化覆盖（发布前人工/商店侧）

- Chrome Web Store 开发者后台的上传、商店字段最终确认、截图/隐私声明签署与 Google 审核。
- Demo 店铺的扩展登录：本轮发布包 live E2E 使用 SKR 凭据（`ORITHOS_SKR_USER/PASS`）；
  Demo 已在上一轮后端问答矩阵中验证。若需要，可在同一机器上补充真实 Demo 账号手工登录一次。
- 真实麦克风音频识别：自动化使用真实 Chrome 权限 + 假麦克风/模拟转写；未验证真实语音质量。
- 品牌站 `orithos.com.au/downloads/` 上的下载副本需在站点发布时替换为本记录中的平铺 zip
  （SHA-256 同上），并替换 `.sha256` 文件。

## 复现命令

```powershell
cd orithopos-master\orithos-assistant-extension
npm test
npm run check
npm run package:verify
npm run test:release
npm run test:e2e
npm run test:ux
npm run test:readiness
npm run test:voice-permission
npm run test:handoff
node tests/e2e/store-address.visual.mjs
```
