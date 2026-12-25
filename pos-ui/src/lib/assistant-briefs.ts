import {
  formatReplenishmentRange,
  formatReplenishmentTimestamp,
  replenishmentTimeZoneLabel,
} from "./assistant-replenishment.ts";

/** Shared, display-ready provenance for assistant answer templates. */
export interface BriefMetaInput {
  chinese: boolean;
  dataSourceLabel?: string | null;
  storeLabel?: string | null;
  periodFrom?: string | null;
  periodTo?: string | null;
  timeZone?: string | null;
  dataAsOf?: string | null;
}

export interface BriefMeta {
  chinese: boolean;
  sourceLabel: string | null;
  storeLabel: string | null;
  periodLabel: string | null;
  timestampRaw: string | null;
  timestampLabel: string | null;
  timeZoneRaw: string | null;
  timeZoneLabel: string | null;
}

function datePart(value: string | null | undefined): string | null {
  return value?.match(/^\d{4}-\d{2}-\d{2}/)?.[0] ?? null;
}

export function buildBriefMeta(input: BriefMetaInput): BriefMeta {
  const periodFrom = datePart(input.periodFrom);
  const periodTo = datePart(input.periodTo);
  const timeZoneRaw = input.timeZone?.trim() || null;
  const timestampRaw = input.dataAsOf?.trim() || null;
  return {
    chinese: input.chinese,
    sourceLabel: input.dataSourceLabel?.trim() || null,
    storeLabel: input.storeLabel?.trim() || null,
    periodLabel: formatReplenishmentRange(periodFrom, periodTo, input.chinese),
    timestampRaw,
    timestampLabel: timestampRaw ? formatReplenishmentTimestamp(timestampRaw, timeZoneRaw, input.chinese) : null,
    timeZoneRaw,
    timeZoneLabel: replenishmentTimeZoneLabel(timeZoneRaw, input.chinese),
  };
}

export function formatAud(value: number): string {
  return `A$${new Intl.NumberFormat("en-AU", {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  }).format(value)}`;
}

function numeric(value: unknown): number | null {
  if (typeof value === "number") return Number.isFinite(value) ? value : null;
  if (typeof value !== "string") return null;
  const normalized = value.replace(/[,$\s]/g, "").replace(/^AUD/i, "");
  if (!normalized) return null;
  const parsed = Number(normalized);
  return Number.isFinite(parsed) ? parsed : null;
}

function integer(value: unknown): number | null {
  const parsed = numeric(value);
  return parsed === null ? null : Math.round(parsed);
}

/* -------------------------------------------------------------------------- */
/* Sales                                                                      */
/* -------------------------------------------------------------------------- */

export interface SalesSummaryView {
  chinese: boolean;
  title: string;
  kind: "sales_brief" | "sales_report";
  revenue: number;
  transactions: number | null;
  profit: { amount: number | null; note: string | null } | null;
  note: string | null;
  meta: BriefMeta;
}

export function parseSalesBrief(
  input: BriefMetaInput & { title: string; summary?: string | null },
): SalesSummaryView | null {
  const summary = (input.summary ?? "").replace(/\r\n/g, "\n").trim();
  if (!summary) return null;
  const revenueMatch = /(?:净销售额|Net sales)\s*(?:AUD|A\$|AU\$|\$)?\s*([\d,]+(?:\.\d+)?)/i.exec(summary);
  const revenue = revenueMatch ? numeric(revenueMatch[1]) : null;
  if (revenue === null) return null;
  // Prefetched operations snapshots are built from a canonical English question.
  // Read both languages regardless of the current UI locale, then render labels in that locale.
  const transactions = numeric(/([\d,]+)\s*(?:笔交易|笔销售)/.exec(summary)?.[1])
    ?? numeric(/([\d,]+)\s+(?:sales(?:\s+transactions)?|transactions)\b/i.exec(summary)?.[1]);
  const rawNote = /包含已退销售金额[^。]*。/.exec(summary)?.[0]
    ?? /Net sales include refunds and applicable GST\./i.exec(summary)?.[0]
    ?? null;
  const note = rawNote && input.chinese && /^Net sales include/i.test(rawNote)
    ? "包含已退销售金额，含适用 GST。"
    : rawNote;
  return {
    chinese: input.chinese,
    title: input.title,
    kind: "sales_brief",
    revenue,
    transactions,
    profit: null,
    note,
    meta: buildBriefMeta(input),
  };
}

export interface SalesReportInput extends BriefMetaInput {
  answer?: string | null;
  table?: { columns: string[]; rows: Record<string, unknown>[] } | null;
  intent?: string | null;
}

