/**
 * Read-only live evaluation for compound (multi-question) assistant turns.
 *
 * Examples:
 *   node scripts/ai-eval/evaluate-assistant-multi-question.mjs --stores=demo,skr \
 *     --env-file=../orithopos-master/.env
 *   node scripts/ai-eval/evaluate-assistant-multi-question.mjs --id=multi-zh-spoken-sales-and-best-seller
 */
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { ASSISTANT_MULTI_QUESTION_CASES } from "./assistant-multi-question-cases.mjs";
import { ASSISTANT_MULTI_QUESTION_EXPANDED_CASES } from "./assistant-multi-question-expanded-cases.mjs";
import { ASSISTANT_MULTI_QUESTION_PERIOD_CASES } from "./assistant-multi-question-period-cases.mjs";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "../..");
const arg = (name, fallback = null) => {
  const hit = process.argv.find((item) => item.startsWith(`--${name}=`));
  return hit ? hit.slice(name.length + 3) : fallback;
};
const selectedStores = arg("stores", "demo,skr").split(",").map((s) => s.trim()).filter(Boolean);
const idFilter = arg("id");
const groupFilter = arg("groups")?.split(",").map((s) => s.trim()).filter(Boolean);
const outputDir = path.resolve(root, arg("output-dir", ".local/ai-multi-question"));
const globalMaxMs = Number(arg("max-ms", "0")) || null;
const suite = arg("suite", "all");
const allCases = suite === "base" ? [...ASSISTANT_MULTI_QUESTION_CASES]
  : suite === "expanded" ? [...ASSISTANT_MULTI_QUESTION_EXPANDED_CASES]
  : suite === "period" ? [...ASSISTANT_MULTI_QUESTION_PERIOD_CASES]
  : [...ASSISTANT_MULTI_QUESTION_CASES, ...ASSISTANT_MULTI_QUESTION_EXPANDED_CASES,
      ...ASSISTANT_MULTI_QUESTION_PERIOD_CASES];
const duplicateIds = allCases.map((item) => item.id).filter((id, index, ids) => ids.indexOf(id) !== index);
if (duplicateIds.length) throw new Error(`Duplicate case ids: ${duplicateIds.join(", ")}`);
const cases = allCases.filter((item) =>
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

const iso = (date) => date.toISOString().slice(0, 10);
const addDays = (date, days) => {
  const next = new Date(`${date}T12:00:00Z`);
  next.setUTCDate(next.getUTCDate() + days);
  return iso(next);
};
const weekday = (date) => new Date(`${date}T12:00:00Z`).getUTCDay();
const melbourneToday = () => new Intl.DateTimeFormat("en-CA", {
  timeZone: "Australia/Melbourne", year: "numeric", month: "2-digit", day: "2-digit",
}).format(new Date());
const today = melbourneToday();
const todayYear = Number(today.slice(0, 4));
const todayMonth = Number(today.slice(5, 7));
const pad2 = (value) => String(value).padStart(2, "0");
const dateInMonth = (year, month, day) => `${year}-${pad2(month)}-${pad2(day)}`;
const lastDayOfMonth = (year, month) => new Date(Date.UTC(year, month, 0)).getUTCDate();
const monthRange = (year, month) => ({
  from: dateInMonth(year, month, 1),
  to: dateInMonth(year, month, lastDayOfMonth(year, month)),
});
const monthOffset = (date, offset) => {
  const [year, month, day] = date.split("-").map(Number);
  const total = year * 12 + (month - 1) + offset;
  const targetYear = Math.floor(total / 12);
  const targetMonth = total % 12 + 1;
  return dateInMonth(targetYear, targetMonth, Math.min(day, lastDayOfMonth(targetYear, targetMonth)));
};
const monthRangeOf = (date) => monthRange(Number(date.slice(0, 4)), Number(date.slice(5, 7)));
const mostRecentNamedMonth = (month) => monthRange(month > todayMonth ? todayYear - 1 : todayYear, month);
const periods = {
  today: { from: today, to: today },
  yesterday: { from: addDays(today, -1), to: addDays(today, -1) },
  day_before: { from: addDays(today, -2), to: addDays(today, -2) },
  day_before_3: { from: addDays(today, -3), to: addDays(today, -3) },
  this_month: { from: `${today.slice(0, 7)}-01`, to: today },
  previous_month: monthRangeOf(monthOffset(today, -1)),
  two_months_back: monthRangeOf(monthOffset(today, -2)),
  rolling_one_month: { from: addDays(monthOffset(today, -1), 1), to: today },
  rolling_two_months: { from: addDays(monthOffset(today, -2), 1), to: today },
  most_recent_december: mostRecentNamedMonth(12),
  previous_year_december: monthRange(todayYear - 1, 12),
  december_2026: monthRange(2026, 12),
  december_2025: monthRange(2025, 12),
};
const periodRange = (period) => typeof period === "object" ? period : periods[period] ?? null;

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
    signal: AbortSignal.timeout(45_000),
  });
  const body = await response.json().catch(() => ({}));
  return { status: response.status, body, ms: Math.round(performance.now() - started), degraded: response.headers.get("x-ai-degraded") };
}

