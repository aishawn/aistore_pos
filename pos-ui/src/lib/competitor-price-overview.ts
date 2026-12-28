import type {
  CompetitorPriceItem,
  CompetitorPriceQuote,
  CompetitorPriceSourceStatus,
  CompetitorReferenceTier,
} from "./competitor-prices";

export type OverviewFilterId = "all" | "gap" | "under" | "review" | "auto" | "noprice";
export type OverviewSortId = "sales" | "salesAsc" | "gap" | "gapAsc" | "name" | "nameDesc";

const DAY_MS = 86_400_000;

/** A gap inside ±5% counts as level with the market. */
export const GAP_DEAD_BAND_PCT = 0.05;
/** Flag threshold behind the Above/Below market filters and the red/blue chips. */
export const GAP_FLAG_PCT = 0.1;

export type ShadowEligibility = {
  eligible: boolean;
  reasons: string[];
};

/**
 * Shadow rule for a future high-confidence auto-verification. It never changes a
 * review state; the page only shows which pending quotes would qualify.
 */
export function shadowEligibility(item: CompetitorPriceItem, quote: CompetitorPriceQuote): ShadowEligibility {
  if (quote.reviewStatus !== "PENDING_REVIEW") {
    return { eligible: false, reasons: ["NOT_PENDING"] };
  }
  const reasons: string[] = [];
  if (quote.matchConfidence == null || quote.matchConfidence < 0.95) reasons.push("LOW_CONFIDENCE");
  if (quote.priceType !== "STANDARD") reasons.push("PROMOTION");
  const quantity = item.comparison.ourQuantity > 0 ? item.comparison.ourQuantity : 1;
  const packMatches = quantity <= 1.01
    ? quote.packSize === 1
    : quote.packSize / quantity >= 0.75 && quote.packSize / quantity <= 1.25;
  if (!packMatches) reasons.push("PACK_MISMATCH");
  if (item.volumeMl != null && quote.volumeMl != null && item.volumeMl !== quote.volumeMl) {
    reasons.push("VOLUME_MISMATCH");
  }
  return { eligible: reasons.length === 0, reasons };
}

export function countShadowEligible(items: CompetitorPriceItem[]): number {
  return items.reduce(
    (total, item) => total + item.quotes.filter((quote) => shadowEligibility(item, quote).eligible).length,
    0,
  );
}

export function quoteAgeDays(observedAt: string, now = Date.now()): number {
  const parsed = Date.parse(observedAt);
  if (!Number.isFinite(parsed)) return 0;
  return Math.max(0, Math.floor((now - parsed) / DAY_MS));
}

export function isStaleQuote(observedAt: string, now = Date.now(), staleDays = 14): boolean {
  const parsed = Date.parse(observedAt);
  if (!Number.isFinite(parsed)) return true;
  return now - parsed > staleDays * DAY_MS;
}

/** Positive gap means our shelf price is above the cheapest matched competitor pack. */
export function gapBand(gapPct: number | null | undefined): "above" | "below" | "close" | "none" {
  if (gapPct == null || !Number.isFinite(gapPct)) return "none";
  if (gapPct > GAP_DEAD_BAND_PCT) return "above";
  if (gapPct < -GAP_DEAD_BAND_PCT) return "below";
  return "close";
}

export type GapSeverity = "risk" | "watch" | "level" | "opportunity";

/**
 * One severity scale for the chip colour, the headline counts and the filters.
 * The flag tones start at `GAP_FLAG_PCT`, so a red or blue chip always lands in
 * the matching Above/Below market filter instead of contradicting it.
 */
export function gapSeverity(gapPct: number | null | undefined): GapSeverity | "none" {
  if (gapPct == null || !Number.isFinite(gapPct)) return "none";
  if (gapPct >= GAP_FLAG_PCT) return "risk";
  if (gapPct >= GAP_DEAD_BAND_PCT) return "watch";
  if (gapPct <= -GAP_FLAG_PCT) return "opportunity";
  if (gapPct <= -GAP_DEAD_BAND_PCT) return "watch";
  return "level";
}

export function matchesOverviewFilters(
  item: CompetitorPriceItem,
  options: { filter: OverviewFilterId; query: string; sourceKey: string },
): boolean {
  const query = options.query.trim().toLowerCase();
  if (query && !item.name.toLowerCase().includes(query)) return false;
  if (options.sourceKey !== "all"
    && !item.comparison.sources.some((source) => source.sourceKey === options.sourceKey)) {
    return false;
  }
  if (options.filter === "gap") {
    return gapSeverity(item.comparison.gapPct) === "risk";
  }
  if (options.filter === "under") {
    return gapSeverity(item.comparison.gapPct) === "opportunity";
  }
  if (options.filter === "review") {
    return item.quotes.some((quote) => quote.reviewStatus === "PENDING_REVIEW");
  }
  if (options.filter === "auto") {
    return item.quotes.some((quote) => shadowEligibility(item, quote).eligible);
  }
  if (options.filter === "noprice") return item.comparison.sources.length === 0;
  return true;
}