export function parseSalesReportBrief(input: SalesReportInput): SalesSummaryView | null {
  if (input.intent && input.intent !== "report_sales") return null;
  const rows = input.table?.rows;
  if (!rows || rows.length !== 1) return null;
  const row = rows[0];
  const answer = (input.answer ?? "").replace(/\r\n/g, "\n");
  const revenue = numeric(row.sales ?? row.Sales ?? row.netSales ?? row.grossSales ?? row.revenue)
    ?? numeric(input.chinese
      ? /(?:营业额|销售额|净销售额)\s*(?:AUD|A\$|AU\$|\$)?\s*([\d,]+(?:\.\d+)?)/i.exec(answer)?.[1]
      : /(?:sales|revenue)\s*(?:AUD|A\$|AU\$|\$)?\s*([\d,]+(?:\.\d+)?)/i.exec(answer)?.[1]);
  if (revenue === null) return null;
  const transactions = integer(row.transactions ?? row.Transactions)
    ?? numeric(input.chinese
      ? /(?:基于\s*)?([\d,]+)\s*笔(?:销售)?交易/.exec(answer)?.[1]
      : /across\s+([\d,]+)\s+(?:sales\s+)?transactions/i.exec(answer)?.[1])
    ?? null;
  const profitAmount = numeric(row.grossProfit ?? row.gross_profit ?? row.GrossProfit);
  let profitNote: string | null;
  if (profitAmount !== null) {
    profitNote = input.chinese ? "税前营业额 − 成本" : "Pre-tax sales − cost";
  } else {
    profitNote = (input.chinese
      ? /毛利暂不可用[，,：:]?\s*([^。\n]+)/.exec(answer)?.[1]
      : /gross profit (?:is unavailable|unavailable)[,:]?\s*([^.\n]+)/i.exec(answer)?.[1])?.trim() || null;
  }
  const refundTransactions = integer(row.refundTransactions ?? row.refund_transactions);
  const refundNote = refundTransactions && refundTransactions > 0
    ? input.chinese
      ? `含 ${refundTransactions} 笔退款交易。`
      : `Includes ${refundTransactions} refund transaction${refundTransactions === 1 ? "" : "s"}.`
    : null;
  return {
    chinese: input.chinese,
    title: input.chinese ? "销售快报" : "Sales snapshot",
    kind: "sales_report",
    revenue,
    transactions,
    profit: { amount: profitAmount, note: profitNote },
    note: refundNote,
    meta: buildBriefMeta(input),
  };
}

/* -------------------------------------------------------------------------- */
/* Pricing review                                                             */
/* -------------------------------------------------------------------------- */

export interface PricingItemView {
  name: string;
  currentPrice: number | null;
  suggestedPrice: number | null;
  status: string | null;
  deltaPct: number | null;
}

export interface PricingBriefView {
  chinese: boolean;
  title: string;
  targetMarginPct: number | null;
  items: PricingItemView[];
  guardrail: string;
  meta: BriefMeta;
}

export function parsePricingBrief(
  input: BriefMetaInput & { title: string; summary?: string | null; itemLabels?: string[] },
): PricingBriefView | null {
  const summary = (input.summary ?? "").replace(/\r\n/g, "\n").trim();
  const targetMarginPct = input.chinese
    ? numeric(/目标净毛利约\s*(\d+)%/.exec(summary)?.[1])
    : numeric(/target\s*≈\s*(\d+)%\s*net margin/i.exec(summary)?.[1]);
  const items: PricingItemView[] = [];
  for (const rawLabel of input.itemLabels ?? []) {
    const label = rawLabel.trim();
    if (!label) continue;
    const separator = label.indexOf(" — ");
    const name = (separator >= 0 ? label.slice(0, separator) : label).trim();
    const remainder = separator >= 0 ? label.slice(separator + 3).trim() : "";
    if (!name) continue;
    const change = /(?:A?\$)?\s*([\d,]+(?:\.\d+)?)\s*→\s*(?:建议\s*|suggest\s*)?(?:A?\$)?\s*([\d,]+(?:\.\d+)?)/i.exec(remainder);
    if (change) {
      const currentPrice = numeric(change[1]);
      const suggestedPrice = numeric(change[2]);
      const deltaPct = currentPrice && currentPrice > 0 && suggestedPrice !== null
        ? Math.round(((suggestedPrice - currentPrice) / currentPrice) * 100)
        : null;
      items.push({ name, currentPrice, suggestedPrice, status: null, deltaPct });
      continue;
    }
    const withStatus = /^(?:A?\$)?\s*([\d,]+(?:\.\d+)?)\s*(?:[（(]([^）)]+)[）)])?$/.exec(remainder);
    if (withStatus) {
      items.push({
        name,
        currentPrice: numeric(withStatus[1]),
        suggestedPrice: null,
        status: withStatus[2]?.trim() || null,
        deltaPct: null,
      });
      continue;
    }
    if (remainder) {
      items.push({ name, currentPrice: null, suggestedPrice: null, status: remainder, deltaPct: null });
    } else {
      items.push({ name, currentPrice: null, suggestedPrice: null, status: null, deltaPct: null });
    }
  }
  if (!items.length) return null;
  return {
    chinese: input.chinese,
    title: input.title,
    targetMarginPct,
    items,
    guardrail: input.chinese
      ? "按本店成本、税率与目标净毛利计算，不含竞品或市场价；任何改价都需员工在页面确认。"
      : "Based on store cost, tax and target net margin — not market prices. Staff confirm any price change on the page.",
    meta: buildBriefMeta(input),
  };
}