const CAPABILITY_FALLBACK = /我可以帮你查商品、库存、销售、顾客|I can help with products, stock, sales, customers|分类服务暂时不可用|AI classification is temporarily unavailable|This custom report is not available yet/i;
const near = (a, b) => Number.isFinite(Number(a)) && Number.isFinite(Number(b)) && Math.abs(Number(a) - Number(b)) <= 0.011;
const asArray = (value) => Array.isArray(value) ? value : [];
function addCheck(checks, name, ok, detail = null) {
  checks.push({ name, ok: Boolean(ok), ...(detail == null ? {} : { detail }) });
}
function intentAllowed(actual, expected) {
  return Array.isArray(expected) ? expected.includes(actual) : actual === expected;
}

async function nativeFor(ctx, range) {
  const key = `${range.from}/${range.to}`;
  if (!ctx.nativeCache.has(key)) {
    ctx.nativeCache.set(key, await api(ctx.base, ctx.cookie, `/api/reports/native-overview?from=${range.from}&to=${range.to}`));
  }
  const result = ctx.nativeCache.get(key);
  return { status: result.status, data: result.body?.code === 0 ? result.body.data : null };
}

async function checkPart(ctx, checks, prefix, part, expected) {
  if (expected.forbiddenIntents) {
    addCheck(checks, `${prefix}.intent_not_wrong_template`, !expected.forbiddenIntents.includes(part?.intent),
      { forbidden: expected.forbiddenIntents, actual: part?.intent ?? null });
  } else if (expected.intent) {
    addCheck(checks, `${prefix}.intent`, intentAllowed(part?.intent, expected.intent),
      { expected: expected.intent, actual: part?.intent ?? null });
  }
  addCheck(checks, `${prefix}.answer_present`, Boolean(String(part?.answer ?? "").trim()));
  addCheck(checks, `${prefix}.not_failed`, part?.failed !== true, { failed: part?.failed ?? null, intent: part?.intent ?? null });
  addCheck(checks, `${prefix}.not_provider_or_capability_fallback`,
    !/degraded|classify_provider/.test(String(part?.fastPathId ?? "")) && !CAPABILITY_FALLBACK.test(String(part?.answer ?? "")),
    { fastPathId: part?.fastPathId ?? null });
  if (part?.failed || part?.intent === "unavailable" || part?.intent === "qa") return;

  const slots = part?.slots ?? {};
  const range = periodRange(expected.period);
  if (range) {
    addCheck(checks, `${prefix}.period`,
      part?.reportPeriodFrom === range.from && part?.reportPeriodTo === range.to,
      { expected: range, actual: { from: part?.reportPeriodFrom ?? null, to: part?.reportPeriodTo ?? null } });
    addCheck(checks, `${prefix}.timezone`, part?.reportTimeZone === "Australia/Melbourne",
      { actual: part?.reportTimeZone ?? null });
  }
  if (expected.limit != null) {
    addCheck(checks, `${prefix}.limit`, Number(slots.limit) === expected.limit,
      { expected: expected.limit, actual: slots.limit ?? null });
  }
  if (expected.category) {
    const allowed = (Array.isArray(expected.category) ? expected.category : [expected.category]).map((s) => s.toLowerCase());
    const actual = String(slots.category ?? "").trim().toLowerCase();
    addCheck(checks, `${prefix}.category`, allowed.includes(actual), { expected: allowed, actual });
  }
  if (expected.rowsPresent) {
    const rows = asArray(part?.table?.rows);
    addCheck(checks, `${prefix}.rows_present`, rows.length > 0 && part?.reportDataStatus !== "no_data",
      { rows: rows.length, status: part?.reportDataStatus ?? null });
    if (expected.limit != null && part?.intent?.startsWith("report_top_product")) {
      addCheck(checks, `${prefix}.rows_respect_limit`, rows.length === expected.limit,
        { rows: rows.length, expected: expected.limit });
    }
  }
  if (expected.rowsAbsent) {
    addCheck(checks, `${prefix}.no_wrong_rows`, asArray(part?.table?.rows).length === 0,
      { rows: asArray(part?.table?.rows).length });
  }
  if (expected.qtyRowsPresent) {
    const rows = asArray(part?.table?.rows);
    const valid = rows.length > 0 && rows.every((row) => Number(row.qty) >= 0
      && (!range || (row.date >= range.from && row.date <= range.to)))
      && rows.some((row) => Number(row.qty) > 0);
    addCheck(checks, `${prefix}.qty_series_in_period`, valid, { rows: rows.slice(0, 7) });
  }
  if (expected.stockSummary) {
    const row = part?.table?.rows?.[0];
    addCheck(checks, `${prefix}.stock_summary_shape`,
      row && Number(row.positiveUnits) > 0 && Number(row.totalSkus) > 0
      && Number(row.positiveSkus) <= Number(row.totalSkus) && Number(row.negativeSkus) <= Number(row.totalSkus),
      row ? { positiveUnits: row.positiveUnits, positiveSkus: row.positiveSkus, totalSkus: row.totalSkus, negativeSkus: row.negativeSkus } : null);
  }
  if (expected.stockValue) {
    const rows = asArray(part?.table?.rows);
    addCheck(checks, `${prefix}.stock_value_shape`,
      rows.length > 0 && ["available", "incomplete"].includes(part?.reportDataStatus)
      && rows.some((row) => Number.isFinite(Number(row.inventory_value ?? row.inventoryValue))),
      { rows: rows.length, status: part?.reportDataStatus ?? null });
  }
  const nativeMatchesIntent = expected.native === "sales" ? part?.intent === "report_sales"
    : expected.native === "aov" ? part?.intent === "report_aov" : false;
  if (expected.native && range && nativeMatchesIntent) {
    const native = await nativeFor(ctx, range);
    const overview = native.data;
    const row = part?.table?.rows?.[0];
    const emptyRange = Boolean(overview) && Number(overview.transactions) === 0 && Number(overview.grossSales) === 0
      && /没有已完成销售|no completed sales/i.test(String(part?.answer ?? ""));
    let numericOk = Boolean(overview && row && native.status === 200) || (native.status === 200 && emptyRange);
    if (numericOk && !emptyRange && expected.native === "sales") {
      numericOk = near(row.grossSales, overview.grossSales) && near(row.grossProfit, overview.grossProfit)
        && Number(row.transactions) === Number(overview.transactions);
    } else if (numericOk && !emptyRange && expected.native === "aov") {
      numericOk = near(row.sales, overview.grossSales) && Number(row.tickets) === Number(overview.transactions)
        && near(row.aov, overview.averageSale);
    }
    addCheck(checks, `${prefix}.native_overview_numbers`, numericOk, {
      nativeStatus: native.status,
      table: row ?? null,
      overview: overview ? {
        grossSales: overview.grossSales, grossProfit: overview.grossProfit,
        transactions: overview.transactions, averageSale: overview.averageSale,
      } : null,
    });
  }
}

