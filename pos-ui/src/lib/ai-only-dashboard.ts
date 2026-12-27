import type { AiManagerDailyBriefCard } from "./api.ts";

/** The fields the AI-only pulse reads from /api/reports/native-overview. */
export type AiOnlyOverviewLike = {
  revenue?: number | string | null;
  grossProfit?: number | string | null;
  transactions?: number | string | null;
  averageSale?: number | string | null;
};

export type AiOnlyMetric = {
  key: "takings" | "sales" | "averageSale" | "grossProfit";
  label: string;
  display: string;
  changePct: number | null;
  available: boolean;
  hint: string;
  askQuestion: string;
};

export type ComparisonPeriod = {
  from: string;
  to: string;
  priorFrom: string;
  priorTo: string;
  days: number;
};

const DAY_MS = 24 * 60 * 60 * 1000;

function numeric(value: number | string | null | undefined): number | null {
  if (value === null || value === undefined || value === "") return null;
  const number = Number(value);
  return Number.isFinite(number) ? number : null;
}

/** Money shown to a person; explicit null is never replaced with zero. */
export function aiOnlyMoney(value: number | string | null | undefined): string {
  const number = numeric(value);
  if (number === null) return "Not available";
  return new Intl.NumberFormat("en-AU", {
    style: "currency",
    currency: "AUD",
    maximumFractionDigits: 2,
  }).format(number);
}

export function aiOnlyNumber(value: number | string | null | undefined): string {
  const number = numeric(value);
  if (number === null) return "—";
  return new Intl.NumberFormat("en-AU", { maximumFractionDigits: 0 }).format(number);
}

/**
 * Anchor a rolling period on the latest recorded business date. The second
 * window is the immediately preceding equal-length window. UTC is used only
 * for calendar arithmetic on an already store-local date.
 */
export function comparisonPeriod(lastBusinessDate: string, days = 7): ComparisonPeriod | null {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(lastBusinessDate) || days < 1) return null;
  const end = new Date(`${lastBusinessDate}T00:00:00Z`);
  if (!Number.isFinite(end.getTime())) return null;
  const iso = (date: Date) => date.toISOString().slice(0, 10);
  const from = new Date(end.getTime() - (days - 1) * DAY_MS);
  const priorTo = new Date(from.getTime() - DAY_MS);
  const priorFrom = new Date(priorTo.getTime() - (days - 1) * DAY_MS);
  return { from: iso(from), to: iso(end), priorFrom: iso(priorFrom), priorTo: iso(priorTo), days };
}

/** A null prior figure cannot produce a percentage; it is not treated as zero. */
export function changePct(current: number | string | null | undefined, prior: number | string | null | undefined): number | null {
  const now = numeric(current);
  const before = numeric(prior);
  if (now === null || before === null || before === 0) return null;
  return Math.round(((now - before) / Math.abs(before)) * 1000) / 10;
}

function metricQuestion(label: string, pct: number | null, days: number): string {
  if (pct === null) {
    return `What is driving ${label.toLowerCase()} in the latest ${days} recorded days? Explain what the data can and cannot tell me.`;
  }
  const direction = pct >= 0 ? "up" : "down";
  return `Why is ${label.toLowerCase()} ${direction} ${Math.abs(pct).toFixed(1)}% versus the previous ${days} recorded days, and what is driving it?`;
}

function metric(
  key: AiOnlyMetric["key"],
  label: string,
  current: number | string | null | undefined,
  prior: number | string | null | undefined,
  days: number,
  display: (value: number | string | null | undefined) => string,
  hint: string,
): AiOnlyMetric {
  const currentValue = numeric(current);
  const priorValue = numeric(prior);
  // A current figure is useful on its own. Only its comparison needs a prior.
  const available = currentValue !== null;
  const pct = available && priorValue !== null ? changePct(currentValue, priorValue) : null;
  return {
    key,
    label,
    display: available ? display(currentValue) : "Not available",
    changePct: pct,
    available,
    hint,
    askQuestion: metricQuestion(label, pct, days),
  };
}

/**
 * Four comparable headline figures. The gross-profit card deliberately shows
 * "Not available" rather than inferring a margin when cost data is missing.
 */
