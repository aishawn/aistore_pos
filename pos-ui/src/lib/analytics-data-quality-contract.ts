import { ANALYTICS_SCHEMA_VERSION } from "@/lib/analytics-contract";

export const DATA_QUALITY_RESULT_SCHEMA = "data_quality_result_v1";

export type AnalyticsDataQualityIssue = "missingCost" | "missingTax";
export type AnalyticsDataQualityIssueFilter = "all" | AnalyticsDataQualityIssue;

export type AnalyticsDataQualitySummary = {
  complete: boolean;
  totalLines: number;
  affectedLines: number;
  missingCostLines: number;
  missingTaxLines: number;
  affectedProducts: number;
};

export type AnalyticsProductDataGap = {
  productId: number;
  name: string;
  missingCostLines: number;
  missingTaxLines: number;
  affectedLines: number;
  affectedUnits: number;
  knownAffectedNetSalesExGst: number;
  knownAffectedTax: number;
  firstBusinessDate: string;
  lastBusinessDate: string;
};

export type AnalyticsDataQualityLine = {
  saleId: number;
  saleItemId: number;
  productId: number;
  productName: string;
  businessDate: string;
  quantity: number;
  lineTotal: number;
  recordedTax: number | null;
  recordedUnitCost: number | null;
  issues: AnalyticsDataQualityIssue[];
  sourceSystem: string | null;
  saleStatus: string | null;
  invoiceId: string | null;
  sourceReference: string | null;
};

export type AnalyticsDataQualityPage = {
  page: number;
  pageSize: number;
  totalRows: number;
  hasMore: boolean;
};

export type AnalyticsDataQualityResult = {
  schema: typeof DATA_QUALITY_RESULT_SCHEMA;
  schemaVersion: typeof ANALYTICS_SCHEMA_VERSION;
  queryId: string;
  scope: { outletId: number };
  period: { from: string; to: string; timezone: string; currency: string };
  summary: AnalyticsDataQualitySummary;
  filter: { issue: AnalyticsDataQualityIssueFilter; productId: number | null };
  products: AnalyticsProductDataGap[];
  lines: AnalyticsDataQualityLine[];
  page: AnalyticsDataQualityPage;
  limitations: string[];
  dataAsOf: string | null;
  generatedAt: string;
};

function asRecord(value: unknown): Record<string, unknown> | null {
  return value !== null && typeof value === "object" && !Array.isArray(value)
    ? (value as Record<string, unknown>)
    : null;
}

function text(value: unknown): string {
  return typeof value === "string" ? value : "";
}

function nullableText(value: unknown): string | null {
  return typeof value === "string" ? value : null;
}

function finiteNumber(value: unknown): number | null {
  return typeof value === "number" && Number.isFinite(value) ? value : null;
}

function wholeNumber(value: unknown, minimum = 0): number | null {
  const parsed = finiteNumber(value);
  return parsed != null && Number.isInteger(parsed) && parsed >= minimum ? parsed : null;
}

function dateOnly(value: unknown): string | null {
  if (typeof value !== "string" || !/^\d{4}-\d{2}-\d{2}$/.test(value)) return null;
  const [year, month, day] = value.split("-").map(Number);
  const parsed = new Date(Date.UTC(year, month - 1, day));
  return parsed.getUTCFullYear() === year && parsed.getUTCMonth() === month - 1 && parsed.getUTCDate() === day
    ? value
    : null;
}

function instantText(value: unknown): string | null {
  return typeof value === "string" && value.length > 0 && !Number.isNaN(Date.parse(value)) ? value : null;
}

function stringList(value: unknown): string[] | null {
  if (!Array.isArray(value) || !value.every((item) => typeof item === "string" && item.length > 0)) {
    return null;
  }
  return [...value];
}