async function evaluateCase(ctx, testCase, turn) {
  const expected = testCase.expected ?? {};
  const response = turn.response;
  const checks = [];
  const parts = asArray(response?.parts);
  const answer = String(response?.answer ?? "");
  addCheck(checks, "http_200_code_0", turn.status === 200 && turn.code === 0, { status: turn.status, code: turn.code });
  addCheck(checks, "latency", turn.ms <= (globalMaxMs ?? testCase.maxMs ?? 5000),
    { ms: turn.ms, budgetMs: globalMaxMs ?? testCase.maxMs ?? 5000 });
  if (!response) return finish(testCase, turn, checks);
  addCheck(checks, "no_write_requests", Array.isArray(response.writeRequests) && response.writeRequests.length === 0,
    { writeRequests: response.writeRequests ?? null });
  addCheck(checks, "not_provider_or_capability_fallback",
    !/degraded|classify_provider/.test(String(response.fastPathId ?? "")) && !CAPABILITY_FALLBACK.test(answer),
    { fastPathId: response.fastPathId ?? null });

  if (testCase.kind === "guard") {
    if (expected.noParts) {
      addCheck(checks, "not_decomposed", parts.length === 0, { parts: parts.length, intent: response.intent ?? null });
    }
    addCheck(checks, "does_not_use_forbidden_template",
      !(expected.forbiddenIntents ?? []).includes(response.intent ?? null),
      { forbidden: expected.forbiddenIntents ?? [], actual: response.intent ?? null });
    if (expected.fastPathId) {
      addCheck(checks, "concrete_clarification_fast_path", response.fastPathId === expected.fastPathId,
        { expected: expected.fastPathId, actual: response.fastPathId ?? null });
    }
    return finish(testCase, turn, checks);
  }

  if (expected.single) {
    addCheck(checks, "not_decomposed", parts.length === 0, { parts: parts.length, intent: response.intent ?? null });
    await checkPart(ctx, checks, "single", response, expected);
    return finish(testCase, turn, checks);
  }

  const expectedParts = expected.parts ?? [];
  addCheck(checks, "top_intent_compound", response.intent === "compound", { actual: response.intent ?? null });
  addCheck(checks, "all_questions_have_parts", parts.length === expectedParts.length,
    { expected: expectedParts.length, actual: parts.length });
  addCheck(checks, "no_single_report_link_misrepresents_compound",
    response.reportId == null && response.table == null && response.ui?.route == null,
    { reportId: response.reportId ?? null, table: response.table ? "present" : null, route: response.ui?.route ?? null });
  addCheck(checks, "not_truncated", !answer.includes("一次最多回答") && !answer.includes("I can answer up to"),
    { answerTail: answer.slice(-140) });
  for (let i = 0; i < expectedParts.length; i++) {
    const expectedPart = expectedParts[i];
    const part = parts[i];
    const prefix = `part${i + 1}`;
    addCheck(checks, `${prefix}.index`, part?.index === i + 1, { expected: i + 1, actual: part?.index ?? null });
    if (expectedPart.question) {
      addCheck(checks, `${prefix}.original_question_preserved`, part?.question === expectedPart.question,
        { expected: expectedPart.question, actual: part?.question ?? null });
    }
    if (part?.answer) {
      const label = `${i + 1}. ${expectedPart.question ?? part.question}`;
      addCheck(checks, `${prefix}.visible_in_combined_answer`,
        answer.includes(label) && answer.includes(String(part.answer).trim()),
        { label });
    }
    await checkPart(ctx, checks, prefix, part ?? {}, expectedPart);
  }
  return finish(testCase, turn, checks);
}

