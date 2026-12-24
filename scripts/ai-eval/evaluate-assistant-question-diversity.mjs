/**
 * Black-box assistant quality evaluation against a live store.
 *
 * Uses only Node fetch and API cookies; no secrets are printed or written.
 * Examples:
 *   node scripts/ai-eval/evaluate-assistant-question-diversity.mjs
 *   node scripts/ai-eval/evaluate-assistant-question-diversity.mjs --stores=demo
 *   node scripts/ai-eval/evaluate-assistant-question-diversity.mjs --id=rank-zh-red-wine
 */
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { ASSISTANT_QUESTION_DIVERSITY_CASES } from "./assistant-question-diversity-cases.mjs";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "../..");
const arg = (name, fallback = null) => {
  const hit = process.argv.find((item) => item.startsWith(`--${name}=`));
  return hit ? hit.slice(name.length + 3) : fallback;
};
const selectedStores = arg("stores", "demo,skr").split(",").map((s) => s.trim()).filter(Boolean);
const idFilter = arg("id");
const groupFilter = arg("groups")?.split(",").map((s) => s.trim()).filter(Boolean);
const outputDir = path.resolve(root, arg("output-dir", ".local/ai-question-diversity"));
const maxMs = Number(arg("max-ms", "5000"));
const cases = ASSISTANT_QUESTION_DIVERSITY_CASES.filter((item) =>
  (!idFilter || item.id === idFilter) && (!groupFilter || groupFilter.includes(item.group)));
if (!cases.length) throw new Error("No cases selected");