function issueList(value: unknown): AnalyticsDataQualityIssue[] | null {
  if (!Array.isArray(value) || value.length === 0) return null;
  const issues: AnalyticsDataQualityIssue[] = [];
  for (const item of value) {
    if (item !== "missingCost" && item !== "missingTax") return null;
    if (issues.includes(item)) return null;
    issues.push(item);
  }
  return issues;
}

function parseSummary(value: unknown): AnalyticsDataQualitySummary | null {
  const raw = asRecord(value);
  if (!raw || typeof raw.complete !== "boolean") return null;
  const totalLines = wholeNumber(raw.totalLines);
  const affectedLines = wholeNumber(raw.affectedLines);
  const missingCostLines = wholeNumber(raw.missingCostLines);
  const missingTaxLines = wholeNumber(raw.missingTaxLines);
  const affectedProducts = wholeNumber(raw.affectedProducts);
  if (totalLines == null || affectedLines == null || missingCostLines == null
    || missingTaxLines == null || affectedProducts == null) return null;
  return {
    complete: raw.complete,
    totalLines,
    affectedLines,
    missingCostLines,
    missingTaxLines,
    affectedProducts,
  };
}

function parseFilter(value: unknown): { issue: AnalyticsDataQualityIssueFilter; productId: number | null } | null {
  const raw = asRecord(value);
  if (!raw) return null;
  const issue = raw.issue;
  if (issue !== "all" && issue !== "missingCost" && issue !== "missingTax") return null;
  const productId = raw.productId == null ? null : wholeNumber(raw.productId, 1);
  if (raw.productId != null && productId == null) return null;
  return { issue, productId };
}

function parseProductGap(value: unknown): AnalyticsProductDataGap | null {
  const raw = asRecord(value);
  if (!raw) return null;
  const productId = wholeNumber(raw.productId, 1);
  const name = text(raw.name);
  const missingCostLines = wholeNumber(raw.missingCostLines);
  const missingTaxLines = wholeNumber(raw.missingTaxLines);
  const affectedLines = wholeNumber(raw.affectedLines, 1);
  const affectedUnits = finiteNumber(raw.affectedUnits);
  const knownAffectedNetSalesExGst = finiteNumber(raw.knownAffectedNetSalesExGst);
  const knownAffectedTax = finiteNumber(raw.knownAffectedTax);
  const firstBusinessDate = dateOnly(raw.firstBusinessDate);
  const lastBusinessDate = dateOnly(raw.lastBusinessDate);
  if (productId == null || !name || missingCostLines == null || missingTaxLines == null
    || affectedLines == null || affectedUnits == null || knownAffectedNetSalesExGst == null
    || knownAffectedTax == null || !firstBusinessDate || !lastBusinessDate
    || firstBusinessDate > lastBusinessDate) return null;
  return {
    productId,
    name,
    missingCostLines,
    missingTaxLines,
    affectedLines,
    affectedUnits,
    knownAffectedNetSalesExGst,
    knownAffectedTax,
    firstBusinessDate,
    lastBusinessDate,
  };
}

function parseProducts(value: unknown): AnalyticsProductDataGap[] | null {
  if (!Array.isArray(value)) return null;
  const ids = new Set<number>();
  const rows: AnalyticsProductDataGap[] = [];
  for (const item of value) {
    const row = parseProductGap(item);
    if (!row || ids.has(row.productId)) return null;
    ids.add(row.productId);
    rows.push(row);
  }
  return rows;
}

function nullableAmount(value: unknown): number | null | undefined {
  if (value == null) return null;
  const parsed = finiteNumber(value);
  return parsed == null ? undefined : parsed;
}