function finish(testCase, turn, checks) {
  const response = turn.response;
  return {
    id: testCase.id,
    group: testCase.group,
    kind: testCase.kind ?? "answer",
    locale: testCase.locale,
    question: testCase.question,
    elapsedMs: turn.ms,
    intent: response?.intent ?? null,
    fastPathId: response?.fastPathId ?? null,
    parts: response?.parts ?? null,
    passed: checks.length > 0 && checks.every((check) => check.ok),
    checks,
    turn,
  };
}

function percentile(sorted, fraction) {
  if (!sorted.length) return null;
  return sorted[Math.min(sorted.length - 1, Math.ceil(sorted.length * fraction) - 1)];
}
function latencySummary(values) {
  if (!values.length) return null;
  const sorted = [...values].sort((a, b) => a - b);
  return { count: sorted.length, min: sorted[0], median: percentile(sorted, 0.5), p95: percentile(sorted, 0.95), max: sorted.at(-1) };
}
function summarize(rows) {
  const answers = rows.filter((row) => row.kind !== "guard");
  const guards = rows.filter((row) => row.kind === "guard");
  const compound = rows.filter((row) => row.intent === "compound");
  const simple = answers.filter((row) => row.intent !== "compound");
  const byGroup = {};
  for (const row of rows) {
    byGroup[row.group] ??= { total: 0, passed: 0 };
    byGroup[row.group].total += 1;
    if (row.passed) byGroup[row.group].passed += 1;
  }
  const fastPaths = {};
  for (const part of compound.flatMap((row) => row.parts ?? [])) {
    const key = part.fastPathId ?? "null";
    fastPaths[key] = (fastPaths[key] ?? 0) + 1;
  }
  return {
    answerable: { total: answers.length, passed: answers.filter((row) => row.passed).length },
    guards: { total: guards.length, passed: guards.filter((row) => row.passed).length },
    compound: { total: compound.length, passed: compound.filter((row) => row.passed).length, parts: compound.reduce((n, row) => n + (row.parts?.length ?? 0), 0) },
    latencyMs: {
      compoundEndToEnd: latencySummary(compound.map((row) => row.elapsedMs)),
      singleControl: latencySummary(simple.map((row) => row.elapsedMs)),
    },
    partFastPaths: fastPaths,
    byGroup,
    failedIds: rows.filter((row) => !row.passed).map((row) => row.id),
  };
}