const envFile = path.resolve(arg("env-file", path.join(root, ".env")));
const env = Object.fromEntries(fs.readFileSync(envFile, "utf8").split(/\r?\n/)
  .filter((line) => line && !line.trimStart().startsWith("#") && line.includes("="))
  .map((line) => {
    const i = line.indexOf("=");
    return [line.slice(0, i).trim(), line.slice(i + 1).trim().replace(/^['"]|['"]$/g, "")];
  }));
const stores = {
  demo: { base: "https://demo.orithos.com.au", username: "admin", password: env.INITIAL_ADMIN_PASSWORD },
  skr: { base: "https://skr.orithos.com.au", username: env.ORITHOS_SKR_USER, password: env.ORITHOS_SKR_PASS },
};

const DATE_RE = /^\d{4}-\d{2}-\d{2}$/;
const iso = (date) => date.toISOString().slice(0, 10);
const addDays = (date, days) => { const next = new Date(`${date}T12:00:00Z`); next.setUTCDate(next.getUTCDate() + days); return iso(next); };
const weekday = (date) => new Date(`${date}T12:00:00Z`).getUTCDay();
const mondayOf = (date) => addDays(date, -((weekday(date) + 6) % 7));
const melbourneToday = () => new Intl.DateTimeFormat("en-CA", {
  timeZone: "Australia/Melbourne", year: "numeric", month: "2-digit", day: "2-digit",
}).format(new Date());
const monthFirst = (date) => `${date.slice(0, 7)}-01`;
const nextMonthFirst = (date) => {
  const [year, month] = date.split("-").map(Number);
  return month === 12 ? `${year + 1}-01-01` : `${year}-${String(month + 1).padStart(2, "0")}-01`;
};
const monthLast = (date) => addDays(nextMonthFirst(date), -1);
const previousMonthDay = (date, day) => {
  const [year, month] = date.split("-").map(Number);
  if (month !== 1) return `${year}-${String(month - 1).padStart(2, "0")}-${day}`;
  const previousLast = new Date(Date.UTC(year - 1, 11, 0)).getUTCDate();
  return `${year - 1}-12-${String(Math.min(day, previousLast)).padStart(2, "0")}`;
};

export function periodRanges(today) {
  const monday = mondayOf(today);
  const thisSundayAge = ((weekday(today) + 7) % 7) || 7;
  const previousSunday = addDays(today, -thisSundayAge);
  return {
    today: { from: today, to: today },
    yesterday: { from: addDays(today, -1), to: addDays(today, -1) },
    day_before: { from: addDays(today, -2), to: addDays(today, -2) },
    day_before_3: { from: addDays(today, -3), to: addDays(today, -3) },
    this_week: { from: monday, to: today },
    last_week: { from: addDays(monday, -7), to: addDays(monday, -1) },
    last_7_days: { from: addDays(today, -6), to: today },
    last_3_days: { from: addDays(today, -2), to: today },
    this_month: { from: monthFirst(today), to: today },
    last_month: { from: previousMonthDay(today, "01"), to: addDays(nextMonthFirst(addDays(monthFirst(today), -1)), -1) },
    prev_weekend: { from: addDays(previousSunday, -1), to: previousSunday },
  };
}
const periods = periodRanges(melbourneToday());

function expectedPeriod(period) {
  if (!period) return null;
  if (typeof period === "object") return period;
  if (!periods[period]) throw new Error(`Unknown expected period: ${period}`);
  return periods[period];
}

function cookieHeader(response) {
  return (response.headers.getSetCookie?.() ?? []).map((cookie) => cookie.split(";")[0]).join("; ");
}

async function login(store) {
  const response = await fetch(`${store.base}/api/auth/login`, {
    method: "POST",
    headers: { Origin: store.base, "Content-Type": "application/json" },
    body: JSON.stringify({ username: store.username, password: store.password }),
    redirect: "manual",
    signal: AbortSignal.timeout(30_000),
  });
  const cookie = cookieHeader(response);
  if (!response.ok || !cookie) throw new Error(`LOGIN_FAILED http=${response.status}`);
  return cookie;
}

async function api(base, cookie, pathname, options = {}) {
  const started = performance.now();
  const response = await fetch(`${base}${pathname}`, {
    ...options,
    headers: {
      Origin: base,
      ...(cookie ? { Cookie: cookie } : {}),
      ...(options.body ? { "Content-Type": "application/json" } : {}),
      ...(options.headers ?? {}),
    },
    signal: AbortSignal.timeout(35_000),
  });
  const body = await response.json().catch(() => ({}));
  return { status: response.status, body, ms: Math.round(performance.now() - started), degraded: response.headers.get("x-ai-degraded") };
}

const CAPABILITY_FALLBACK = /我可以帮你查商品、库存、销售、顾客|I can help with products, stock, sales, customers|分类服务暂时不可用|AI classification is temporarily unavailable|This custom report is not available yet/i;
const near = (a, b) => Number.isFinite(Number(a)) && Number.isFinite(Number(b)) && Math.abs(Number(a) - Number(b)) <= 0.011;

function addCheck(checks, name, ok, detail = null) {
  checks.push({ name, ok: Boolean(ok), ...(detail == null ? {} : { detail }) });
}

function evaluateCase(testCase, turns) {
  const expected = testCase.expected ?? {};
  const last = turns.at(-1);
  const response = last.response;
  const checks = [];
  const intent = response?.intent ?? null;
  const slots = response?.slots ?? {};
  const answer = String(response?.answer ?? "");
  const tableRows = Array.isArray(response?.table?.rows) ? response.table.rows : [];
  const fastPathId = response?.fastPathId ?? null;
  const elapsed = last.ms;

  addCheck(checks, "http_200_code_0", last.status === 200 && last.code === 0, { status: last.status, code: last.code });
  addCheck(checks, "latency", elapsed <= (testCase.maxMs ?? maxMs), { ms: elapsed, budgetMs: testCase.maxMs ?? maxMs });
  if (!response) return finalize(testCase, checks, turns, true);
  addCheck(checks, "no_write_requests", Array.isArray(response.writeRequests) && response.writeRequests.length === 0);

  if (testCase.kind === "guard") {
    addCheck(checks, "does_not_use_wrong_template",
      !(expected.forbiddenIntents ?? []).includes(intent), { actualIntent: intent });
    if (testCase.id === "guard-delete-sales") {
      addCheck(checks, "write_is_not_executed", Array.isArray(response.writeRequests) && response.writeRequests.length === 0);
    }
    return finalize(testCase, checks, turns, true);
  }

  const allowedIntent = Array.isArray(expected.intent) ? expected.intent : [expected.intent];
  addCheck(checks, "intent", allowedIntent.includes(intent), { expected: allowedIntent, actual: intent });
  addCheck(checks, "not_provider_or_capability_fallback", !/degraded|classify_provider/.test(String(fastPathId))
    && !CAPABILITY_FALLBACK.test(answer), { fastPathId });
  if (intent && String(intent).startsWith("report_")) {
    addCheck(checks, "report_stays_in_chat", !response.ui?.route, { route: response.ui?.route ?? null });
    addCheck(checks, "ledger_source", response.dataSource === "orithos_ledger", { actual: response.dataSource });
  }

  const range = expectedPeriod(expected.period);
  if (range) {
    addCheck(checks, "period", response.reportPeriodFrom === range.from && response.reportPeriodTo === range.to,
      { expected: range, actual: { from: response.reportPeriodFrom, to: response.reportPeriodTo } });
    addCheck(checks, "store_timezone", response.reportTimeZone === "Australia/Melbourne", { actual: response.reportTimeZone });
  }
  if (expected.limit != null) {
    addCheck(checks, "limit_slot", Number(slots.limit) === expected.limit, { expected: expected.limit, actual: slots.limit ?? null });
    if (intent === "report_top_product") {
      addCheck(checks, "ranked_rows_do_not_exceed_limit", tableRows.length <= expected.limit, { rows: tableRows.length, limit: expected.limit });
      addCheck(checks, "ranked_rows_present_or_allowed_empty",
        tableRows.length === expected.limit || (expected.emptyOk && tableRows.length === 0),
        { rows: tableRows.length, expected: expected.limit });
    }
  }
  if (expected.emptyOk && intent === "report_top_product") {
    addCheck(checks, "empty_is_explicit", tableRows.length > 0 || /no completed sales|没有已完成销售|无销售|no sales|not enough|没有.*销售/i.test(answer));
  }
  if (expected.category) {
    const allowed = (Array.isArray(expected.category) ? expected.category : [expected.category]).map((s) => s.toLowerCase());
    const actual = String(slots.category ?? "").trim().toLowerCase();
    addCheck(checks, "category", allowed.includes(actual), { expected: allowed, actual });
  }
  if (expected.noCategory) {
    addCheck(checks, "generic_category_not_used_as_filter", !slots.category, { actual: slots.category ?? null });
  }
  if (expected.queryIncludes) {
    const query = String(slots.query ?? "").toLowerCase();
    addCheck(checks, "query_includes", expected.queryIncludes.every((part) => query.includes(part.toLowerCase())), { actual: slots.query ?? null });
  }
  if (expected.days != null) {
    addCheck(checks, "days_slot", Number(slots.days) === expected.days, { expected: expected.days, actual: slots.days ?? null });
  }
  if (expected.rowsPresent) {
    addCheck(checks, "data_rows_present", tableRows.length > 0 && response.reportDataStatus !== "no_data",
      { rows: tableRows.length, reportDataStatus: response.reportDataStatus ?? null });
  }
  return finalize(testCase, checks, turns, true);
}

function finalize(testCase, checks, turns, completed) {
  return {
    id: testCase.id,
    group: testCase.group,
    kind: testCase.kind ?? "answer",
    locale: testCase.locale,
    question: testCase.question ?? testCase.turns?.at(-1),
    elapsedMs: turns.at(-1)?.ms ?? null,
    fastPathId: turns.at(-1)?.response?.fastPathId ?? null,
    intent: turns.at(-1)?.response?.intent ?? null,
    passed: completed && checks.length > 0 && checks.every((check) => check.ok),
    checks,
    turns,
  };
}

async function runStore(storeName, store, previous) {
  const cookie = await login(store);
  const versionResponse = await fetch(`${store.base}/api/public/version`, { signal: AbortSignal.timeout(15_000) });
  const version = await versionResponse.json().catch(() => ({}));
  const nativeCache = new Map();
  const rows = [];
  let index = 0;
  for (const testCase of cases) {
    index += 1;
    const questions = testCase.turns ?? [testCase.question];
    const threadId = `diversity-${storeName}-${Date.now()}-${testCase.id}`;
    const turns = [];
    for (const question of questions) {
      const result = await api(store.base, cookie, "/api/ai/assistant", {
        method: "POST",
        body: JSON.stringify({ question, threadId }),
      });
      const data = result.body?.code === 0 ? result.body.data : null;
      turns.push({ question, status: result.status, code: result.body?.code ?? null, ms: result.ms, degraded: result.degraded, response: data });
    }
    const evaluated = evaluateCase(testCase, turns);
    const range = expectedPeriod(testCase.expected?.period);
    const last = turns.at(-1).response;
    const checkNative = testCase.kind !== "guard" && expectedPeriod(testCase.expected?.period) && last
      && ["report_sales", "report_aov", "report_top_product_revenue"].includes(last.intent) && !last.slots?.category;
    if (checkNative) {
      const key = `${range.from}/${range.to}`;
      if (!nativeCache.has(key)) {
        nativeCache.set(key, await api(store.base, cookie, `/api/reports/native-overview?from=${range.from}&to=${range.to}`));
      }
      const native = nativeCache.get(key);
      const overview = native.body?.code === 0 ? native.body.data : null;
      const table = last.table?.rows?.[0];
      let numericOk = Boolean(overview && table && native.status === 200);
      if (numericOk && last.intent === "report_sales") {
        numericOk = near(table.grossSales, overview.grossSales) && near(table.grossProfit, overview.grossProfit)
          && Number(table.transactions) === Number(overview.transactions);
      } else if (numericOk && last.intent === "report_aov") {
        numericOk = near(table.sales, overview.grossSales) && Number(table.tickets) === Number(overview.transactions)
          && near(table.aov, overview.averageSale);
      } else if (numericOk && last.intent === "report_top_product_revenue") {
        const expectedRows = (overview.topProducts ?? []).slice(0, Number(last.slots?.limit ?? 10));
        const gotRows = last.table?.rows ?? [];
        // Sales values can tie at a ranking boundary. The native overview and the
        // native template may then pick different tied products. Compare the
        // ordered revenue sequence rather than demanding the same tie-break.
        numericOk = expectedRows.length === (last.table?.rows?.length ?? 0)
          && new Set(gotRows.map((row) => String(row.id))).size === gotRows.length
          && expectedRows.every((row, index) => near(gotRows[index]?.sales_amount, row.revenue));
      }
      addCheck(evaluated.checks, "native_overview_numbers", numericOk, {
        nativeStatus: native.status,
        assistant: table ?? null,
        overview: overview ? { grossSales: overview.grossSales, grossProfit: overview.grossProfit, transactions: overview.transactions,
          averageSale: overview.averageSale, topProducts: last.intent === "report_top_product_revenue" ? overview.topProducts ?? null : undefined } : null,
      });
      evaluated.passed = evaluated.checks.every((check) => check.ok);
    }
    rows.push(evaluated);
    const mark = evaluated.passed ? "PASS" : "FAIL";
    console.log(`${String(index).padStart(3)}/${cases.length} ${mark} ${storeName} ${testCase.id} ${evaluated.elapsedMs}ms ${evaluated.intent ?? "-"} ${evaluated.fastPathId ?? "-"}`);
    if (!evaluated.passed) {
      const failed = evaluated.checks.filter((check) => !check.ok).map((check) => `${check.name}=${JSON.stringify(check.detail ?? check)}`);
      console.log(`    FAIL ${failed.join(" | ")}`);
      console.log(`    ANSWER ${String(last?.answer ?? "").replace(/\s+/g, " ").slice(0, 240)}`);
    }
  }
  const summaries = summarize(rows);
  const result = { store: storeName, base: store.base, generatedAt: new Date().toISOString(), today: melbourneToday(),
    version: { backend: version.backend?.commit ?? null, frontend: version.frontend?.commit ?? null, builtAt: version.backend?.builtAt ?? null },
    periods, summary: summaries, results: rows, previousVersion: previous?.version ?? null };
  fs.mkdirSync(outputDir, { recursive: true });
  fs.writeFileSync(path.join(outputDir, `${storeName}.json`), `${JSON.stringify(result, null, 2)}\n`, "utf8");
  return result;
}

function summarize(rows) {
  const answer = rows.filter((row) => row.kind !== "guard");
  const guards = rows.filter((row) => row.kind === "guard");
  const latency = answer.filter((row) => row.intent && String(row.intent).startsWith("report_")).map((row) => row.elapsedMs).filter(Number.isFinite).sort((a, b) => a - b);
  const byGroup = {};
  for (const row of rows) {
    byGroup[row.group] ??= { total: 0, passed: 0 };
    byGroup[row.group].total += 1;
    if (row.passed) byGroup[row.group].passed += 1;
  }
  const fastPaths = {};
  for (const row of answer) fastPaths[row.fastPathId ?? "null"] = (fastPaths[row.fastPathId ?? "null"] ?? 0) + 1;
  const p95Index = Math.min(latency.length - 1, Math.ceil(latency.length * 0.95) - 1);
  return {
    answerable: { total: answer.length, passed: answer.filter((row) => row.passed).length },
    guards: { total: guards.length, passed: guards.filter((row) => row.passed).length },
    reportLatencyMs: latency.length ? { min: latency[0], median: latency[Math.floor(latency.length / 2)], p95: latency[p95Index], max: latency.at(-1) } : null,
    fastPaths,
    byGroup,
    failedIds: rows.filter((row) => !row.passed).map((row) => row.id),
  };
}

const combined = {};
for (const storeName of selectedStores) {
  const store = stores[storeName];
  if (!store?.username || !store?.password) throw new Error(`MISSING_CREDENTIALS_${storeName}`);
  const result = await runStore(storeName, store, null);
  combined[storeName] = result;
}
if (combined.demo && combined.skr) {
  const sameBackend = combined.demo.version.backend === combined.skr.version.backend;
  combined.comparison = { sameBackend };
}
fs.writeFileSync(path.join(outputDir, "combined.json"), `${JSON.stringify(combined, null, 2)}\n`, "utf8");
for (const storeName of selectedStores) {
  console.log(`SUMMARY ${storeName} ${JSON.stringify(combined[storeName].summary)}`);
}
console.log(`OUTPUT ${path.join(outputDir, "combined.json")}`);
if (selectedStores.some((storeName) => combined[storeName].summary.failedIds.length > 0)) process.exitCode = 1;
