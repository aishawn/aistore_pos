const MAX_CELL_LENGTH = 180;

export function sanitizeOrithosRoute(route) {
  if (typeof route !== "string") return null;
  const value = route.trim();
  if (!value || value.length > 512 || !value.startsWith("/") || value.startsWith("//")) return null;
  if (value.includes("\\") || /[\u0000-\u001f\u007f]/.test(value)) return null;
  try {
    const parsed = new URL(value, "https://route-check.orithos.com.au");
    if (parsed.origin !== "https://route-check.orithos.com.au") return null;
    return `${parsed.pathname}${parsed.search}${parsed.hash}`;
  } catch {
    return null;
  }
}

export function greetingName(name) {
  const raw = String(name || "").trim();
  if (!raw) return "";
  const first = raw.split(/\s+/)[0];
  return first.length > 24 ? first.slice(0, 24) : first;
}

export function initialFor(name, fallback = "O") {
  const ch = String(name || "").trim().charAt(0);
  return ch ? ch.toUpperCase() : fallback;
}

export function columnLabel(column) {
  const label = String(column ?? "")
    .replace(/_/g, " ")
    .replace(/([a-z0-9])([A-Z])/g, "$1 $2")
    .trim();
  if (!label) return "—";
  return label.charAt(0).toUpperCase() + label.slice(1);
}

export function formatCell(value, locale = "en") {
  if (value === null || value === undefined || value === "") return "—";
  if (typeof value === "number" && Number.isFinite(value)) {
    return new Intl.NumberFormat(locale === "zh" ? "zh-CN" : "en-AU", {
      maximumFractionDigits: 2,
    }).format(value);
  }
  if (typeof value === "boolean") return value ? "Yes" : "No";
  if (Array.isArray(value)) {
    return truncate(value.map((v) => (v && typeof v === "object" ? JSON.stringify(v) : String(v))).join(", "));
  }
  if (typeof value === "object") {
    const parts = [];
    for (const [key, inner] of Object.entries(value)) {
      if (inner === null || inner === undefined || inner === "") continue;
      if (Array.isArray(inner) || typeof inner === "object") continue;
      parts.push(`${columnLabel(key)}: ${String(inner)}`);
      if (parts.length === 4) break;
    }
    return truncate(parts.join(" · ") || "—");
  }
  return truncate(String(value));
}

function truncate(value) {
  return value.length > MAX_CELL_LENGTH ? `${value.slice(0, MAX_CELL_LENGTH - 1)}…` : value;
}

export function formatAsOf(value, timeZone, locale = "en") {
  if (!value) return "";
  const raw = String(value);
  // Date-only values are already unambiguous business dates; keep them as supplied.
  if (/^\d{4}-\d{2}-\d{2}$/.test(raw)) return raw;
  const date = new Date(raw);
  if (Number.isNaN(date.getTime())) return raw;
  try {
    return new Intl.DateTimeFormat(locale === "zh" ? "zh-CN" : "en-AU", {
      day: "numeric",
      month: "short",
      year: "numeric",
      hour: "numeric",
      minute: "2-digit",
      ...(timeZone ? { timeZone } : {}),
    }).format(date);
  } catch {
    return raw;
  }
}

export function cardItemLines(item) {
  if (!item || typeof item !== "object" || Array.isArray(item)) {
    return { title: formatCell(item), details: [] };
  }
  const titleKeys = ["name", "title", "label", "productName", "product", "description"];
  let title = "";
  let titleKey = "";
  for (const key of titleKeys) {
    if (item[key] !== null && item[key] !== undefined && String(item[key]).trim()) {
      title = String(item[key]);
      titleKey = key;
      break;
    }
  }
  const details = [];
  for (const [key, value] of Object.entries(item)) {
    if (key === titleKey) continue;
    if (value === null || value === undefined || value === "") continue;
    if (Array.isArray(value) || typeof value === "object") continue;
    details.push(`${columnLabel(key)}: ${formatCell(value)}`);
    if (details.length === 3) break;
  }
  return { title: title || "Item", details };
}