/* -------------------------------------------------------------------------- */
/* Recommendations                                                            */
/* -------------------------------------------------------------------------- */

export interface RecommendationItemView {
  name: string;
  badge: string;
  price: number | null;
  stock: "in" | "out" | null;
  stockQuantity: number | null;
  matchPct: number | null;
  tags: string[];
  note: string | null;
  saleQuantity: number | null;
}

export interface RecommendationBriefView {
  chinese: boolean;
  kind: "wine" | "grocery";
  title: string;
  subtitle: string | null;
  items: RecommendationItemView[];
}

function stringValue(value: unknown): string | null {
  return typeof value === "string" && value.trim() ? value.trim() : null;
}

function wineTypeLabel(value: string | null, chinese: boolean): string | null {
  if (!value) return null;
  const labels: Record<string, [string, string]> = {
    red: ["红葡萄酒", "Red wine"],
    white: ["白葡萄酒", "White wine"],
    sparkling: ["起泡酒", "Sparkling"],
    champagne: ["香槟", "Champagne"],
    rose: ["桃红葡萄酒", "Rosé"],
    fortified: ["加强酒", "Fortified"],
  };
  return labels[value.toLowerCase()]?.[chinese ? 0 : 1] ?? value;
}

function categoryLabel(value: string | null, chinese: boolean): string | null {
  if (!value) return null;
  if (!chinese) return value.replaceAll("_", " ");
  const labels: Record<string, string> = {
    beer: "啤酒",
    spirits: "烈酒",
    soft_drinks: "软饮",
    snacks: "零食",
  };
  return labels[value.toLowerCase()] ?? value.replaceAll("_", " ");
}

function parseRecommendationLabel(label: string, chinese: boolean): RecommendationItemView | null {
  const parts = label.split(/\s+—\s+/).map((part) => part.trim()).filter(Boolean);
  if (!parts.length) return null;
  let badge = parts[0];
  let name: string;
  let rest: string;
  if (parts.length >= 2) {
    name = parts[1];
    rest = parts.slice(2).join(" — ");
  } else {
    badge = chinese ? "推荐" : "Pick";
    name = parts[0];
    rest = "";
  }
  const priceMatch = /A?\$\s*([\d,]+(?:\.\d+)?)/.exec(rest);
  return {
    name,
    badge,
    price: priceMatch ? numeric(priceMatch[1]) : null,
    stock: /缺货|out of stock/i.test(rest) ? "out" : null,
    stockQuantity: null,
    matchPct: null,
    tags: [],
    note: null,
    saleQuantity: null,
  };
}

