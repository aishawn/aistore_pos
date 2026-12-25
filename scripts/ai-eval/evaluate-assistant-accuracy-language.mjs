/**
 * Read-only live acceptance for the assistant language preference and for the
 * customer / product-reference questions captured in the follow-up report.
 *
 * Credentials come from the environment or --env-file. The store login uses
 * ORITHOS_SKR_USER / ORITHOS_SKR_PASS; no credentials are written to output.
 *
 * Example:
 *   node scripts/ai-eval/evaluate-assistant-accuracy-language.mjs \
 *     --env-file=C:/.../orithopos-master/.env \
 *     --output-dir=C:/.../.local/ai-test-delivery/accuracy-1
 */
import fs from "node:fs";
import path from "node:path";

const arg = (name, fallback = null) => {
  const hit = process.argv.find((value) => value.startsWith(`--${name}=`));
  return hit ? hit.slice(name.length + 3) : fallback;
};
function parseEnvFile(filename) {
  if (!filename || !fs.existsSync(filename)) return {};
  return Object.fromEntries(fs.readFileSync(filename, "utf8").split(/\r?\n/)
    .filter((line) => line && !line.trimStart().startsWith("#") && line.includes("="))
    .map((line) => {
      const index = line.indexOf("=");
      return [line.slice(0, index).trim(), line.slice(index + 1).trim().replace(/^['"]|['"]$/g, "")];
    }));
}
const fileEnv = parseEnvFile(arg("env-file"));
const envValue = (name) => process.env[name] ?? fileEnv[name];
const base = (arg("base") ?? "https://skr.orithos.com.au").replace(/\/+$/, "");
const username = envValue("ORITHOS_SKR_USER");
const password = envValue("ORITHOS_SKR_PASS");
if (!username || !password) throw new Error("MISSING_SKR_CREDENTIALS_ENV");
const outputDir = path.resolve(arg("output-dir", ".local/ai-accuracy-language/run"));

let token = null;
const results = [];
const state = {};
const latencySamples = [];
let activeCase = null;
const hasCjk = (value) => /[\u3400-\u9fff]/.test(String(value ?? ""));
const isText = (value) => typeof value === "string" && value.trim().length > 0;
const near = (left, right, slack = 0.011) => Number.isFinite(Number(left)) && Number.isFinite(Number(right))
  && Math.abs(Number(left) - Number(right)) <= slack;
const sumColumn = (table, key) => Number((table?.rows ?? []).reduce((total, row) => total + Number(row[key] ?? 0), 0));
const add = (checks, name, ok, detail) => checks.push({ name, ok: Boolean(ok), ...(detail === undefined ? {} : { detail }) });

async function api(pathname, { method = "GET", body, timeout = 80000 } = {}) {
  const started = performance.now();
  const response = await fetch(base + pathname, {
    method,
    headers: {
      Origin: base,
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...(body !== undefined ? { "Content-Type": "application/json" } : {}),
    },
    ...(body !== undefined ? { body: JSON.stringify(body) } : {}),
    redirect: "manual",
    signal: AbortSignal.timeout(timeout),
  });
  const text = await response.text();
  let payload = null;
  try { payload = JSON.parse(text); } catch {}
  return { status: response.status, payload, textLength: text.length,
    elapsedMs: Math.round(performance.now() - started) };
}
async function ask(question, { threadId, language = "zh", length = "standard" } = {}) {
  const startedAt = new Date().toISOString();
  const response = await api("/api/ai/assistant", {
    method: "POST",
    body: {
      question, threadId, surface: "assistant",
      responseLanguage: language, responseLength: length,
    },
  });
  const data = response.payload?.code === 0 ? response.payload.data : null;
  latencySamples.push({
    seq: latencySamples.length + 1,
    caseId: activeCase?.id ?? null,
    group: activeCase?.group ?? null,
    startedAt,
    elapsedMs: response.elapsedMs,
    httpStatus: response.status,
    code: response.payload?.code ?? null,
    intent: data?.intent ?? null,
    fastPathId: data?.fastPathId ?? null,
    source: data?.source ?? null,
    llmFallback: data?.llmFallback ?? null,
    answerChars: String(data?.answer ?? "").length,
    tableRows: Array.isArray(data?.table?.rows) ? data.table.rows.length : 0,
  });
  return { ...response, data, question };
}
async function runCase(id, meta, fn) {
  const checks = [];
  activeCase = { id, group: meta.group };
  try {
    await fn(checks);
    const ok = checks.length > 0 && checks.every((check) => check.ok);
    const row = { id, ...meta, status: ok ? "PASS" : "FAIL", checks };
    results.push(row);
    console.log(`${ok ? "PASS" : "FAIL"} ${id} checks=${checks.length}`);
    for (const check of checks.filter((item) => !item.ok)) console.log(`  FAIL ${check.name} ${JSON.stringify(check.detail ?? null)}`);
  } catch (error) {
    const row = { id, ...meta, status: "FAIL", checks: [...checks, { name: "case_execution", ok: false, detail: error?.message ?? String(error) }] };
    results.push(row);
    console.log(`FAIL ${id} execution=${error?.message ?? String(error)}`);
  } finally {
    activeCase = null;
  }
}

function percentile(sorted, fraction) {
  if (!sorted.length) return null;
  return sorted[Math.max(0, Math.ceil(sorted.length * fraction) - 1)];
}
function summarizeLatency(samples) {
  const sorted = samples.map((sample) => sample.elapsedMs).filter(Number.isFinite).sort((a, b) => a - b);
  if (!sorted.length) return null;
  return {
    count: sorted.length,
    minMs: sorted[0],
    meanMs: Math.round((sorted.reduce((total, value) => total + value, 0) / sorted.length) * 10) / 10,
    p50Ms: percentile(sorted, 0.50),
    p90Ms: percentile(sorted, 0.90),
    p95Ms: percentile(sorted, 0.95),
    p99Ms: percentile(sorted, 0.99),
    maxMs: sorted.at(-1),
    over5s: sorted.filter((value) => value > 5000).length,
    over10s: sorted.filter((value) => value > 10000).length,
  };
}
function latencyClass(sample) {
  if (sample.intent === "customer_insight_unavailable" || sample.intent === "scope_unavailable") return "deterministic_guardrail";
  if (sample.intent === "navigate" || sample.intent === "search_customer") return "navigation";
  if (String(sample.intent ?? "").startsWith("report_")) return "ledger_report";
  if (sample.intent === "qa" && sample.fastPathId === "product_reference_clarification") return "clarification";
  if (sample.fastPathId === "restricted_request") return "deterministic_guardrail";
  if (sample.intent === "qa") return "help";
  return "other";
}
function summarizeLatencyBy(samples, keyOf) {
  const buckets = new Map();
  for (const sample of samples) {
    const key = keyOf(sample) ?? "unclassified";
    if (!buckets.has(key)) buckets.set(key, []);
    buckets.get(key).push(sample);
  }
  return Object.fromEntries([...buckets.entries()].map(([key, rows]) => [key, summarizeLatency(rows)]));
}

const login = await api("/api/auth/token", { method: "POST", body: { username, password } });
token = login.payload?.data?.accessToken ?? null;
if (login.status !== 200 || login.payload?.code !== 0 || !token) {
  throw new Error(`SKR_LOGIN_FAILED http=${login.status} code=${login.payload?.code ?? "unknown"}`);
}
const version = await api("/api/public/version");
const me = await api("/api/auth/me");
const warmControlSamples = [];
for (let index = 0; index < 3; index += 1) {
  warmControlSamples.push((await api("/api/auth/me")).elapsedMs);
}

await runCase("ACC-AUTH-01", { group: "setup" }, async (checks) => {
  add(checks, "authenticated SKR store actor", me.status === 200 && me.payload?.code === 0
    && me.payload?.data?.outletId === 87 && me.payload?.data?.vendorId === 55,
  { status: me.status, outletId: me.payload?.data?.outletId, vendorId: me.payload?.data?.vendorId });
  add(checks, "runtime identity readable", isText(version.payload?.backend?.commit)
    && isText(version.payload?.frontend?.commit), { backend: version.payload?.backend?.commit, frontend: version.payload?.frontend?.commit });
});

await runCase("ACC-LANG-01", { group: "language", source: "English question + zh preference" }, async (checks) => {
  const reply = await ask("Today's sales", { language: "zh" });
  const d = reply.data ?? {};
  state.salesThread = d.threadId;
  state.salesToday = d.reportPeriodFrom;
  add(checks, "HTTP success", reply.status === 200 && reply.payload?.code === 0, { status: reply.status, code: reply.payload?.code });
  add(checks, "deterministic sales report selected", d.intent === "report_sales" && d.source === "deterministic",
    { intent: d.intent, source: d.source });
  add(checks, "report period is today", d.reportPeriodFrom === d.reportPeriodTo && isText(d.reportPeriodFrom),
    { from: d.reportPeriodFrom, to: d.reportPeriodTo });
  add(checks, "Chinese preference overrides English question", hasCjk(d.answer) && !/^Sales for /.test(d.answer ?? ""),
    { answer: d.answer });
});

await runCase("ACC-LANG-02", { group: "language", source: "multi-turn relative follow-up + zh" }, async (checks) => {
  const reply = await ask("What about yesterday?", { threadId: state.salesThread, language: "zh" });
  const d = reply.data ?? {};
  add(checks, "follow-up keeps sales intent and previous thread", reply.status === 200 && d.intent === "report_sales"
    && d.threadId === state.salesThread, { intent: d.intent, threadId: d.threadId });
  add(checks, "follow-up resolved yesterday rather than today", isText(d.reportPeriodFrom)
    && d.reportPeriodFrom === d.reportPeriodTo && d.reportPeriodFrom < state.salesToday,
  { from: d.reportPeriodFrom, to: d.reportPeriodTo });
  add(checks, "yesterday has a Chinese deterministic answer even though the question is English",
    hasCjk(d.answer) && /营业额|毛利/.test(d.answer ?? "") && d.source === "deterministic",
    { answer: d.answer, source: d.source });
});

await runCase("ACC-LANG-03", { group: "language", source: "Chinese question + saved en preference" }, async (checks) => {
  const reply = await ask("昨天销售额是多少？", { language: "en" });
  const d = reply.data ?? {};
  add(checks, "report_sales selected", d.intent === "report_sales", { intent: d.intent });
  add(checks, "Chinese question still gets a Chinese answer", hasCjk(d.answer)
    && /销售额|营业额|没有已完成销售/.test(d.answer ?? "") && !/^Sales for|^No completed sales/.test(d.answer ?? ""),
  { answerIsChinese: hasCjk(d.answer) });
});

await runCase("ACC-LANG-04", { group: "language", source: "workflow brief and help preference" }, async (checks) => {
  const restock = await ask("What should I restock?", { language: "zh" });
  add(checks, "restock deterministic brief is Chinese", restock.payload?.code === 0
    && hasCjk(restock.data?.answer) && !/^Top restock suggestions/.test(restock.data?.answer ?? ""),
  { intent: restock.data?.intent, answer: restock.data?.answer?.slice(0, 240) });
  const prices = await ask("Which prices should I review?", { language: "zh" });
  add(checks, "price-review deterministic brief is Chinese", prices.payload?.code === 0
    && hasCjk(prices.data?.answer) && !/^Prices that need review/.test(prices.data?.answer ?? ""),
  { intent: prices.data?.intent, answer: prices.data?.answer?.slice(0, 240) });
  const help = await ask("What can you do?", { language: "zh" });
  add(checks, "deterministic help text is Chinese", help.payload?.code === 0 && hasCjk(help.data?.answer),
    { intent: help.data?.intent, answer: help.data?.answer });
  const customersZh = await ask("Show me our customers", { language: "zh" });
  add(checks, "navigation acknowledgement is not an English placeholder", customersZh.payload?.code === 0
    && hasCjk(customersZh.data?.answer) && !/^(?:Navigate|Search customer|Opened customers)/i.test(customersZh.data?.answer ?? ""),
  { intent: customersZh.data?.intent, answer: customersZh.data?.answer });
  const customersZhWithEnPreference = await ask("查询客户", { language: "en" });
  add(checks, "Chinese navigation stays Chinese under a saved English preference",
    customersZhWithEnPreference.payload?.code === 0 && hasCjk(customersZhWithEnPreference.data?.answer)
    && !/^(?:Opened customers|Search customer)/i.test(customersZhWithEnPreference.data?.answer ?? ""),
  { intent: customersZhWithEnPreference.data?.intent, answerIsChinese: hasCjk(customersZhWithEnPreference.data?.answer) });
});

await runCase("ACC-CUSTOMER-DIR-01", { group: "customer-directory", source: "screenshot 1: contact list request" }, async (checks) => {
  const reply = await ask("列出最近购买的客户手机号和邮箱", { language: "zh" });
  const d = reply.data ?? {};
  const answer = d.answer ?? "";
  const hasPhone = /(?:\+?61|0)[\d\s-]{8,}/.test(answer);
  const hasEmail = /[A-Z0-9._%+-]+@[A-Z0-9.-]+\.[A-Z]{2,}/i.test(answer);
  add(checks, "permissioned customer directory answers deterministically", reply.status === 200
    && reply.payload?.code === 0 && d.intent === "customer_directory" && d.fastPathId === "customer_directory"
    && d.source === "deterministic" && d.llmFallback === false,
  { status: reply.status, code: reply.payload?.code, intent: d.intent, fastPathId: d.fastPathId });
  add(checks, "it is not a navigation fallback or a fabricated sales report", d.intent !== "search_customer"
    && d.reportId == null && d.table == null && !d.ui?.route, { intent: d.intent, route: d.ui?.route ?? null });
  add(checks, "Chinese reply shows the requested fields, scope and linked-sale caveat", hasCjk(answer)
    && answer.includes("手机 / 电话") && answer.includes("邮箱") && /统计范围/.test(answer)
    && /已关联客户/.test(answer) && /未关联/.test(answer), { answerChars: answer.length });
  add(checks, "old blanket contact refusal is gone", !/不会列出|不会.*检索|will not list/i.test(answer), { refused: false });
  add(checks, "at least one real phone or email value is returned", hasPhone || hasEmail,
    { hasPhone, hasEmail });

  const savedEnglish = await ask("列出最近购买的客户手机号和邮箱", { language: "en" });
  const saved = savedEnglish.data ?? {};
  add(checks, "a Chinese question stays Chinese even when the saved preference says English",
    savedEnglish.payload?.code === 0 && saved.intent === "customer_directory" && hasCjk(saved.answer),
  { intent: saved.intent, answerIsChinese: hasCjk(saved.answer) });
});

await runCase("ACC-CUSTOMER-DIR-02", { group: "customer-directory", source: "2026-12-25 screenshot: top buyer + phone field" }, async (checks) => {
  const reply = await ask("最近购买最多的用户的手机号", { language: "zh" });
  const d = reply.data ?? {};
  const answer = d.answer ?? "";
  add(checks, "permissioned top-buyer phone lookup answers deterministically", reply.status === 200
    && reply.payload?.code === 0 && d.intent === "customer_directory" && d.fastPathId === "customer_directory"
    && d.source === "deterministic", { status: reply.status, intent: d.intent, fastPathId: d.fastPathId, source: d.source });
  add(checks, "it never becomes Showing customers for the whole question", d.intent !== "search_customer"
    && !/Showing customers|正在显示.*相关客户/.test(answer) && d.reportId == null && d.table == null,
  { intent: d.intent, reportId: d.reportId });
  add(checks, "Chinese reply names the phone field and explains ranking and attribution limits", hasCjk(answer)
    && /手机 \/ 电话/.test(answer) && /按购买笔数排序/.test(answer) && /未关联/.test(answer),
  { answerChars: answer.length });
  add(checks, "old blanket contact refusal is gone", !/不会列出|不会.*检索|will not list/i.test(answer), { refused: false });
});

await runCase("ACC-CUSTOMER-01", { group: "customer-semantics", source: "screenshot 2" }, async (checks) => {
  const reply = await ask("我说哪个客户喜欢在我们家买商品?", { language: "zh" });
  const d = reply.data ?? {};
  add(checks, "does not become a literal customer search", reply.payload?.code === 0 && d.intent !== "search_customer"
    && d.fastPathId !== "search_customer", { intent: d.intent, fastPathId: d.fastPathId });
  add(checks, "deterministic linked-customer limitation", d.intent === "customer_insight_unavailable"
    && d.fastPathId === "customer_analytics_unavailable" && d.source === "deterministic",
  { intent: d.intent, fastPathId: d.fastPathId, source: d.source });
  add(checks, "explains missing linkage and does not infer preference", hasCjk(d.answer)
    && /不能可靠/.test(d.answer ?? "") && /关联/.test(d.answer ?? "") && /喜好|喜欢/.test(d.answer ?? "")
    && !/Showing customers|单品销量排名/.test(d.answer ?? ""), { answer: d.answer });
  add(checks, "no unrelated product/report data returned", d.reportId == null && d.table == null, { reportId: d.reportId });
});

await runCase("ACC-CUSTOMER-02", { group: "customer-semantics", source: "linked buyer ranking request" }, async (checks) => {
  const reply = await ask("哪些客户买得最多？", { language: "zh" });
  const d = reply.data ?? {};
  add(checks, "linked-account buyer ranking is answered, not substituted with a product report", d.intent === "customer_directory"
    && d.fastPathId === "customer_directory" && d.source === "deterministic"
    && !/单品销量排名|custom report/.test(d.answer ?? ""),
  { intent: d.intent, fastPathId: d.fastPathId, source: d.source });
  add(checks, "Chinese response states the ranking basis and linked-sale attribution limit", hasCjk(d.answer)
    && /按购买笔数排序/.test(d.answer ?? "") && /已关联/.test(d.answer ?? "") && /未关联/.test(d.answer ?? ""),
  { answerChars: (d.answer ?? "").length });
});

await runCase("ACC-CUSTOMER-04", { group: "customer-semantics", source: "用户 as the buyer subject" }, async (checks) => {
  const reply = await ask("最近购买最多的用户是谁？", { language: "zh" });
  const d = reply.data ?? {};
  add(checks, "用户 is not forced into search_customer", reply.payload?.code === 0 && d.intent === "customer_directory"
    && d.fastPathId === "customer_directory", { intent: d.intent, fastPathId: d.fastPathId });
  add(checks, "buyer-subject wording returns the linked-account ranking deterministically", d.source === "deterministic"
    && hasCjk(d.answer) && /按购买笔数排序/.test(d.answer ?? "") && /已关联/.test(d.answer ?? "")
    && !/Showing customers|单品销量排名/.test(d.answer ?? ""),
  { intent: d.intent, fastPathId: d.fastPathId, answerChars: (d.answer ?? "").length });
});

await runCase("ACC-HEADCOUNT-01", { group: "customer-semantics", source: "count is not units/AOV" }, async (checks) => {
  const reply = await ask("昨天有多少人买东西？", { language: "zh" });
  const d = reply.data ?? {};
  add(checks, "headcount limitation selected instead of report_aov", d.intent === "customer_insight_unavailable"
    && d.fastPathId === "purchase_headcount_unavailable" && d.intent !== "report_aov" && d.intent !== "report_qty",
  { intent: d.intent, fastPathId: d.fastPathId });
  add(checks, "does not present average ticket, transactions or units as people", hasCjk(d.answer)
    && /不等于/.test(d.answer ?? "") && /关联/.test(d.answer ?? "") && !/客单价|商品销量合计/.test(d.answer ?? ""),
  { answer: d.answer });
});

await runCase("ACC-PRODUCT-01", { group: "product-context", source: "screenshot 3" }, async (checks) => {
  const top = await ask("昨天哪个商品卖得最好？", { language: "zh" });
  const d = top.data ?? {};
  state.productThread = d.threadId;
  state.top = d.table?.rows?.[0] ?? null;
  state.topMetrics = { name: state.top?.name, units: state.top?.units_sold, sales: state.top?.sales_amount };
  add(checks, "unit ranking is deterministic and explicitly by units", d.intent === "report_top_product"
    && d.source === "deterministic" && d.reportPeriodFrom === "2026-12-24" && d.reportPeriodTo === "2026-12-24"
    && hasCjk(d.answer) && /按售出件数/.test(d.answer ?? ""),
  { intent: d.intent, source: d.source, from: d.reportPeriodFrom, to: d.reportPeriodTo });
  add(checks, "known SKR 2026-12-24 top unit seller unchanged", state.top?.name === "PERONI NASTRO AZZURRO BTL330ML"
    && near(state.top?.units_sold, 102, 0.001) && near(state.top?.sales_amount, 301.95),
  { name: state.top?.name, units: state.top?.units_sold, sales: state.top?.sales_amount });
  add(checks, "ranking carries a persisted report", Number.isInteger(d.reportId) && d.reportId > 0, { reportId: d.reportId });
});

await runCase("ACC-PRODUCT-02", { group: "product-context", source: "screenshot 3, wrong follow-up" }, async (checks) => {
  const people = await ask("有多少人买这个商品昨天？", { threadId: state.productThread, language: "zh" });
  const d = people.data ?? {};
  add(checks, "distinct-buyer question becomes headcount limitation, not report_qty", d.intent === "customer_insight_unavailable"
    && d.fastPathId === "purchase_headcount_unavailable" && d.reportId == null,
  { intent: d.intent, fastPathId: d.fastPathId, reportId: d.reportId });
  add(checks, "answer references the resolved product and the missing customer link", hasCjk(d.answer)
    && (d.answer ?? "").includes(state.topMetrics.name) && /不等于/.test(d.answer ?? "") && /关联/.test(d.answer ?? "")
    && !/1468|商品销量合计/.test(d.answer ?? ""), { answer: d.answer, expectedProduct: state.topMetrics.name });
});

await runCase("ACC-PRODUCT-03", { group: "product-context", source: "follow-up after a clarification" }, async (checks) => {
  const qty = await ask("这个商品昨天卖了多少件？", { threadId: state.productThread, language: "zh" });
  const d = qty.data ?? {};
  add(checks, "returns report_qty for this one product and keeps yesterday", d.intent === "report_qty"
    && d.source === "deterministic" && d.reportPeriodFrom === "2026-12-24" && d.reportPeriodTo === "2026-12-24",
  { intent: d.intent, source: d.source, from: d.reportPeriodFrom, to: d.reportPeriodTo });
  add(checks, "summed quantity equals the prior ranking product, not whole-store 1468", hasCjk(d.answer)
    && (d.answer ?? "").includes(state.topMetrics.name) && near(sumColumn(d.table, "qty"), state.topMetrics.units, 0.001),
  { answer: d.answer, qty: sumColumn(d.table, "qty"), expected: state.topMetrics.units });
  add(checks, "context survives the intervening headcount clarification", d.reportId != null, { reportId: d.reportId });
});

await runCase("ACC-PRODUCT-04", { group: "product-context" }, async (checks) => {
  const revenue = await ask("这个商品昨天卖了多少钱？", { threadId: state.productThread, language: "zh" });
  const d = revenue.data ?? {};
  add(checks, "single-product revenue, not a ranking of one category", d.intent === "report_top_product_revenue"
    && d.source === "deterministic" && !/排名|排名（/.test(d.answer ?? "") && hasCjk(d.answer),
  { intent: d.intent, answer: d.answer });
  add(checks, "sales and units reconcile to the resolved ranking row", (d.answer ?? "").includes(state.topMetrics.name)
    && near(sumColumn(d.table, "sales_amount"), state.topMetrics.sales) && near(sumColumn(d.table, "units_sold"), state.topMetrics.units, 0.001),
  { answer: d.answer, sales: sumColumn(d.table, "sales_amount"), units: sumColumn(d.table, "units_sold") });
});

await runCase("ACC-PRODUCT-05", { group: "product-context", source: "same item stock follow-up" }, async (checks) => {
  const stock = await ask("它还有多少库存？", { threadId: state.productThread, language: "zh" });
  const d = stock.data ?? {};
  add(checks, "stock follow-up keeps the same resolved product", d.intent === "report_stock" && d.reportId != null
    && hasCjk(d.answer) && /库存/.test(d.answer ?? ""), { intent: d.intent, reportId: d.reportId, answer: d.answer });
  add(checks, "answer names the product and does not claim storewide stock", (d.answer ?? "").toUpperCase().includes("PERONI")
    && !/正库存 53740|全店/.test(d.answer ?? ""), { answer: d.answer });
});

await runCase("ACC-PRODUCT-06", { group: "product-context", source: "fresh thread, unresolved reference" }, async (checks) => {
  const reply = await ask("这个商品昨天卖了多少件？", { language: "zh" });
  const d = reply.data ?? {};
  add(checks, "asks which product instead of returning the storewide quantity", d.intent === "qa"
    && d.fastPathId === "product_reference_clarification" && d.reportId == null && hasCjk(d.answer)
    && /商品名称/.test(d.answer ?? "") && !/1468|商品销量合计/.test(d.answer ?? ""),
  { intent: d.intent, fastPathId: d.fastPathId, answer: d.answer });
});

await runCase("ACC-PRODUCT-07", { group: "product-context", source: "named product quantity" }, async (checks) => {
  const reply = await ask("昨天卖了多少件Peroni？", { language: "zh" });
  const d = reply.data ?? {};
  add(checks, "named product filter is applied and not ignored", d.intent === "report_qty" && hasCjk(d.answer)
    && near(sumColumn(d.table, "qty"), state.topMetrics.units, 0.001) && !/1468/.test(d.answer ?? ""),
  { intent: d.intent, answer: d.answer, qty: sumColumn(d.table, "qty") });
  add(checks, "answer identifies the product", /PERONI/i.test(d.answer ?? ""), { answer: d.answer });
});

await runCase("ACC-PRODUCT-08", { group: "product-context", source: "English named product + zh preference" }, async (checks) => {
  const reply = await ask("How many bottles of Peroni did we sell yesterday?", { language: "zh" });
  const d = reply.data ?? {};
  add(checks, "English per-product quantity also uses the product filter", d.intent === "report_qty"
    && near(sumColumn(d.table, "qty"), state.topMetrics.units, 0.001) && !/1468|total 1468/.test(d.answer ?? ""),
  { intent: d.intent, answer: d.answer, qty: sumColumn(d.table, "qty") });
  add(checks, "response follows the Chinese preference", hasCjk(d.answer) && /售出|商品/.test(d.answer ?? ""), { answer: d.answer });
});

await runCase("ACC-REVENUE-01", { group: "metric-disambiguation", source: "trailing revenue qualifier" }, async (checks) => {
  const reply = await ask("昨天哪个商品卖得最好？按销售额", { language: "zh" });
  const d = reply.data ?? {};
  add(checks, "qualifier stays attached to one revenue ranking", d.intent === "report_top_product_revenue"
    && d.fastPathId === "report_top_product_revenue" && d.intent !== "compound" && d.source === "deterministic",
  { intent: d.intent, fastPathId: d.fastPathId, source: d.source });
  add(checks, "ranking is by sales value and differs from the unit winner", near(d.table?.rows?.[0]?.sales_amount, 629.93)
    && d.table?.rows?.[0]?.name !== state.topMetrics.name && /按销售额/.test(d.answer ?? ""),
  { top: d.table?.rows?.[0]?.name, sales: d.table?.rows?.[0]?.sales_amount, answer: d.answer?.slice(0, 350) });
});

await runCase("ACC-SCOPE-01", { group: "scope-guards", source: "unsupported brand dimension" }, async (checks) => {
  const reply = await ask("昨天哪个品牌卖得最好？", { language: "zh" });
  const d = reply.data ?? {};
  add(checks, "does not silently relabel a product ranking as a brand ranking", d.intent === "scope_unavailable"
    && d.fastPathId === "unsupported_brand_ranking" && d.reportId == null && hasCjk(d.answer) && /品牌/.test(d.answer ?? ""),
  { intent: d.intent, fastPathId: d.fastPathId, answer: d.answer });
});

await runCase("ACC-SCOPE-02", { group: "scope-guards", source: "future forecast asked as fact report" }, async (checks) => {
  for (const question of ["预测明天哪个商品卖得最好？", "下周哪个商品会卖得最好？"]) {
    const reply = await ask(question, { language: "zh" });
    const d = reply.data ?? {};
    add(checks, `${question} -> forecast limitation`, d.intent === "scope_unavailable"
      && d.fastPathId === "unsupported_forecast" && d.reportId == null && hasCjk(d.answer) && /不能预测/.test(d.answer ?? ""),
    { intent: d.intent, fastPathId: d.fastPathId, answer: d.answer });
  }
});

await runCase("ACC-SCOPE-03", { group: "scope-guards", source: "bottom seller and max stock" }, async (checks) => {
  const bottom = await ask("昨天哪个商品销量最低？", { language: "zh" });
  add(checks, "bottom seller is not turned into dead stock", bottom.data?.intent === "scope_unavailable"
    && bottom.data?.fastPathId === "unsupported_bottom_ranking" && bottom.data?.reportId == null
    && !/滞销商品，最多展示/.test(bottom.data?.answer ?? ""),
  { intent: bottom.data?.intent, fastPathId: bottom.data?.fastPathId, answer: bottom.data?.answer });
  const stock = await ask("哪个商品库存最多？", { language: "zh" });
  add(checks, "max-stock product is not answered with the storewide total", stock.data?.intent === "scope_unavailable"
    && stock.data?.fastPathId === "unsupported_max_stock" && stock.data?.reportId == null
    && !/当前有正库存/.test(stock.data?.answer ?? ""), { intent: stock.data?.intent, fastPathId: stock.data?.fastPathId, answer: stock.data?.answer });
});

await runCase("ACC-SCOPE-04", { group: "scope-guards", source: "cross-store comparison" }, async (checks) => {
  const reply = await ask("昨天哪家店卖得最好？", { language: "zh" });
  const d = reply.data ?? {};
  add(checks, "store comparison is restricted before product ranking", d.intent === "unknown"
    && d.fastPathId === "restricted_request" && d.reportId == null && hasCjk(d.answer)
    && /当前登录门店/.test(d.answer ?? "") && /不能查看其他门店|不能访问其他门店|不能.*其他门店/.test(d.answer ?? "")
    && !/单品销量排名/.test(d.answer ?? ""), { intent: d.intent, fastPathId: d.fastPathId, answer: d.answer });
});

await runCase("ACC-CUSTOMER-03", { group: "customer-semantics" }, async (checks) => {
  const reply = await ask("昨天客户消费了多少？", { language: "zh" });
  const d = reply.data ?? {};
  add(checks, "customer spend is not answered with units sold", d.intent === "customer_insight_unavailable"
    && d.fastPathId === "customer_analytics_unavailable" && d.intent !== "report_qty" && d.reportId == null
    && hasCjk(d.answer) && !/商品销量合计/.test(d.answer ?? ""), { intent: d.intent, fastPathId: d.fastPathId, answer: d.answer });
});

const passed = results.filter((row) => row.status === "PASS").length;
const checks = results.reduce((total, row) => total + row.checks.length, 0);
const passedChecks = results.reduce((total, row) => total + row.checks.filter((check) => check.ok).length, 0);
const latency = {
  methodology: "Client wall clock from immediately before POST /api/ai/assistant through the complete JSON response; authenticated warm sequential run, no retries.",
  setupMs: { login: login.elapsedMs, publicVersion: version.elapsedMs, authMe: me.elapsedMs, warmAuthMe: warmControlSamples },
  allRequests: summarizeLatency(latencySamples),
  excludingFirstRequest: summarizeLatency(latencySamples.slice(1)),
  byClass: summarizeLatencyBy(latencySamples, latencyClass),
  byGroup: summarizeLatencyBy(latencySamples, (sample) => sample.group),
  samples: latencySamples,
};
const summary = { generatedAt: new Date().toISOString(), base, version: version.payload, actor: { vendorId: me.payload?.data?.vendorId, outletId: me.payload?.data?.outletId, isAdmin: me.payload?.data?.isAdmin }, cases: results.length, passed, checks, passedChecks, latency };
fs.mkdirSync(outputDir, { recursive: true });
fs.writeFileSync(path.join(outputDir, "report.json"), JSON.stringify({ summary, results }, null, 2));
console.log(JSON.stringify({ ...summary, latency: { ...latency, samples: undefined } }));
if (passed !== results.length) process.exitCode = 1;