function parseLine(value: unknown): AnalyticsDataQualityLine | null {
  const raw = asRecord(value);
  if (!raw) return null;
  const saleId = wholeNumber(raw.saleId, 1);
  const saleItemId = wholeNumber(raw.saleItemId, 1);
  const productId = wholeNumber(raw.productId, 1);
  const productName = text(raw.productName);
  const businessDate = dateOnly(raw.businessDate);
  const quantity = finiteNumber(raw.quantity);
  const lineTotal = finiteNumber(raw.lineTotal);
  const recordedTax = nullableAmount(raw.recordedTax);
  const recordedUnitCost = nullableAmount(raw.recordedUnitCost);
  const issues = issueList(raw.issues);
  if (saleId == null || saleItemId == null || productId == null || !productName
    || !businessDate || quantity == null || lineTotal == null
    || recordedTax === undefined || recordedUnitCost === undefined || !issues) return null;
  return {
    saleId,
    saleItemId,
    productId,
    productName,
    businessDate,
    quantity,
    lineTotal,
    recordedTax,
    recordedUnitCost,
    issues,
    sourceSystem: nullableText(raw.sourceSystem) || null,
    saleStatus: nullableText(raw.saleStatus) || null,
    invoiceId: nullableText(raw.invoiceId) || null,
    sourceReference: nullableText(raw.sourceReference) || null,
  };
}

function parseLines(value: unknown): AnalyticsDataQualityLine[] | null {
  if (!Array.isArray(value)) return null;
  const ids = new Set<number>();
  const rows: AnalyticsDataQualityLine[] = [];
  for (const item of value) {
    const row = parseLine(item);
    if (!row || ids.has(row.saleItemId)) return null;
    ids.add(row.saleItemId);
    rows.push(row);
  }
  return rows;
}

function parsePage(value: unknown, lineCount: number): AnalyticsDataQualityPage | null {
  const raw = asRecord(value);
  if (!raw) return null;
  const page = wholeNumber(raw.page);
  const pageSize = wholeNumber(raw.pageSize, 1);
  const totalRows = wholeNumber(raw.totalRows);
  if (page == null || pageSize == null || pageSize > 50 || totalRows == null
    || typeof raw.hasMore !== "boolean" || lineCount > pageSize) return null;
  if (raw.hasMore !== (page * pageSize + lineCount < totalRows)) return null;
  return { page, pageSize, totalRows, hasMore: raw.hasMore };
}

/**
 * Runtime allowlist for the versioned data-quality audit. The browser only
 * displays recorded server values; a malformed or mismatched page is rejected.
 */
export function parseAnalyticsDataQualityResult(value: unknown): AnalyticsDataQualityResult | null {
  const raw = asRecord(value);
  if (!raw || raw.schema !== DATA_QUALITY_RESULT_SCHEMA
    || raw.schemaVersion !== ANALYTICS_SCHEMA_VERSION) return null;
  const queryId = text(raw.queryId);
  const scope = asRecord(raw.scope);
  const period = asRecord(raw.period);
  const outletId = wholeNumber(scope?.outletId, 1);
  const from = dateOnly(period?.from);
  const to = dateOnly(period?.to);
  const timezone = text(period?.timezone);
  if (!queryId || outletId == null || !from || !to || from > to || !timezone) return null;

  const summary = parseSummary(raw.summary);
  const filter = parseFilter(raw.filter);
  const products = parseProducts(raw.products);
  const lines = parseLines(raw.lines);
  const limitations = stringList(raw.limitations);
  const generatedAt = instantText(raw.generatedAt);
  const dataAsOf = raw.dataAsOf == null ? null : instantText(raw.dataAsOf);
  if (!summary || !filter || !products || !lines || !limitations || !generatedAt
    || (raw.dataAsOf != null && dataAsOf == null)) return null;
  const page = parsePage(raw.page, lines.length);
  if (!page) return null;
  if (lines.some((line) => filter.productId != null && line.productId !== filter.productId)) return null;
  return {
    schema: DATA_QUALITY_RESULT_SCHEMA,
    schemaVersion: ANALYTICS_SCHEMA_VERSION,
    queryId,
    scope: { outletId },
    period: { from, to, timezone, currency: text(period?.currency) || "AUD" },
    summary,
    filter,
    products,
    lines,
    page,
    limitations,
    dataAsOf,
    generatedAt,
  };
}