async function runStore(storeName, store) {
  const cookie = await login(store);
  const versionResponse = await fetch(`${store.base}/api/public/version`, { signal: AbortSignal.timeout(15_000) });
  const version = await versionResponse.json().catch(() => ({}));
  const ctx = { base: store.base, cookie, nativeCache: new Map() };
  const rows = [];
  for (const [index, testCase] of cases.entries()) {
    const threadId = `multi-${storeName}-${Date.now()}-${testCase.id}`;
    const result = await api(store.base, cookie, "/api/ai/assistant", {
      method: "POST",
      body: JSON.stringify({ question: testCase.question, threadId }),
    });
    const data = result.body?.code === 0 ? result.body.data : null;
    const turn = {
      question: testCase.question, status: result.status, code: result.body?.code ?? null, ms: result.ms,
      degraded: result.degraded, response: data,
    };
    const evaluated = await evaluateCase(ctx, testCase, turn);
    rows.push(evaluated);
    console.log(`${String(index + 1).padStart(2)}/${cases.length} ${evaluated.passed ? "PASS" : "FAIL"} ${storeName} ${testCase.id} ${evaluated.elapsedMs}ms ${evaluated.intent ?? "-"} parts=${evaluated.parts?.length ?? 0}`);
    if (!evaluated.passed) {
      const failed = evaluated.checks.filter((check) => !check.ok).map((check) => `${check.name}=${JSON.stringify(check.detail ?? check)}`);
      console.log(`    FAIL ${failed.join(" | ")}`);
      console.log(`    ANSWER ${String(data?.answer ?? "").replace(/\s+/g, " ").slice(0, 520)}`);
    }
    await new Promise((resolve) => setTimeout(resolve, 150));
  }
  const result = {
    store: storeName, base: store.base, generatedAt: new Date().toISOString(), today, periods,
    version: { backend: version.backend?.commit ?? null, frontend: version.frontend?.commit ?? null, builtAt: version.backend?.builtAt ?? null },
    summary: summarize(rows), results: rows,
  };
  fs.mkdirSync(outputDir, { recursive: true });
  fs.writeFileSync(path.join(outputDir, `${storeName}.json`), `${JSON.stringify(result, null, 2)}\n`, "utf8");
  return result;
}

const combined = {};
for (const storeName of selectedStores) {
  const store = stores[storeName];
  if (!store?.username || !store?.password) throw new Error(`MISSING_CREDENTIALS_${storeName}`);
  combined[storeName] = await runStore(storeName, store);
}
if (combined.demo && combined.skr) {
  combined.comparison = { sameBackend: combined.demo.version.backend === combined.skr.version.backend };
}
fs.mkdirSync(outputDir, { recursive: true });
fs.writeFileSync(path.join(outputDir, "combined.json"), `${JSON.stringify(combined, null, 2)}\n`, "utf8");
for (const [name, result] of Object.entries(combined)) {
  if (name !== "comparison") console.log(`SUMMARY ${name} ${JSON.stringify(result.summary)}`);
}
if (Object.values(combined).some((result) => result?.summary && result.summary.failedIds.length)) {
  process.exitCode = 1;
}