export function buildAiOnlyMetrics(
  current: AiOnlyOverviewLike,
  prior: AiOnlyOverviewLike,
  days = 7,
): AiOnlyMetric[] {
  return [
    metric("takings", "Takings", current.revenue, prior.revenue, days, aiOnlyMoney, "incl. GST · net sales recorded"),
    metric("sales", "Sales", current.transactions, prior.transactions, days, aiOnlyNumber, "completed transactions"),
    metric("averageSale", "Average sale", current.averageSale, prior.averageSale, days, aiOnlyMoney, "per transaction"),
    metric("grossProfit", "Gross profit", current.grossProfit, prior.grossProfit, days, aiOnlyMoney, "after recorded cost, before operating costs"),
  ];
}

/** Assistant links queue a question for automatic send once the assistant is ready. */
export function aiOnlyAskHref(question: string, attentionCardId?: string): string {
  const href = `/assistant?ask=${encodeURIComponent(question.slice(0, 1500))}`;
  const cardId = attentionCardId?.trim();
  return cardId ? `${href}&attentionCardId=${encodeURIComponent(cardId.slice(0, 160))}` : href;
}

/** Read the queued question from an AI-only assistant link; a chat-history link wins. */
export function aiOnlyDraftFromSearch(search: string): string | null {
  const params = new URLSearchParams(search);
  if (params.has("chat")) return null;
  const draft = params.get("ask")?.trim();
  return draft ? draft.slice(0, 2000) : null;
}

/**
 * The structured review-card context sent with an AI Today question. The backend uses only the
 * id to load the signed-in store's stored card evidence; client-supplied evidence is never used.
 */
export function aiOnlyAttentionCardIdFromSearch(search: string): string | null {
  const params = new URLSearchParams(search);
  if (params.has("chat")) return null;
  const cardId = params.get("attentionCardId")?.trim();
  return cardId ? cardId.slice(0, 160) : null;
}

/**
 * A coverage figure for display. Truncate instead of rounding so a value below the verification
 * threshold can never be shown as a reassuring "100%".
 */
export function aiOnlyCoveragePercent(coverage: number): string {
  if (!Number.isFinite(coverage)) return "";
  const percent = Math.max(0, Math.min(100, coverage * 100));
  const truncated = Math.floor(percent * 100 + 1e-7) / 100;
  return `${truncated.toLocaleString("en-AU", { maximumFractionDigits: 2 })}%`;
}

/**
 * The AI-only assistant header reuses the POS daily-brief entry, but only while
 * the store has active AI access. The brief GET can generate content, so it must
 * stay gated the same way as the AI-only Today page (which mounts it only for
 * an active trial). POS mode does not use this gate.
 */
export function aiOnlyDailyBriefVisible(
  state: { trial?: { status?: string | null } | null } | null | undefined,
): boolean {
  return state?.trial?.status === "TRIAL";
}

/** A contextual, editable question for an attention item; never an action command. */
export function attentionAskQuestion(
  card: Pick<AiManagerDailyBriefCard, "type" | "titleEn" | "summaryEn" | "productName">,
): string {
  const subject = card.productName ? `${card.titleEn} — ${card.productName}` : card.titleEn;
  return `${subject}. ${card.summaryEn} What should I do next, and what in my store data supports that?`.slice(0, 900);
}

export const ATTENTION_LABELS: Record<string, string> = {
  INVENTORY_DATA_QUALITY: "Inventory data quality",
  NEGATIVE_STOCK: "Negative stock",
  RECENT_SALES_NO_STOCK: "Sales with no stock",
  SUPPLIER_DATA_MISSING: "Supplier details",
  COST_DATA_MISSING: "Cost data",
  STORE_GROSS_PROFIT: "Gross profit",
  STORE_REVENUE_TREND: "Takings",
  COST_ABOVE_PRICE: "Cost above pricing basis",
  REFUND_ANOMALY: "Refunds",
  EXPIRING_STOCK: "Expiring batches",
};

export function attentionLabel(type: string): string {
  return ATTENTION_LABELS[type] ?? "Store check";
}
