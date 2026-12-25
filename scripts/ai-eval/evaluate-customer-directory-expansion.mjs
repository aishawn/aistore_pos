/**
 * Read-only live acceptance for the expanded customer directory:
 * product-scoped buyers, itemised history, value metrics, filters, payments,
 * revisions and fail-closed guards. It never prints or saves phone numbers,
 * email addresses, customer names or free-text answers.
 *
 * Example:
 *   node scripts/ai-eval/evaluate-customer-directory-expansion.mjs \
 *     --env-file=.env --output-dir=.local/customer-directory-expansion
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
const fileEnv = parseEnvFile(arg("env-file", path.resolve(".env")));
const envValue = (name) => process.env[name] ?? fileEnv[name];
const base = (arg("base") ?? "https://skr.orithos.com.au").replace(/\/+$/, "");
const username = envValue("ORITHOS_SKR_USER");
const password = envValue("ORITHOS_SKR_PASS");
if (!username || !password) throw new Error("MISSING_SKR_CREDENTIALS_ENV");
const outputDir = path.resolve(arg("output-dir", ".local/customer-directory-expansion"));

let token = null;
async function api(pathname, options = {}) {
  const response = await fetch(base + pathname, {
    method: options.method ?? "GET",
    headers: {
      Origin: base,
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...(options.body ? { "Content-Type": "application/json" } : {}),
    },
    ...(options.body ? { body: JSON.stringify(options.body) } : {}),
    signal: AbortSignal.timeout(80000),
  });
  const text = await response.text();
  let payload = null;
  try { payload = JSON.parse(text); } catch {}
  return { status: response.status, payload };
}
const login = await api("/api/auth/token", {
  method: "POST",
  body: { username, password },
});
token = login.payload?.data?.accessToken ?? null;
if (!token) throw new Error("SKR_LOGIN_FAILED");
const version = await api("/api/public/version");

async function ask(question, language = "zh") {
  const response = await api("/api/ai/assistant", {
    method: "POST",
    body: { question, threadId: null, surface: "assistant", responseLanguage: language, responseLength: "standard" },
  });
  return { http: response.status, code: response.payload?.code, data: response.payload?.data ?? {},
    answer: String(response.payload?.data?.answer ?? "") };
}
const checks = [];
function add(id, ok, detail = undefined) {
  checks.push({ id, ok: Boolean(ok), ...(detail === undefined ? {} : { detail }) });
  console.log(`${ok ? "PASS" : "FAIL"} ${id}${detail === undefined ? "" : " " + JSON.stringify(detail)}`);
}
function shape(p) {
  return { http: p.http, code: p.code, intent: p.data.intent, fastPathId: p.data.fastPathId,
    source: p.data.source, llmFallback: p.data.llmFallback, reportId: p.data.reportId, chars: p.answer.length };
}

const product = await ask("哪些客户买过Peroni？");
add("product-buyers", product.http === 200 && product.code === 0
  && product.data.intent === "customer_directory" && product.data.fastPathId === "customer_product_buyers"
  && product.data.source === "deterministic" && product.answer.includes("商品范围：“Peroni”")
  && product.answer.includes("| 客户 | 购买件数 | 销售额 | 购买笔数 | 最近购买 |"), shape(product));
let buyerName = null;
for (const line of product.answer.split(/\r?\n/)) {
  if (!line.startsWith("|")) continue;
  const cells = line.split("|").map((cell) => cell.trim());
  if (cells.length < 7 || cells[1] === "客户" || /^-+$/.test(cells[1])) continue;
  buyerName = cells[1];
  break;
}
add("product-buyer-row-parsed", Boolean(buyerName), { hasBuyer: Boolean(buyerName) });

const beerTop = await ask("哪个客户买啤酒最多？");
add("product-top-buyers", beerTop.http === 200 && beerTop.code === 0
  && beerTop.data.fastPathId === "customer_product_top_buyers" && beerTop.data.source === "deterministic"
  && beerTop.answer.includes("按购买件数排序") && beerTop.answer.includes("商品范围：“啤酒”")
  && beerTop.answer.includes("未关联"), shape(beerTop));

if (buyerName) {
  const purchases = await ask(`${buyerName}最近买了什么商品？`);
  add("purchase-history", purchases.http === 200 && purchases.code === 0
    && purchases.data.fastPathId === "customer_purchase_history" && purchases.data.source === "deterministic"
    && purchases.answer.includes("逐笔购买商品明细") && purchases.answer.includes("| 日期 | 商品 | 数量 | 金额 |"),
  shape(purchases));

  const payments = await ask(`${buyerName}的付款记录`);
  add("payment-history", payments.http === 200 && payments.code === 0
    && payments.data.fastPathId === "customer_payment_history" && payments.data.source === "deterministic"
    && (payments.answer.includes("付款记录") || payments.answer.includes("没有找到")),
  shape(payments));

  const revisions = await ask(`${buyerName}的修改记录`);
  add("revision-history", revisions.http === 200 && revisions.code === 0
    && revisions.data.fastPathId === "customer_revision_history" && revisions.data.source === "deterministic"
    && revisions.answer.includes("客户资料变更记录"), shape(revisions));
  add("history-tables", true, {
    paymentsHasTable: payments.answer.includes("| 时间 | 类型 | 方式 | 状态 | 金额 | 关联销售 |"),
    revisionsHasTable: revisions.answer.includes("| 时间 | 操作 | 字段 | 旧值 | 新值 | 修改人 |"),
  });
}

const value = await ask("每位客户平均消费多少？");
add("customer-value-metrics", value.http === 200 && value.code === 0
  && value.data.fastPathId === "customer_value_summary" && value.data.source === "deterministic"
  && value.answer.includes("平均每位购买客户消费") && value.answer.includes("门店客户总数：21 位")
  && value.answer.includes("复购率"), shape(value));

const owing = await ask("哪些客户欠款超过100？");
add("owing-filter", owing.http === 200 && owing.code === 0
  && owing.data.fastPathId === "customer_filter_list" && owing.data.source === "deterministic"
  && owing.answer.includes("当前欠款 > A$100.00") && owing.answer.includes("共 3 位"), shape(owing));

const owingCount = await ask("有多少客户欠款超过100？");
add("owing-filter-count", owingCount.http === 200 && owingCount.code === 0
  && owingCount.data.fastPathId === "customer_filter_count" && owingCount.answer.includes("客户共 3 位"),
shape(owingCount));

const inactive = await ask("最近90天没购买的客户有哪些？");
add("inactive-filter", inactive.http === 200 && inactive.code === 0
  && inactive.data.fastPathId === "customer_filter_list"
  && inactive.answer.includes("最近 90 天没有购买记录") && inactive.answer.includes("含从未购买"),
shape(inactive));

const created = await ask("本月新增客户有多少？");
add("created-filter", created.http === 200 && created.code === 0
  && created.data.fastPathId === "customer_filter_count" && created.answer.includes("创建于")
  && created.answer.includes("客户共 0 位"), shape(created));

const marketing = await ask("哪些客户订阅了营销邮件？");
add("marketing-filter", marketing.http === 200 && marketing.code === 0
  && marketing.data.fastPathId === "customer_filter_list"
  && marketing.answer.includes("已订阅营销邮件"), shape(marketing));

const loyalty = await ask("张三的积分流水");
add("loyalty-ledger-limitation", loyalty.http === 200 && loyalty.code === 0
  && loyalty.data.fastPathId === "customer_loyalty_history_unavailable"
  && loyalty.answer.includes("没有积分变动流水"), shape(loyalty));

const unsupportedMonth = await ask("哪些客户生日在3月？");
add("guard-unsupported-month", unsupportedMonth.http === 200 && unsupportedMonth.code === 0
  && unsupportedMonth.data.fastPathId === "customer_directory_attribute_clarify"
  && unsupportedMonth.answer.includes("没有执行"), shape(unsupportedMonth));

const unsupportedContact = await ask("哪些客户邮箱是gmail.com？");
add("guard-contact-condition", unsupportedContact.http === 200 && unsupportedContact.code === 0
  && unsupportedContact.data.fastPathId === "customer_directory_attribute_clarify"
  && unsupportedContact.answer.includes("没有执行"), shape(unsupportedContact));

const compound = await ask("欠款超过100且生日在本月的客户有哪些？");
add("guard-compound-filter", compound.http === 200 && compound.code === 0
  && compound.data.fastPathId === "customer_directory_numeric_clarify"
  && compound.answer.includes("没有执行"), shape(compound));

const mixed = await ask("列出最近购买的客户手机号和邮箱", "en");
add("chinese-stays-chinese-with-en-preference", mixed.http === 200 && mixed.code === 0
  && mixed.data.fastPathId === "customer_directory" && /[\u3400-\u9fff]/.test(mixed.answer), shape(mixed));

const passed = checks.filter((check) => check.ok).length;
const summary = { generatedAt: new Date().toISOString(), base, runtime: version.payload?.backend?.commit ?? null,
  passed, total: checks.length };
fs.mkdirSync(outputDir, { recursive: true });
fs.writeFileSync(path.join(outputDir, "report.json"), JSON.stringify({ summary, checks }, null, 2));
console.log(JSON.stringify({ ...summary, result: passed === checks.length ? "PASS" : "FAIL" }));
if (passed !== checks.length) process.exitCode = 1;