export function sortOverviewItems(items: CompetitorPriceItem[], sort: OverviewSortId): CompetitorPriceItem[] {
  const copy = [...items];
  if (sort === "name" || sort === "nameDesc") {
    const direction = sort === "name" ? 1 : -1;
    copy.sort((a, b) => direction * a.name.localeCompare(b.name));
    return copy;
  }
  if (sort === "gap" || sort === "gapAsc") {
    const direction = sort === "gap" ? -1 : 1;
    copy.sort((a, b) => {
      const left = a.comparison.gapPct;
      const right = b.comparison.gapPct;
      if (left == null && right == null) return b.units28d - a.units28d;
      if (left == null) return 1;
      if (right == null) return -1;
      return left === right ? b.units28d - a.units28d : direction * (left - right);
    });
    return copy;
  }
  const direction = sort === "salesAsc" ? -1 : 1;
  copy.sort((a, b) => direction * (b.units28d - a.units28d) || a.name.localeCompare(b.name));
  return copy;
}

export type CompetitorSourceBlockerId =
  | "BLOCKED"
  | "NOT_REVIEWED"
  | "DISABLED"
  | "NO_REGION"
  | "FAILED"
  | "MANUAL_ONLY"
  | "NO_DATA"
  | "OK";

export const COMPETITOR_SOURCE_BLOCKER_LABEL: Record<CompetitorSourceBlockerId, string> = {
  BLOCKED: "Blocked",
  NOT_REVIEWED: "Not approved",
  DISABLED: "Disabled",
  NO_REGION: "No region",
  FAILED: "Last run failed",
  MANUAL_ONLY: "Manual only",
  NO_DATA: "No data yet",
  OK: "Reporting",
};

/**
 * The first condition that stops a source contributing a quote. The order is the
 * order an operator can fix them: a permission decision, then the store's own
 * settings, then the last run. One badge must not hide which of the three failed.
 */
export function competitorSourceBlocker(
  source: Pick<CompetitorPriceSourceStatus, "accessMode" | "enabled" | "postcode" | "lastRunStatus" | "observationCount">,
): CompetitorSourceBlockerId {
  if (source.accessMode === "BLOCKED") return "BLOCKED";
  if (source.accessMode === "UNREVIEWED") return "NOT_REVIEWED";
  if (!source.enabled) return "DISABLED";
  if (!source.postcode) return "NO_REGION";
  if (source.lastRunStatus === "BLOCKED" || source.lastRunStatus === "FAILED") return "FAILED";
  if (source.accessMode === "MANUAL_ONLY") return "MANUAL_ONLY";
  if (source.observationCount > 0) return "OK";
  return "NO_DATA";
}

/** Blocker ids that mean the source is not producing prices and needs attention. */
export function isBlockingSource(blocker: CompetitorSourceBlockerId): boolean {
  return blocker !== "OK" && blocker !== "MANUAL_ONLY" && blocker !== "NO_DATA";
}

/** The verified reference tier that lines up with the store's own case tier. */
export function referenceTierFor(item: CompetitorPriceItem): CompetitorReferenceTier | null {
  if (item.reference.length === 0) return null;
  const target = item.comparison.ourQuantity > 0 ? item.comparison.ourQuantity : 1;
  let best = item.reference[0];
  let bestDistance = Number.POSITIVE_INFINITY;
  for (const tier of item.reference) {
    const distance = Math.abs(tier.quantity - target);
    if (distance < bestDistance) {
      best = tier;
      bestDistance = distance;
    }
  }
  return best;
}

export function pendingQuoteIds(item: CompetitorPriceItem): number[] {
  return item.quotes
    .filter((quote) => quote.reviewStatus === "PENDING_REVIEW")
    .map((quote) => quote.id);
}

function csvCell(value: string | number | null | undefined): string {
  const text = value == null ? "" : String(value);
  return `"${text.replaceAll('"', '""')}"`;
}

function fixed(value: number | null | undefined, digits = 2): string {
  return value == null || !Number.isFinite(value) ? "" : value.toFixed(digits);
}

export function overviewCsv(items: CompetitorPriceItem[]): string {
  const headers = [
    "Product", "Volume (mL)", "Units (28d)", "Our single", "Our case quantity", "Our case unit",
    "Our case pack", "Source", "Pack size", "Pack price", "Unit price", "Per litre", "Gap %",
    "Observed (UTC)", "Review", "Source URL",
  ];
  const rows: (string | number | null)[][] = [];
  for (const item of items) {
    const single = item.tiers.find((tier) => tier.quantity <= 1.01);
    const base = [
      item.name,
      item.volumeMl ?? "",
      item.units28d,
      single ? fixed(single.unitPrice) : "",
      item.comparison.ourQuantity,
      fixed(item.comparison.ourUnitPrice),
      fixed(item.comparison.ourPackPrice),
    ];
    if (item.comparison.sources.length === 0) {
      rows.push([...base, "", "", "", "", "", "", "", "", ""]);
      continue;
    }
    for (const source of item.comparison.sources) {
      rows.push([
        ...base,
        source.sourceName,
        source.packSize,
        fixed(source.packPrice),
        fixed(source.unitPrice, 4),
        fixed(source.perLitre, 4),
        source.gapPct == null ? "" : (source.gapPct * 100).toFixed(2),
        source.observedAt,
        source.reviewStatus,
        source.sourceUrl,
      ]);
    }
  }
  return [headers, ...rows].map((row) => row.map(csvCell).join(",")).join("\r\n");
}