export function storageSafeResponse(data) {
  if (!data || typeof data !== "object") return null;
  const finiteNumber = (value) => (typeof value === "number" && Number.isFinite(value) ? value : null);
  const finiteInteger = (value) => (typeof value === "number" && Number.isFinite(value) ? Math.trunc(value) : null);
  const textValue = (value) => (value == null ? null : String(value));
  const table = data.table && Array.isArray(data.table.columns) && Array.isArray(data.table.rows)
    ? {
      columns: data.table.columns.slice(0, 24).map(String),
      rows: data.table.rows.slice(0, 100).map((row) => (
        row && typeof row === "object" && !Array.isArray(row) ? row : {}
      )),
      totalRows: data.table.rows.length,
    }
    : null;

  const compactCards = (cards) => (Array.isArray(cards) ? cards.slice(0, 8).map((card) => {
    const rawCta = card.cta && typeof card.cta === "object" ? card.cta : {};
    const ctaRoute = sanitizeOrithosRoute(rawCta.route ?? card.ctaRoute);
    return {
      type: String(card.type || ""),
      title: String(card.title || ""),
      summary: card.summary ? String(card.summary) : null,
      status: card.status ? String(card.status) : null,
      emptyReason: card.emptyReason ? String(card.emptyReason) : null,
      items: Array.isArray(card.items) ? card.items.slice(0, 8) : [],
      source: card.source ? String(card.source) : null,
      generatedAt: card.generatedAt ? String(card.generatedAt) : null,
      retryable: Boolean(card.retryable),
      inventoryGapCount: finiteInteger(card.inventoryGapCount),
      supplierGapCount: finiteInteger(card.supplierGapCount),
      costGapCount: finiteInteger(card.costGapCount),
      recentDemandGapCount: finiteInteger(card.recentDemandGapCount),
      actionableItemCount: finiteInteger(card.actionableItemCount),
      toOrderUnits: finiteNumber(card.toOrderUnits),
      urgentStockoutCount: finiteInteger(card.urgentStockoutCount),
      cta: ctaRoute ? {
        label: rawCta.label || card.ctaLabel ? String(rawCta.label || card.ctaLabel).slice(0, 120) : null,
        route: ctaRoute,
      } : null,
    };
  }) : []);

  const rawUi = data.ui && typeof data.ui === "object" ? data.ui : null;
  const uiRoute = sanitizeOrithosRoute(rawUi?.route);
  const ui = uiRoute || rawUi?.view ? {
    view: rawUi?.view ? String(rawUi.view).slice(0, 64) : null,
    route: uiRoute,
  } : null;

  const parts = Array.isArray(data.parts) ? data.parts.slice(0, 6).map((part) => ({
    index: Number.isFinite(part.index) ? part.index : 0,
    question: String(part.question || ""),
    answer: String(part.answer || ""),
    failed: Boolean(part.failed),
    cards: compactCards(part.cards),
    table: part.table && Array.isArray(part.table.columns) && Array.isArray(part.table.rows)
      ? {
        columns: part.table.columns.slice(0, 24).map(String),
        rows: part.table.rows.slice(0, 50),
        totalRows: part.table.rows.length,
      }
      : null,
    intent: textValue(part.intent),
    reportId: finiteInteger(part.reportId),
    source: textValue(part.source),
    dataAsOf: textValue(part.dataAsOf),
    dataSource: textValue(part.dataSource),
    storeScope: textValue(part.storeScope),
    reportTimeZone: textValue(part.reportTimeZone),
    reportPeriodFrom: textValue(part.reportPeriodFrom),
    reportPeriodTo: textValue(part.reportPeriodTo),
    reportDataStatus: textValue(part.reportDataStatus),
    })) : [];

  // Only the small capability-wait contract is kept. It lets a restored
  // waiting card explain the 90-day history wait without trusting arbitrary
  // server strings as markup or code.
  const slots = {};
  const rawSlots = data.slots && typeof data.slots === "object" ? data.slots : {};
  for (const key of ["blockedCapability", "waitStage", "waitMinutesMin", "waitMinutesMax", "salesCoverageDays", "targetCoverageDays"]) {
    if (rawSlots[key] != null) slots[key] = String(rawSlots[key]).slice(0, 64);
  }

  const suggestedFollowUps = Array.isArray(data.suggestedFollowUps)
    ? data.suggestedFollowUps
      .map((item) => String(item == null ? "" : item).trim())
      .filter(Boolean)
      .slice(0, 4)
      .map((item) => item.slice(0, 200))
    : [];

  return {
    threadId: data.threadId ? String(data.threadId) : null,
    answer: String(data.answer || ""),
    intent: data.intent ? String(data.intent) : null,
    ui,
    table,
    cards: compactCards(data.cards),
    parts,
    slots,
    writeRequests: Array.isArray(data.writeRequests) ? data.writeRequests.slice(0, 6).map(String) : [],
    dataAsOf: data.dataAsOf ? String(data.dataAsOf) : null,
    dataSource: data.dataSource ? String(data.dataSource) : null,
    storeScope: data.storeScope ? String(data.storeScope) : null,
    reportId: finiteInteger(data.reportId),
    source: textValue(data.source),
    assistantMessageId: finiteInteger(data.assistantMessageId),
    clarificationRequired: Boolean(data.clarificationRequired),
    clarifyingQuestion: data.clarifyingQuestion ? String(data.clarifyingQuestion).slice(0, 500) : null,
    suggestedFollowUps,
    reportTimeZone: data.reportTimeZone ? String(data.reportTimeZone) : null,
    reportPeriodFrom: data.reportPeriodFrom ? String(data.reportPeriodFrom) : null,
    reportPeriodTo: data.reportPeriodTo ? String(data.reportPeriodTo) : null,
    reportDataStatus: data.reportDataStatus ? String(data.reportDataStatus) : null,
  };
}