export function parseRecommendationBrief(
  input: BriefMetaInput & {
    title: string;
    summary?: string | null;
    cardType: string;
    items?: Record<string, unknown>[];
  },
): RecommendationBriefView | null {
  const kind = input.cardType === "sommelier" ? "wine" : "grocery";
  const items: RecommendationItemView[] = [];
  for (const raw of input.items ?? []) {
    const label = stringValue(raw.label) ?? "";
    const parsedLabel = label ? parseRecommendationLabel(label, input.chinese) : null;
    const name = stringValue(raw.name) ?? parsedLabel?.name;
    if (!name) continue;
    const badge = stringValue(raw.badge) ?? parsedLabel?.badge ?? (input.chinese ? "推荐" : "Pick");
    const price = numeric(raw.price) ?? parsedLabel?.price ?? null;
    const stockQuantity = integer(raw.stockQuantity);
    const stock = stockQuantity === null
      ? parsedLabel?.stock ?? null
      : stockQuantity > 0 ? "in" : "out";
    const tagValues = kind === "wine"
      ? [wineTypeLabel(stringValue(raw.wineType), input.chinese), stringValue(raw.varietal)]
      : [categoryLabel(stringValue(raw.category), input.chinese)];
    const promotionName = stringValue(raw.promotionName);
    const promotionEndsAt = datePart(stringValue(raw.promotionEndsAt));
    const promotion = promotionName
      ? promotionEndsAt
        ? input.chinese ? `${promotionName}，截止 ${formatReplenishmentRange(promotionEndsAt, null, true)}` : `${promotionName}, ends ${formatReplenishmentRange(promotionEndsAt, null, false)}`
        : promotionName
      : null;
    const reason = stringValue(raw.reason);
    const note = promotion ?? reason;
    items.push({
      name,
      badge,
      price,
      stock,
      stockQuantity,
      matchPct: integer(raw.matchPct),
      tags: tagValues.filter((tag): tag is string => Boolean(tag)),
      note: note && note.length <= 140 ? note : null,
      saleQuantity: integer(raw.saleQuantity),
    });
  }
  if (!items.length) return null;
  return {
    chinese: input.chinese,
    kind,
    title: input.title,
    subtitle: input.summary?.trim() || null,
    items,
  };
}

/* -------------------------------------------------------------------------- */
/* Product catalogue count                                                    */
/* -------------------------------------------------------------------------- */

export interface ProductCountView {
  chinese: boolean;
  title: string;
  count: number;
  meta: BriefMeta;
}

export function parseProductCountBrief(
  input: BriefMetaInput & { title: string; summary?: string | null },
): ProductCountView | null {
  const summary = (input.summary ?? "").trim();
  if (!summary) return null;
  const rawCount = input.chinese
    ? /共有\s*([\d,]+)\s*个/.exec(summary)?.[1] ?? /([\d,]+)\s*个(?:可售)?商品/.exec(summary)?.[1]
    : /([\d,]+)\s+(?:sellable\s+)?(?:products?|items?)/i.exec(summary)?.[1];
  const count = integer(rawCount);
  if (count === null) return null;
  return {
    chinese: input.chinese,
    title: input.title,
    count,
    meta: buildBriefMeta(input),
  };
}

/* -------------------------------------------------------------------------- */
/* Report rankings                                                            */
/* -------------------------------------------------------------------------- */

export type RankingBriefKind = "product_units" | "product_revenue" | "category_units";

export interface RankingItemView {
  name: string;
  unitsSold: number | null;
  salesAmount: number | null;
}

export interface RankingBriefView {
  chinese: boolean;
  kind: RankingBriefKind;
  title: string;
  subtitle: string;
  items: RankingItemView[];
  meta: BriefMeta;
}

const RANKING_INTENTS: Record<string, RankingBriefKind> = {
  report_top_product: "product_units",
  report_top_product_revenue: "product_revenue",
  report_top_category: "category_units",
};

/**
 * A ranking report already arrives as a structured table and a narrative that
 * repeats the same rows. Build one display model from the table so the chat can
 * show the ranking once instead of rendering the list and a raw table together.
 */
export function parseRankingBrief(input: BriefMetaInput & {
  intent?: string | null;
  table?: { columns: string[]; rows: Record<string, unknown>[] } | null;
}): RankingBriefView | null {
  const kind = RANKING_INTENTS[input.intent ?? ""];
  if (!kind) return null;
  const rows = input.table?.rows ?? [];
  if (!rows.length) return null;
  const items: RankingItemView[] = [];
  for (const row of rows) {
    const name = stringValue(row.name) ?? stringValue(row.category);
    if (!name) continue;
    items.push({
      name,
      unitsSold: numeric(row.units_sold),
      salesAmount: numeric(row.sales_amount),
    });
  }
  if (!items.length) return null;
  const chinese = input.chinese;
  const title = kind === "category_units"
    ? chinese ? "品类销量排行" : "Top categories by units sold"
    : kind === "product_revenue"
      ? chinese ? "单品销售额排行" : "Top products by sales"
      : chinese ? "单品销量排行" : "Top products by units sold";
  const subtitle = kind === "product_revenue"
    ? chinese ? "按销售额排序，销售额含 GST。" : "Ranked by sales value; sales include GST."
    : chinese ? "按售出件数排序，销售额含 GST。" : "Ranked by units sold; sales values include GST.";
  return { chinese, kind, title, subtitle, items, meta: buildBriefMeta(input) };
}
