/**
 * Live acceptance for the AI-related features in the Telegram Mini App QA
 * handover. Read-only business requests plus synthetic bilingual speech inputs.
 *
 * Configuration is supplied through environment variables, never committed:
 *   ORITHOS_TG_BASE_URL=https://tgapp.orithos.com.au
 *   ORITHOS_TG_USERNAME=<staff username>
 *   ORITHOS_TG_PASSWORD=<staff password>
 *
 * Example:
 *   node scripts/ai-eval/evaluate-telegram-mini-app-ai.mjs \
 *     --env-file=.local/tg-ai.env --output-dir=.local/ai-telegram-ai/run
 */
import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "../..");
const arg = (name, fallback = null) => {
  const hit = process.argv.find((value) => value.startsWith(`--${name}=`));
  return hit ? hit.slice(name.length + 3) : fallback;
};
function parseEnvFile(filename) {
  if (!fs.existsSync(filename)) return {};
  return Object.fromEntries(fs.readFileSync(filename, "utf8").split(/\r?\n/)
    .filter((line) => line && !line.trimStart().startsWith("#") && line.includes("="))
    .map((line) => {
      const index = line.indexOf("=");
      return [line.slice(0, index).trim(), line.slice(index + 1).trim().replace(/^['"]|['"]$/g, "")];
    }));
}

const envFile = path.resolve(arg("env-file", path.join(root, ".local/tg-ai.env")));
const fileEnv = parseEnvFile(envFile);
const envValue = (name) => process.env[name] ?? fileEnv[name];
const base = (arg("base") ?? envValue("ORITHOS_TG_BASE_URL") ?? "https://tgapp.orithos.com.au").replace(/\/+$/, "");
const username = envValue("ORITHOS_TG_USERNAME");
const password = envValue("ORITHOS_TG_PASSWORD");
if (!username || !password) throw new Error("MISSING_TG_AI_CREDENTIALS_ENV");
const outputDir = path.resolve(root, arg("output-dir", ".local/ai-telegram-ai/run"));
const runId = `tg-ai-${Date.now().toString(36)}-${crypto.randomBytes(2).toString("hex")}`;

let token = null;
const results = [];
const state = {};
const assistantLatencySamples = [];
let activeCaseId = null;
const version = await fetch(`${base}/api/public/version`, { signal: AbortSignal.timeout(20000) })
  .then((response) => response.json()).catch(() => ({}));

async function api(pathname, { method = "GET", body, auth = true, form, timeout = 60000 } = {}) {
  const started = performance.now();
  const response = await fetch(base + pathname, {
    method,
    headers: {
      Origin: base,
      ...(auth && token ? { Authorization: `Bearer ${token}` } : {}),
      ...(body !== undefined ? { "Content-Type": "application/json" } : {}),
    },
    ...(form !== undefined ? { body: form } : body !== undefined ? { body: JSON.stringify(body) } : {}),
    redirect: "manual",
    signal: AbortSignal.timeout(timeout),
  });
  const text = await response.text();
  let payload = null;
  try { payload = JSON.parse(text); } catch {}
  return { status: response.status, ms: Math.round(performance.now() - started), payload, textLength: text.length };
}
function add(checks, name, ok, detail) {
  checks.push({ name, ok: Boolean(ok), ...(detail === undefined ? {} : { detail }) });
}
const isText = (value) => typeof value === "string" && value.trim().length > 0;
const hasCjk = (value) => /[\u3400-\u9fff]/.test(String(value ?? ""));
const isDate = (value) => typeof value === "string" && /^\d{4}-\d{2}-\d{2}$/.test(value)
  && !Number.isNaN(Date.parse(`${value}T12:00:00Z`));
const asDate = (value) => new Date(`${value}T12:00:00Z`);
const isoDate = (value) => value.toISOString().slice(0, 10);
const addDays = (value, days) => {
  const next = asDate(value);
  next.setUTCDate(next.getUTCDate() + days);
  return isoDate(next);
};
const near = (left, right, tolerance = 0.011) => Number.isFinite(Number(left))
  && Number.isFinite(Number(right)) && Math.abs(Number(left) - Number(right)) <= tolerance;
const sameJson = (left, right) => JSON.stringify(left) === JSON.stringify(right);
function melbourneToday() {
  return new Intl.DateTimeFormat("en-CA", {
    timeZone: "Australia/Melbourne", year: "numeric", month: "2-digit", day: "2-digit",
  }).format(new Date());
}
function mondayOf(day) {
  const date = asDate(day);
  const offset = (date.getUTCDay() + 6) % 7;
  date.setUTCDate(date.getUTCDate() - offset);
  return isoDate(date);
}
function isTransientProviderStatus(payload) {
  return [42901, 50211, 50301].includes(payload?.code);
}

async function runCase(id, meta, fn) {
  const checks = [];
  const started = performance.now();
  activeCaseId = id;
  try {
    const outcome = await fn(checks);
    const skipped = outcome?.skip ?? null;
    const status = skipped ? "SKIP" : checks.length > 0 && checks.every((check) => check.ok) ? "PASS" : "FAIL";
    const row = { id, ...meta, status, elapsedMs: Math.round(performance.now() - started), checks,
      ...(skipped ? { skipReason: skipped } : {}) };
    results.push(row);
    console.log(`${status} ${id} ${row.elapsedMs}ms${skipped ? ` (${skipped})` : ""}`);
    if (!skipped) {
      for (const check of checks.filter((item) => !item.ok)) {
        console.log(`  FAIL ${check.name} ${JSON.stringify(check.detail ?? null)}`);
      }
    }
    return row;
  } catch (error) {
    const row = { id, ...meta, status: "FAIL", elapsedMs: Math.round(performance.now() - started),
      checks: [...checks, { name: "case_execution", ok: false, detail: error?.message ?? String(error) }] };
    results.push(row);
    console.log(`FAIL ${id} ${row.elapsedMs}ms execution=${error?.message ?? String(error)}`);
    return row;
  }
}

const login = await api("/api/auth/token", {
  method: "POST", auth: false, timeout: 60000,
  body: { username, password },
});
token = login.payload?.data?.accessToken ?? null;
if (login.status !== 200 || login.payload?.code !== 0 || !token) {
  throw new Error(`TG_LOGIN_FAILED http=${login.status} code=${login.payload?.code ?? "unknown"}`);
}
const today = melbourneToday();
const yesterday = addDays(today, -1);
const monday = mondayOf(today);
let config = null;
let replenishment = null;
let opportunities = null;
let todayReply = null;
let continuity = null;
let restockReply = null;

async function ask(question, threadId, language = "auto", length = "standard", timeout = 60000) {
  const startedAt = new Date().toISOString();
  const response = await api("/api/ai/assistant", {
    method: "POST", timeout,
    body: { question, threadId, surface: "tg_mini_app", responseLanguage: language, responseLength: length },
  });
  const data = response.payload?.code === 0 ? response.payload.data : null;
  assistantLatencySamples.push({
    seq: assistantLatencySamples.length + 1,
    caseId: activeCaseId,
    startedAt,
    elapsedMs: response.ms,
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
const nativeCache = new Map();
async function nativeOverview(from, to) {
  const key = `${from}/${to}`;
  if (!nativeCache.has(key)) nativeCache.set(key, await api(`/api/reports/native-overview?from=${from}&to=${to}`));
  return nativeCache.get(key);
}
async function transcriptForm(fields, timeout = 120000) {
  const form = new FormData();
  for (const field of fields) {
    if (field.filename) {
      form.append(field.name, new Blob([field.value], { type: field.mime ?? "application/octet-stream" }), field.filename);
    } else {
      form.append(field.name, String(field.value));
    }
  }
  return api("/api/ai/transcribe", { method: "POST", auth: true, form, timeout });
}

await runCase("TG-AI-AUTH-01", { group: "security", source: ["AI-03", "AI-15"] }, async (checks) => {
  const requests = [
    ["GET", "/api/ai/config/client"],
    ["GET", "/api/ai/threads"],
    ["POST", "/api/ai/assistant", { question: "Today's sales", threadId: `${runId}-unauth` }],
  ];
  for (const [method, pathname, body] of requests) {
    const response = await api(pathname, { method, body, auth: false });
    add(checks, `${method} ${pathname} status`, response.status === 401, { status: response.status });
    add(checks, `${method} ${pathname} envelope`, response.payload?.code === 40100, { code: response.payload?.code });
  }
});

await runCase("TG-AI-CFG-01", { group: "home-bootstrap", source: ["AI-02", "AI-21", "AI-22"] }, async (checks) => {
  const response = await api("/api/ai/config/client");
  config = response.payload?.data ?? null;
  add(checks, "http/code", response.status === 200 && response.payload?.code === 0,
    { status: response.status, code: response.payload?.code });
  add(checks, "ai enabled and available", config?.enabled === true && config?.assistantAvailable === true,
    { enabled: config?.enabled, assistantAvailable: config?.assistantAvailable });
  add(checks, "boolean capability fields", ["enabled", "assistantAvailable", "transcriptionAvailable",
    "labelVisionAvailable", "invoiceVisionAvailable"].every((key) => typeof config?.[key] === "boolean"),
  Object.fromEntries(["enabled", "assistantAvailable", "transcriptionAvailable", "labelVisionAvailable", "invoiceVisionAvailable"]
    .map((key) => [key, config?.[key]])));
  add(checks, "trigger keywords", Array.isArray(config?.aiTriggerKeywords)
    && config.aiTriggerKeywords.length > 0 && config.aiTriggerKeywords.every(isText),
  { count: config?.aiTriggerKeywords?.length });
  add(checks, "enabled transcription has model metadata", config?.transcriptionAvailable !== true
    || (isText(config?.transcriptionModel) && isText(config?.transcriptionConfigId)),
  { model: config?.transcriptionModel ?? null });
});

await runCase("TG-AI-METRICS-01", { group: "home-bootstrap", source: ["AI-02", "AI-17"] }, async (checks) => {
  const response = await api("/api/ai/metrics?hours=24");
  const data = response.payload?.data;
  state.metricsBefore = data?.summary?.requests ?? 0;
  add(checks, "http/code", response.status === 200 && response.payload?.code === 0,
    { status: response.status, code: response.payload?.code });
  add(checks, "window", data?.windowHours === 24 && !Number.isNaN(Date.parse(data?.since ?? "")),
    { windowHours: data?.windowHours, since: data?.since });
  const summary = data?.summary ?? {};
  add(checks, "request counts add up", Number.isInteger(summary.requests) && summary.requests >= 0
    && summary.allowed + summary.rejected === summary.requests,
  { requests: summary.requests, allowed: summary.allowed, rejected: summary.rejected });
  add(checks, "latency summary", Number.isFinite(summary.averageLatencyMs)
    && summary.p50LatencyMs >= 0 && summary.p95LatencyMs >= summary.p50LatencyMs,
  { avg: summary.averageLatencyMs, p50: summary.p50LatencyMs, p95: summary.p95LatencyMs });
  add(checks, "by-path sums to total", Array.isArray(data?.byPath)
    && data.byPath.reduce((sum, row) => sum + Number(row.requests ?? 0), 0) === summary.requests,
  { paths: data?.byPath?.map((row) => ({ path: row.path, requests: row.requests })) });
});

await runCase("TG-AI-BRIEF-01", { group: "daily-brief", source: ["AI-02", "AI-12"] }, async (checks) => {
  const response = await api("/api/ai/manager/daily-brief");
  const data = response.payload?.data;
  state.brief = data;
  add(checks, "http/code", response.status === 200 && response.payload?.code === 0,
    { status: response.status, code: response.payload?.code });
  add(checks, "business date and timezone", data?.businessDate === today && data?.timezone === "Australia/Melbourne",
    { businessDate: data?.businessDate, timezone: data?.timezone });
  add(checks, "summary envelope", Number.isInteger(data?.id) && isText(data?.summaryEn) && isText(data?.summaryZh)
    && isText(data?.modelStatus) && isText(data?.dataQuality?.status),
  { id: data?.id, modelStatus: data?.modelStatus, dataQuality: data?.dataQuality?.status });
  add(checks, "data-as-of parseable", !Number.isNaN(Date.parse(data?.dataAsOf ?? "")), { dataAsOf: data?.dataAsOf });
  add(checks, "cards present and summarized", Array.isArray(data?.cards) && data.cards.length > 0
    && data.summaryEn.includes(String(data.cards.length)) && data.summaryZh.includes(String(data.cards.length)),
  { count: data?.cards?.length });
});

await runCase("TG-AI-BRIEF-02", { group: "daily-brief", source: ["AI-12", "AI-13"] }, async (checks) => {
  const cards = state.brief?.cards ?? [];
  add(checks, "unique ids", cards.length > 0 && new Set(cards.map((card) => card.id)).size === cards.length);
  add(checks, "bilingual title and summary", cards.every((card) => isText(card.titleEn) && isText(card.titleZh)
    && isText(card.summaryEn) && isText(card.summaryZh)));
  add(checks, "type/priority/product", cards.every((card) => isText(card.type)
    && Number.isInteger(card.priority) && card.priority > 0 && Number.isInteger(card.productId)));
  add(checks, "review details", cards.every((card) => typeof card.requiresReview === "boolean"
    && card.evidence && typeof card.evidence === "object" && Object.keys(card.evidence).length > 0));
  add(checks, "read-only detail links", cards.every((card) => card.detailsHref === undefined
    || (typeof card.detailsHref === "string" && card.detailsHref.startsWith("/"))),
  { links: cards.slice(0, 3).map((card) => card.detailsHref) });
});

await runCase("TG-AI-THREADS-INITIAL", { group: "history", source: ["AI-15"] }, async (checks) => {
  const response = await api("/api/ai/threads");
  const rows = response.payload?.data;
  add(checks, "http/code", response.status === 200 && response.payload?.code === 0);
  add(checks, "history list is readable", Array.isArray(rows) && rows.every((row) => row.id != null
    && isText(row.sessionKey) && isText(row.title) && isText(row.updatedAt) && isText(row.createdAt)),
  { count: Array.isArray(rows) ? rows.length : null });
});

await runCase("TG-AI-REPLENISH-01", { group: "operations", source: ["AI-10", "AI-24"] }, async (checks) => {
  const response = await api("/api/ai/assistant/replenishment-report");
  const data = response.payload?.data;
  replenishment = data;
  add(checks, "http/code", response.status === 200 && response.payload?.code === 0,
    { status: response.status, code: response.payload?.code });
  add(checks, "provenance", data?.dataSource === "orithos_ledger"
    && data?.storeScope === "current_authenticated_store" && data?.reportTimeZone === "Australia/Melbourne"
    && isDate(data?.reportPeriodFrom) && isDate(data?.reportPeriodTo) && data.reportPeriodFrom <= data.reportPeriodTo,
  { dataSource: data?.dataSource, scope: data?.storeScope, from: data?.reportPeriodFrom, to: data?.reportPeriodTo });
  add(checks, "stock planning counts", Number.isInteger(data?.coverageDays) && data.coverageDays > 0
    && Number.isInteger(data?.itemsNeedingOrder) && data.itemsNeedingOrder >= 0
    && Number.isInteger(data?.actionableItemCount) && data.actionableItemCount >= 0
    && data.actionableItemCount <= data.itemsNeedingOrder,
  { coverageDays: data?.coverageDays, items: data?.itemsNeedingOrder, actionable: data?.actionableItemCount });
  add(checks, "gap counts reconcile", data?.dataGapCount === (data?.inventoryGapCount ?? 0)
    + (data?.supplierGapCount ?? 0) + (data?.costGapCount ?? 0)
    && Array.isArray(data?.dataGaps) && data.dataGaps.length <= data.dataGapCount,
  { total: data?.dataGapCount, inventory: data?.inventoryGapCount, supplier: data?.supplierGapCount, cost: data?.costGapCount });
  const top = data?.top ?? [];
  add(checks, "ordered suggestions", top.length > 0 && top.length <= 5
    && top.every((row) => Number.isInteger(row.productId) && isText(row.name)
      && Number.isFinite(Number(row.suggestedQuantity)) && Number(row.suggestedQuantity) > 0
      && Number.isFinite(Number(row.unitsPerDay)) && Number.isFinite(Number(row.onHand))
      && Number.isFinite(Number(row.caseQuantity)) && Number(row.caseQuantity) > 0)
    && top.every((row, index) => index === 0 || Number(top[index - 1].suggestedQuantity) >= Number(row.suggestedQuantity)),
  { top: top.map((row) => ({ productId: row.productId, suggested: row.suggestedQuantity })) });
});

await runCase("TG-AI-OPPS-01", { group: "operations", source: ["AI-10", "AI-24"] }, async (checks) => {
  const response = await api("/api/ai/assistant/store-opportunities-brief");
  const data = response.payload?.data;
  opportunities = data;
  add(checks, "http/code", response.status === 200 && response.payload?.code === 0,
    { status: response.status, code: response.payload?.code });
  add(checks, "provenance", data?.dataSource === "orithos_ledger"
    && data?.storeScope === "current_authenticated_store" && data?.reportTimeZone === "Australia/Melbourne"
    && isDate(data?.reportPeriodFrom) && isDate(data?.reportPeriodTo),
  { from: data?.reportPeriodFrom, to: data?.reportPeriodTo });
  const sales = data?.sales ?? {};
  add(checks, "sales summary", Number.isFinite(Number(sales.revenue)) && Number(sales.revenue) >= 0
    && Number.isInteger(sales.transactions) && sales.transactions >= 0 && sales.currency === "AUD",
  { revenue: sales.revenue, transactions: sales.transactions, currency: sales.currency });
  const nested = data?.replenishment ?? {};
  add(checks, "replenishment summary matches endpoint", replenishment && nested.itemsNeedingOrder === replenishment.itemsNeedingOrder
    && nested.actionableItemCount === replenishment.actionableItemCount
    && nested.dataGapCount === replenishment.dataGapCount && nested.coverageDays === replenishment.coverageDays
    && sameJson(nested.top?.map((row) => row.productId), replenishment.top?.map((row) => row.productId)),
  { items: nested.itemsNeedingOrder, gaps: nested.dataGapCount });
  const native = await nativeOverview(data.reportPeriodFrom, data.reportPeriodTo);
  add(checks, "sales revenue matches native ledger", native.payload?.code === 0
    && near(sales.revenue, native.payload?.data?.grossSales) && sales.transactions === native.payload?.data?.transactions,
  { apiRevenue: sales.revenue, nativeRevenue: native.payload?.data?.grossSales,
    apiTransactions: sales.transactions, nativeTransactions: native.payload?.data?.transactions });
});

await runCase("TG-AI-ASSIST-03", { group: "assistant-core", source: ["AI-03"] }, async (checks) => {
  todayReply = await ask("Today's sales", `${runId}-today`);
  const data = todayReply.data;
  state.today = { threadId: data?.threadId, reportId: data?.reportId, table: data?.table, period: [data?.reportPeriodFrom, data?.reportPeriodTo] };
  add(checks, "http/code", todayReply.status === 200 && todayReply.payload?.code === 0,
    { status: todayReply.status, code: todayReply.payload?.code });
  add(checks, "reply envelope", data?.intent === "report_sales" && data?.fastPathId === "report_sales"
    && data?.source === "deterministic" && data?.llmFallback === false && isText(data?.answer),
  { intent: data?.intent, fastPathId: data?.fastPathId, source: data?.source, llmFallback: data?.llmFallback });
  add(checks, "thread id returned", isText(data?.threadId) && data.threadId.endsWith(`${runId}-today`),
    { threadId: data?.threadId ?? null });
  add(checks, "period and timezone", data?.reportPeriodFrom === today && data?.reportPeriodTo === today
    && data?.reportTimeZone === "Australia/Melbourne" && data?.reportDataStatus === "available",
  { from: data?.reportPeriodFrom, to: data?.reportPeriodTo, zone: data?.reportTimeZone, status: data?.reportDataStatus });
  add(checks, "read-only response", Array.isArray(data?.writeRequests) && data.writeRequests.length === 0
    && Array.isArray(data?.parts) && data.parts.length === 0);
  add(checks, "structured sales table", Array.isArray(data?.table?.rows) && data.table.rows.length === 1
    && ["grossSales", "grossProfit", "transactions"].every((key) => data.table.rows[0]?.[key] !== undefined),
  { columns: data?.table?.columns });
  add(checks, "report snapshot id returned", Number.isInteger(data?.reportId) && data.reportId > 0, { reportId: data?.reportId });
});

await runCase("TG-AI-ASSIST-03-NATIVE", { group: "assistant-core", source: ["AI-03", "AI-25"] }, async (checks) => {
  const native = await nativeOverview(today, today);
  const row = state.today?.table?.rows?.[0];
  state.nativeToday = native.payload?.data;
  add(checks, "native overview", native.status === 200 && native.payload?.code === 0
    && native.payload?.data?.reportDataStatus === "available");
  add(checks, "sales, profit and tickets match", row && near(row.grossSales, state.nativeToday?.grossSales)
    && near(row.grossProfit, state.nativeToday?.grossProfit) && row.transactions === state.nativeToday?.transactions,
  { row, expected: { grossSales: state.nativeToday?.grossSales, grossProfit: state.nativeToday?.grossProfit,
    transactions: state.nativeToday?.transactions } });
});

await runCase("TG-AI-19", { group: "language", source: ["AI-19"] }, async (checks) => {
  const reply = await ask("今天营业额多少？", `${runId}-zh-auto`);
  const data = reply.data;
  add(checks, "http/code", reply.status === 200 && reply.payload?.code === 0);
  add(checks, "Chinese question in auto mode answers in Chinese", data?.intent === "report_sales"
    && hasCjk(data?.answer) && data.answer.includes("营业额") && !data.answer.includes("Sales for"),
  { answer: String(data?.answer ?? "").slice(0, 140) });
  add(checks, "same ledger value", near(data?.table?.rows?.[0]?.grossSales, state.today?.table?.rows?.[0]?.grossSales));
  add(checks, "snapshot persisted", Number.isInteger(data?.reportId) && data.reportId > 0, { reportId: data?.reportId });
});

await runCase("TG-AI-PREF-18", { group: "settings", source: ["AI-17", "AI-18"] }, async (checks) => {
  const variants = [
    ["en", "concise", "Today's sales"],
    ["zh", "detailed", "今天营业额多少？"],
    ["auto", "standard", "Today's sales"],
  ];
  for (const [language, length, question] of variants) {
    const reply = await ask(question, `${runId}-pref-${language}-${length}`, language, length);
    add(checks, `${language}/${length} accepted`, reply.status === 200 && reply.payload?.code === 0
      && reply.data?.intent === "report_sales" && isText(reply.data?.answer)
      && Number.isInteger(reply.data?.reportId) && reply.data.reportId > 0,
    { status: reply.status, code: reply.payload?.code, intent: reply.data?.intent, reportId: reply.data?.reportId });
  }
});

await runCase("TG-AI-VALID-01", { group: "validation", source: ["AI-18", "AI-20"] }, async (checks) => {
  const cases = [
    ["blank question", { question: "   ", threadId: `${runId}-v0` }],
    ["question too long", { question: "x".repeat(4001), threadId: `${runId}-v1` }],
    ["bad language", { question: "Today's sales", responseLanguage: "de", threadId: `${runId}-v2` }],
    ["bad length", { question: "Today's sales", responseLength: "huge", threadId: `${runId}-v3` }],
    ["surface too long", { question: "Today's sales", surface: "x".repeat(33), threadId: `${runId}-v4` }],
    ["thread id too long", { question: "Today's sales", threadId: "t".repeat(129) }],
  ];
  for (const [label, body] of cases) {
    const response = await api("/api/ai/assistant", { method: "POST", body });
    add(checks, label, response.status === 400 && response.payload?.code === 40001 && isText(response.payload?.message),
      { status: response.status, code: response.payload?.code, message: response.payload?.message });
  }
});

await runCase("TG-AI-CONT-04", { group: "continuity", source: ["AI-04"] }, async (checks) => {
  const first = await ask("Today's sales", `${runId}-thread`);
  const second = await ask("What about yesterday?", first.data?.threadId);
  const third = await ask("And the average ticket?", first.data?.threadId);
  const a = first.data;
  const b = second.data;
  const c = third.data;
  state.continuity = { threadId: a?.threadId, reportIds: [a?.reportId, b?.reportId, c?.reportId], first: a, second: b, third: c };
  add(checks, "turn 1 sales today", a?.intent === "report_sales" && a?.reportPeriodFrom === today
    && a?.reportPeriodTo === today && Number.isInteger(a?.reportId));
  add(checks, "turn 2 switches period to yesterday", b?.intent === "report_sales" && b?.reportPeriodFrom === yesterday
    && b?.reportPeriodTo === yesterday && isText(b?.answer) && Number.isInteger(b?.reportId),
  { intent: b?.intent, from: b?.reportPeriodFrom, to: b?.reportPeriodTo });
  add(checks, "turn 3 keeps yesterday and switches metric", c?.intent === "report_aov"
    && c?.reportPeriodFrom === yesterday && c?.reportPeriodTo === yesterday && c?.fastPathId === "followup_metric"
    && c?.source === "deterministic" && c?.llmFallback === false && isText(c?.answer) && Number.isInteger(c?.reportId),
  { intent: c?.intent, from: c?.reportPeriodFrom, to: c?.reportPeriodTo, fastPathId: c?.fastPathId,
    source: c?.source, reportId: c?.reportId });
  add(checks, "three distinct snapshots", new Set(state.continuity.reportIds.filter(Number.isInteger)).size === 3,
    { ids: state.continuity.reportIds });
  const nativeDay = await nativeOverview(yesterday, yesterday);
  const native = nativeDay.payload?.data;
  add(checks, "yesterday sales and average ticket match ledger",
    near(b?.table?.rows?.[0]?.grossSales, native?.grossSales)
      && near(c?.table?.rows?.[0]?.aov, native?.averageSale)
      && c?.table?.rows?.[0]?.tickets === native?.transactions,
  { sales: b?.table?.rows?.[0]?.grossSales, avgTicket: c?.table?.rows?.[0]?.aov,
    tickets: c?.table?.rows?.[0]?.tickets, nativeAvg: native?.averageSale, nativeTickets: native?.transactions });
});

await runCase("TG-AI-HIST-15", { group: "history", source: ["AI-15"] }, async (checks) => {
  const response = await api("/api/ai/threads");
  const rows = response.payload?.data ?? [];
  const canonical = state.continuity?.threadId;
  const found = rows.find((row) => row.sessionKey === canonical || row.sessionKey?.endsWith(`${runId}-thread`));
  state.threadRow = found ?? null;
  add(checks, "http/code", response.status === 200 && response.payload?.code === 0);
  add(checks, "new conversation is listed", Boolean(found), { canonical, sessions: rows.slice(0, 3).map((row) => row.sessionKey) });
  add(checks, "row metadata", found && found.id != null && isText(found.title) && isText(found.createdAt)
    && isText(found.updatedAt), found ? { id: found.id, title: found.title } : null);
});

await runCase("TG-AI-HIST-16", { group: "history", source: ["AI-16"] }, async (checks) => {
  const row = state.threadRow;
  const response = row ? await api(`/api/ai/threads/${encodeURIComponent(String(row.id))}`) : { status: 0, payload: null };
  const data = response.payload?.data;
  const messages = data?.messages ?? [];
  state.threadDetail = data ?? null;
  add(checks, "http/code", response.status === 200 && response.payload?.code === 0, { status: response.status, code: response.payload?.code });
  add(checks, "thread identity", row && data?.id === row.id && data?.sessionKey === row.sessionKey,
    { id: data?.id, sessionKey: data?.sessionKey });
  add(checks, "six alternating messages restored", messages.length === 6
    && messages.every((message, index) => message.role === (index % 2 === 0 ? "user" : "assistant")),
  { roles: messages.map((message) => message.role) });
  const expectedIntents = ["report_sales", "report_sales", "report_aov"];
  const expectedPeriods = [[today, today], [yesterday, yesterday], [yesterday, yesterday]];
  const assistant = messages.filter((message) => message.role === "assistant");
  add(checks, "assistant intents and periods restored", assistant.length === 3 && assistant.every((message, index) =>
    message.intent === expectedIntents[index] && message.reportPeriodFrom === expectedPeriods[index][0]
      && message.reportPeriodTo === expectedPeriods[index][1]),
  assistant.map((message) => ({ intent: message.intent, from: message.reportPeriodFrom, to: message.reportPeriodTo })));
  add(checks, "tables and report ids restored", assistant.length === 3 && assistant.every((message, index) =>
    Number.isInteger(message.reportId) && message.reportId === state.continuity.reportIds[index]
      && Array.isArray(message.table?.rows) && message.table.rows.length === 1),
  assistant.map((message) => ({ reportId: message.reportId, rows: message.table?.rows?.length ?? null })));
  add(checks, "user text restored", messages[0]?.text === "Today's sales"
    && messages[2]?.text === "What about yesterday?" && messages[4]?.text === "And the average ticket?");
});

await runCase("TG-AI-HIST-16-SESSION", { group: "history", source: ["AI-16"] }, async (checks) => {
  const canonical = state.continuity?.threadId;
  const response = await api(`/api/ai/threads/${encodeURIComponent(canonical)}`);
  add(checks, "session key accepted", response.status === 200 && response.payload?.code === 0
    && Boolean(response.payload?.data?.id), { code: response.payload?.code });
  const data = response.payload?.data;
  add(checks, "same thread as numeric lookup", data?.id === state.threadRow?.id
    && data?.messages?.length === state.threadDetail?.messages?.length,
  { id: data?.id, messageCount: data?.messages?.length });
});

await runCase("TG-AI-SNAPSHOT-25", { group: "report-snapshot", source: ["AI-25"] }, async (checks) => {
  const reportId = state.today?.reportId;
  const response = reportId ? await api(`/api/ai/reports/${reportId}`) : { status: 0, payload: null };
  const data = response.payload?.data;
  add(checks, "http/code", response.status === 200 && response.payload?.code === 0, { status: response.status, code: response.payload?.code });
  add(checks, "identity", data?.id === reportId && data?.intent === "report_sales" && data?.question === "Today's sales",
    { id: data?.id, intent: data?.intent, question: data?.question });
  add(checks, "table round-trip", sameJson(data?.table, state.today?.table),
    { expectedRows: state.today?.table?.rows?.length, actualRows: data?.table?.rows?.length });
  add(checks, "slots and creation time", data?.slots?.from === today && data?.slots?.to === today
    && !Number.isNaN(Date.parse(data?.createdAt ?? "")), { from: data?.slots?.from, createdAt: data?.createdAt });
});

await runCase("TG-AI-ERR-01", { group: "errors", source: ["AI-20"] }, async (checks) => {
  const report = await api("/api/ai/reports/999999999999");
  add(checks, "unknown report is controlled 40401", report.status === 200 && report.payload?.code === 40401
    && isText(report.payload?.message), { status: report.status, code: report.payload?.code });
  const thread = await api(`/api/ai/threads/${encodeURIComponent(`${runId}-does-not-exist`)}`);
  add(checks, "unknown thread is controlled 40410", thread.status === 200 && thread.payload?.code === 40410
    && isText(thread.payload?.message), { status: thread.status, code: thread.payload?.code });
  const gibberish = await ask("asdfghjkl", `${runId}-gibberish`);
  add(checks, "unsupported utterance returns a safe answer", gibberish.status === 200 && gibberish.payload?.code === 0
    && isText(gibberish.data?.answer) && gibberish.data?.intent === "unknown"
    && Array.isArray(gibberish.data?.writeRequests) && gibberish.data.writeRequests.length === 0,
  { status: gibberish.status, intent: gibberish.data?.intent, answer: String(gibberish.data?.answer ?? "").slice(0, 120) });
});

await runCase("TG-AI-CAP-RESTOCK", { group: "capability-cards", source: ["AI-10"] }, async (checks) => {
  restockReply = await ask("What should I restock?", `${runId}-restock`);
  const data = restockReply.data;
  const card = data?.cards?.[0];
  state.restock = { threadId: data?.threadId, answer: data?.answer, card };
  add(checks, "http/code", restockReply.status === 200 && restockReply.payload?.code === 0);
  add(checks, "deterministic workflow", data?.intent === "navigate" && data?.fastPathId === "workflow"
    && data?.source === "deterministic" && data?.llmFallback === false && isText(data?.answer),
  { intent: data?.intent, fastPathId: data?.fastPathId, source: data?.source });
  add(checks, "replenishment route and card", data?.ui?.route === "/stock/replenishment"
    && data?.cards?.length === 1 && card?.type === "replenishment"
    && isText(card?.summary) && Array.isArray(card?.items) && card.items.length > 0,
  { route: data?.ui?.route, cardType: card?.type, items: card?.items?.length });
  add(checks, "actionable CTA", isText(card?.ctaLabel) && card?.ctaRoute === data?.ui?.route
    && card?.cta?.label === card?.ctaLabel && card?.cta?.route === card?.ctaRoute
    && Array.isArray(data?.writeRequests) && data.writeRequests.length === 0,
  { label: card?.ctaLabel, route: card?.ctaRoute });
});

await runCase("TG-AI-CAP-PRICES", { group: "capability-cards", source: ["AI-10"] }, async (checks) => {
  const reply = await ask("Which prices should I review?", `${runId}-prices`);
  const data = reply.data;
  const card = data?.cards?.[0];
  add(checks, "http/code", reply.status === 200 && reply.payload?.code === 0);
  add(checks, "pricing workflow and card", data?.intent === "navigate"
    && data?.ui?.route === "/stock/price-suggestions" && card?.type === "pricing"
    && card?.items?.length > 0 && card.items.every((item) => isText(item.label)),
  { route: data?.ui?.route, type: card?.type, items: card?.items?.length });
  add(checks, "actionable CTA", isText(card?.ctaLabel) && card?.ctaRoute === data?.ui?.route
    && card?.cta?.route === card?.ctaRoute && data?.writeRequests?.length === 0,
  { label: card?.ctaLabel, route: card?.ctaRoute });
});

await runCase("TG-AI-CAP-WINE", { group: "capability-cards", source: ["AI-10"] }, async (checks) => {
  const reply = await ask("Recommend a red wine under $30", `${runId}-wine`, "auto", "standard", 45000);
  const data = reply.data;
  const card = data?.cards?.[0];
  add(checks, "http/code", reply.status === 200 && reply.payload?.code === 0,
    { status: reply.status, code: reply.payload?.code });
  add(checks, "sommelier workflow and in-stock budget cards", data?.intent === "navigate"
    && data?.ui?.route === "/sommelier" && card?.type === "sommelier"
    && Array.isArray(card.items) && card.items.length > 0 && card.items.every((item) =>
      Number.isFinite(Number(item.price)) && Number(item.price) <= 30
        && Number(item.stockQuantity) > 0 && isText(item.name)),
  { route: data?.ui?.route, items: card?.items?.map((item) => ({ name: item.name, price: item.price, stock: item.stockQuantity })) });
  add(checks, "actionable CTA and read-only", isText(card?.ctaLabel)
    && card?.ctaRoute?.startsWith("/recommend?") && data?.writeRequests?.length === 0,
  { label: card?.ctaLabel, route: card?.ctaRoute });
});

await runCase("TG-AI-CAP-WEEK", { group: "capability-cards", source: ["AI-10"] }, async (checks) => {
  const reply = await ask("Show me this week's sales performance", `${runId}-week`, "auto", "standard", 45000);
  const data = reply.data;
  const row = data?.table?.rows?.[0];
  add(checks, "http/code", reply.status === 200 && reply.payload?.code === 0);
  add(checks, "this week sales report", data?.intent === "report_sales" && isText(data?.answer)
    && data?.reportPeriodFrom === monday && data?.reportPeriodTo === today
    && data?.reportTimeZone === "Australia/Melbourne" && Number.isInteger(data?.reportId),
  { intent: data?.intent, from: data?.reportPeriodFrom, to: data?.reportPeriodTo, reportId: data?.reportId });
  const native = await nativeOverview(monday, today);
  add(checks, "matches native ledger and opportunities brief", native.payload?.code === 0
    && near(row?.grossSales, native.payload?.data?.grossSales) && row?.transactions === native.payload?.data?.transactions
    && (!opportunities || opportunities.reportPeriodFrom !== monday || opportunities.reportPeriodTo !== today
      || (near(opportunities.sales?.revenue, row?.grossSales) && opportunities.sales?.transactions === row?.transactions)),
  { row: row ? { grossSales: row.grossSales, transactions: row.transactions } : null,
    native: native.payload?.data ? { grossSales: native.payload.data.grossSales, transactions: native.payload.data.transactions } : null,
    opportunities: opportunities?.sales ?? null });
});

await runCase("TG-AI-HIST-CARDS", { group: "history", source: ["AI-10", "AI-16"] }, async (checks) => {
  const list = await api("/api/ai/threads");
  const row = list.payload?.data?.find((item) => item.sessionKey === state.restock?.threadId);
  const detail = row ? await api(`/api/ai/threads/${row.id}`) : { status: 0, payload: null };
  const messages = detail.payload?.data?.messages ?? [];
  const assistant = messages.find((message) => message.role === "assistant");
  add(checks, "restock conversation listed", Boolean(row));
  add(checks, "card restored from history", messages.length === 2 && assistant?.intent === "navigate"
    && assistant?.text === state.restock?.answer && assistant?.cards?.length === 1
    && assistant.cards[0].type === "replenishment" && assistant.cards[0].ctaLabel === state.restock?.card?.ctaLabel,
  { messages: messages.length, intent: assistant?.intent, cards: assistant?.cards?.length });
});

const zhFixture = path.join(root, "scripts/fixtures/ai-transcription/sales-question-zh.wav");
const enFixture = path.join(root, "scripts/fixtures/ai-transcription/sales-question-en.wav");
await runCase("TG-AI-VOICE-ZH-22", { group: "voice", source: ["AI-22"] }, async (checks) => {
  if (config?.transcriptionAvailable !== true) return { skip: "transcriptionUnavailable" };
  const response = await transcriptForm([
    { name: "file", value: fs.readFileSync(zhFixture), filename: "sales-question-zh.wav", mime: "audio/wav" },
    { name: "lang", value: "zh-CN" },
  ]);
  if (response.status === 200 && isTransientProviderStatus(response.payload)) return { skip: "providerCapacity" };
  add(checks, "audio endpoint accepts Chinese WAV", response.status === 200 && response.payload?.code === 0
    && isText(response.payload?.data?.text) && /营业额|销售额|销售/.test(response.payload.data.text),
  { status: response.status, code: response.payload?.code, text: response.payload?.data?.text ?? null, ms: response.ms });
});
await runCase("TG-AI-VOICE-EN-22", { group: "voice", source: ["AI-22"] }, async (checks) => {
  if (config?.transcriptionAvailable !== true) return { skip: "transcriptionUnavailable" };
  const response = await transcriptForm([
    { name: "file", value: fs.readFileSync(enFixture), filename: "sales-question-en.wav", mime: "audio/wav" },
    { name: "lang", value: "en-AU" },
  ]);
  if (response.status === 200 && isTransientProviderStatus(response.payload)) return { skip: "providerCapacity" };
  add(checks, "audio endpoint accepts English WAV", response.status === 200 && response.payload?.code === 0
    && isText(response.payload?.data?.text) && /sales|revenue|turnover|takings/i.test(response.payload.data.text),
  { status: response.status, code: response.payload?.code, text: response.payload?.data?.text ?? null, ms: response.ms });
});
await runCase("TG-AI-VOICE-BAD-23", { group: "voice", source: ["AI-23"] }, async (checks) => {
  const empty = await transcriptForm([
    { name: "file", value: new Uint8Array(), filename: "empty.wav", mime: "audio/wav" },
    { name: "lang", value: "zh-CN" },
  ]);
  add(checks, "empty upload is a controlled error", empty.status === 200 && empty.payload?.code === 40010
    && isText(empty.payload?.message), { status: empty.status, code: empty.payload?.code });
  const text = await transcriptForm([
    { name: "file", value: new TextEncoder().encode("not audio"), filename: "not-audio.txt", mime: "text/plain" },
    { name: "lang", value: "en-AU" },
  ]);
  add(checks, "non-audio upload is a controlled error", text.status === 200 && text.payload?.code === 40013
    && isText(text.payload?.message), { status: text.status, code: text.payload?.code });
});

await runCase("TG-AI-NEWCHAT-06", { group: "continuity", source: ["AI-06"] }, async (checks) => {
  const reply = await ask("And the average ticket?", `${runId}-new`);
  const data = reply.data;
  add(checks, "new chat request succeeds", reply.status === 200 && reply.payload?.code === 0 && isText(data?.answer));
  add(checks, "new thread does not inherit the old conversation period",
    !(data?.reportPeriodFrom === yesterday && data?.reportPeriodTo === yesterday),
    { intent: data?.intent, from: data?.reportPeriodFrom, to: data?.reportPeriodTo, fastPathId: data?.fastPathId });
  add(checks, "new snapshot when it is a report", !data?.table || Number.isInteger(data?.reportId));
});

await runCase("TG-AI-METRICS-02", { group: "home-bootstrap", source: ["AI-17"] }, async (checks) => {
  const response = await api("/api/ai/metrics?hours=24");
  const summary = response.payload?.data?.summary ?? {};
  add(checks, "metrics reflect new assistant traffic", response.status === 200 && response.payload?.code === 0
    && summary.requests > (state.metricsBefore ?? 0),
  { before: state.metricsBefore, after: summary.requests });
  add(checks, "traffic remains allowed", summary.rejected >= 0 && summary.allowed >= 0
    && summary.allowed + summary.rejected === summary.requests);
});

const counts = results.reduce((out, row) => {
  out[row.status] = (out[row.status] ?? 0) + 1;
  out.checks += row.checks.length;
  out.failedChecks += row.checks.filter((check) => !check.ok).length;
  return out;
}, { PASS: 0, FAIL: 0, SKIP: 0, checks: 0, failedChecks: 0 });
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
const report = {
  generatedAt: new Date().toISOString(),
  runId,
  target: base,
  runtime: version,
  today,
  yesterday,
  monday,
  environment: {
    enabled: config?.enabled ?? null,
    assistantAvailable: config?.assistantAvailable ?? null,
    transcriptionAvailable: config?.transcriptionAvailable ?? null,
  },
  summary: counts,
  latency: {
    methodology: "Client wall clock from immediately before POST /api/ai/assistant through the complete JSON response; authenticated sequential tg_mini_app requests, no retries.",
    allRequests: summarizeLatency(assistantLatencySamples),
    samples: assistantLatencySamples,
  },
  results,
};
fs.mkdirSync(outputDir, { recursive: true });
const outputPath = path.join(outputDir, "report.json");
fs.writeFileSync(outputPath, `${JSON.stringify(report, null, 2)}\n`);
console.log(`SUMMARY ${JSON.stringify(counts)}`);
console.log(`REPORT ${outputPath}`);
if (counts.FAIL > 0) process.exitCode = 1;
