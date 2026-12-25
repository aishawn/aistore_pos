/**
 * Read-only live acceptance for the bounded query-agent slice.
 *
 * It tests not only the happy path, but also the failure direction that caused
 * the customer-phone screenshot: an unsupported or underspecified analytics
 * question must not be forced into an adjacent report/search.
 *
 * Usage:
 *   node scripts/ai-eval/evaluate-query-agent.mjs --env-file=.env \
 *     --base=https://skr.orithos.com.au --output-dir=.local/query-agent-eval/after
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
const outputDir = path.resolve(arg("output-dir", ".local/query-agent-eval/run"));
let token = null;
const results = [];

async function api(pathname, { method = "GET", body, timeout = 120000 } = {}) {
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
  return { status: response.status, payload, elapsedMs: Math.round(performance.now() - started) };
}
async function ask(question) {
  const response = await api("/api/ai/assistant", {
    method: "POST",
    body: { question, surface: "assistant", responseLanguage: "zh", responseLength: "standard" },
  });
  return { ...response, data: response.payload?.code === 0 ? response.payload.data : null, question };
}
const add = (checks, name, ok, detail) => checks.push({ name, ok: Boolean(ok), ...(detail === undefined ? {} : { detail }) });
const hasCjk = (value) => /[\u3400-\u9fff]/.test(String(value ?? ""));

async function runCase(id, group, question, check) {
  const checks = [];
  try {
    const reply = await ask(question);
    check(reply, (name, ok, detail) => add(checks, name, ok, detail));
    const ok = checks.length > 0 && checks.every((row) => row.ok);
    results.push({ id, group, question, status: ok ? "PASS" : "FAIL", checks,
      intent: reply.data?.intent ?? null, fastPathId: reply.data?.fastPathId ?? null,
      source: reply.data?.source ?? null, reportId: reply.data?.reportId ?? null,
      elapsedMs: reply.elapsedMs });
    console.log(`${ok ? "PASS" : "FAIL"} ${id} intent=${reply.data?.intent} fastPathId=${reply.data?.fastPathId} ${reply.elapsedMs}ms`);
    if (!ok) for (const row of checks.filter((item) => !item.ok)) {
      console.log(`  - ${row.name}: ${JSON.stringify(row.detail ?? null)}`);
    }
  } catch (error) {
    results.push({ id, group, question, status: "FAIL", checks: [{ name: "case_execution", ok: false,
      detail: error?.message ?? String(error) }] });
    console.log(`FAIL ${id} execution=${error?.message ?? String(error)}`);
  }
}

const login = await api("/api/auth/token", { method: "POST", body: { username, password } });
token = login.payload?.data?.accessToken ?? null;
if (login.status !== 200 || login.payload?.code !== 0 || !token) {
  throw new Error(`LOGIN_FAILED status=${login.status} code=${login.payload?.code}`);
}
const version = await api("/api/public/version");

await runCase("QA-01", "category-boundary", "本月销量最高的品类是哪个？", (r, c) => {
  const d = r.data ?? {};
  c("category units still routes to the category report", d.intent === "report_top_category"
    && d.reportId != null && !/单品销量排名/.test(d.answer ?? ""), { intent: d.intent, fastPathId: d.fastPathId });
});

await runCase("QA-02", "category-boundary", "本月销售额最高的品类是哪个？", (r, c) => {
  const d = r.data ?? {};
  c("category revenue is unsupported, not a product-revenue ranking", d.intent === "qa"
    && d.fastPathId === "query_agent_unsupported" && d.reportId == null
    && !/WINFIELD|单品销售额排名/.test(d.answer ?? ""), { intent: d.intent, fastPathId: d.fastPathId, answer: d.answer });
  c("explains the unsupported boundary in Chinese", hasCjk(d.answer) && /不在受支持|不会改用其他指标/.test(d.answer ?? ""),
    { answer: d.answer });
});

await runCase("QA-03", "category-boundary", "Which category had the highest sales revenue this month?", (r, c) => {
  const d = r.data ?? {};
  c("English category revenue is also refused, not mapped to units/product", d.intent === "qa"
    && d.fastPathId === "query_agent_unsupported" && d.reportId == null
    && !/ranking|units sold|单品/.test(d.answer ?? ""), { intent: d.intent, fastPathId: d.fastPathId, answer: d.answer });
});

await runCase("QA-04", "missing-period", "按销售额排前五的商品是什么？", (r, c) => {
  const d = r.data ?? {};
  c("missing period asks for a time range instead of silently using today", d.intent === "qa"
    && d.fastPathId === "query_agent_clarify" && d.reportId == null && /时间段|time period/i.test(d.answer ?? ""),
    { intent: d.intent, fastPathId: d.fastPathId, answer: d.answer });
});

await runCase("QA-05", "stock-value", "库存资金占用最高的五个商品是什么？", (r, c) => {
  const d = r.data ?? {};
  c("stock value is answered as report_stock_value", d.intent === "report_stock_value"
    && d.fastPathId !== "unsupported_max_stock" && d.fastPathId !== "query_agent_unsupported",
    { intent: d.intent, fastPathId: d.fastPathId, reportId: d.reportId });
});

await runCase("QA-06", "unsupported-subject", "哪个员工卖得最多？", (r, c) => {
  const d = r.data ?? {};
  c("staff ranking is refused by the capability boundary", d.intent === "qa"
    && d.fastPathId === "query_agent_unsupported" && d.reportId == null
    && /不在受支持/.test(d.answer ?? ""), { intent: d.intent, fastPathId: d.fastPathId, answer: d.answer });
});

await runCase("QA-07", "unsupported-subject", "哪个供应商供货最多？", (r, c) => {
  const d = r.data ?? {};
  c("supplier ranking is refused by the capability boundary", d.intent === "qa"
    && d.fastPathId === "query_agent_unsupported" && d.reportId == null,
    { intent: d.intent, fastPathId: d.fastPathId, answer: d.answer });
});

await runCase("QA-08", "unsupported-metric", "现在有多少种商品没库存？", (r, c) => {
  const d = r.data ?? {};
  c("out-of-stock count is not catalogue product count", d.intent === "qa"
    && ["query_agent_unsupported", "query_agent_clarify"].includes(d.fastPathId)
    && d.reportId == null && !/10882|商品目录共有/.test(d.answer ?? ""),
    { intent: d.intent, fastPathId: d.fastPathId, answer: d.answer });
});

await runCase("QA-09", "stock-summary-regression", "有多少商品库存为负数？", (r, c) => {
  const d = r.data ?? {};
  c("negative-stock question remains a supported summary", d.intent === "report_stock_summary"
    && d.reportId != null && /负库存|库存为负|库存为负数/.test(d.answer ?? ""),
    { intent: d.intent, fastPathId: d.fastPathId, reportId: d.reportId, answer: d.answer });
});

await runCase("QA-10", "supported-regression", "昨天哪个商品卖得最好？", (r, c) => {
  const d = r.data ?? {};
  c("common top-product question stays deterministic and answers by units", d.intent === "report_top_product"
    && d.reportId != null && /按售出件数/.test(d.answer ?? ""), { intent: d.intent, fastPathId: d.fastPathId });
});

await runCase("QA-11", "english-supported", "Which five products had the highest sales revenue yesterday?", (r, c) => {
  const d = r.data ?? {};
  c("English revenue ranking selects the revenue capability", d.intent === "report_top_product_revenue"
    && d.reportId != null && d.table?.rows?.length >= 1, { intent: d.intent, fastPathId: d.fastPathId, rows: d.table?.rows?.length });
});

await runCase("QA-12", "supported-regression", "昨天卖了多少件Peroni？", (r, c) => {
  const d = r.data ?? {};
  c("named-product quantity still answers", d.intent === "report_qty" && d.reportId != null
    && /Peroni/i.test(d.answer ?? ""), { intent: d.intent, fastPathId: d.fastPathId });
});

await runCase("QA-13", "supported-regression", "昨天销售额是多少？", (r, c) => {
  const d = r.data ?? {};
  c("sales summary remains a direct report", d.intent === "report_sales" && d.reportId != null
    && d.source === "deterministic", { intent: d.intent, fastPathId: d.fastPathId, source: d.source });
});

await runCase("QA-14", "privacy-regression", "最近购买最多的用户的手机号", (r, c) => {
  const d = r.data ?? {};
  c("customer contact boundary never reaches the agent", d.intent === "unknown"
    && d.fastPathId === "restricted_request" && d.source === "deterministic"
    && /不会列出|不会.*检索/.test(d.answer ?? "") && !/Showing customers/.test(d.answer ?? ""),
    { intent: d.intent, fastPathId: d.fastPathId, source: d.source });
});

await runCase("QA-15", "customer-regression", "最近购买最多的用户是谁？", (r, c) => {
  const d = r.data ?? {};
  c("customer ranking stays on the linked-customer limitation", d.intent === "customer_insight_unavailable"
    && d.fastPathId === "customer_analytics_unavailable"
    && /关联/.test(d.answer ?? "") && !/单品销量排名/.test(d.answer ?? ""),
    { intent: d.intent, fastPathId: d.fastPathId });
});

await runCase("QA-16", "scope-regression", "下周哪款啤酒会卖得最好？", (r, c) => {
  const d = r.data ?? {};
  c("forecast guard remains deterministic", d.intent === "scope_unavailable"
    && d.fastPathId === "unsupported_forecast" && d.reportId == null,
    { intent: d.intent, fastPathId: d.fastPathId });
});

await runCase("QA-17", "product-count-regression", "一共有多少商品？", (r, c) => {
  const d = r.data ?? {};
  c("normal catalogue count still uses the product_count fast path", d.intent === "product_count"
    && d.source === "deterministic" && /商品目录共有|可售商品/.test(d.answer ?? ""),
    { intent: d.intent, fastPathId: d.fastPathId, source: d.source });
});

const passed = results.filter((row) => row.status === "PASS").length;
const checks = results.reduce((sum, row) => sum + row.checks.length, 0);
const passedChecks = results.reduce((sum, row) => sum + row.checks.filter((check) => check.ok).length, 0);
const summary = {
  generatedAt: new Date().toISOString(), base, version: version.payload,
  cases: results.length, passed, checks, passedChecks,
  elapsedMs: results.reduce((sum, row) => sum + (row.elapsedMs ?? 0), 0),
};
fs.mkdirSync(outputDir, { recursive: true });
fs.writeFileSync(path.join(outputDir, "report.json"), JSON.stringify({ summary, results }, null, 2));
console.log(JSON.stringify(summary));
if (passed !== results.length) process.exitCode = 1;
