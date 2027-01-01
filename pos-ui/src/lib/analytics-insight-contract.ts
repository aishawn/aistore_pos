import {
  ANALYTICS_SCHEMA_VERSION,
  parseAnalyticsOverview,
  type AnalyticsOverview,
  type AnalyticsUnit,
} from "@/lib/analytics-contract";

export const INSIGHT_ENVELOPE_SCHEMA = "insight_envelope_v1";
export const METRIC_RESULT_SCHEMA = "metric_result_v1";

export const ANALYTICS_CHART_TYPES = ["line", "bar", "stacked_bar", "ranking", "table"] as const;
export type AnalyticsChartType = (typeof ANALYTICS_CHART_TYPES)[number];

export type AnalyticsInsightResult = AnalyticsOverview & { schema: typeof METRIC_RESULT_SCHEMA };

export type AnalyticsChartSeries = { key: string; label: string };
export type AnalyticsChartRow = { key: string; label: string; values: Record<string, number | null> };
export type AnalyticsChartSpec = {
  id: string;
  type: AnalyticsChartType;
  title: string;
  dimension: string;
  unit: AnalyticsUnit;
  series: AnalyticsChartSeries[];
  rows: AnalyticsChartRow[];
};

export type AnalyticsInsight = {
  id: string;
  kind: string;
  text: string;
  metricKeys: string[];
  evidenceIds: string[];
};

export type AnalyticsRecommendation = {
  id: string;
  action: string;
  rationale: string;
  constraints: string[];
  requiresHumanConfirmation: true;
};

export type AnalyticsEvidence = {
  id: string;
  type: string;
  queryId: string;
  metricKey: string;
  metricId: string;
  definitionVersion: string;
  from: string;
  to: string;
  dataAsOf: string | null;
};

export type AnalyticsInsightEnvelope = {
  schema: typeof INSIGHT_ENVELOPE_SCHEMA;
  schemaVersion: typeof ANALYTICS_SCHEMA_VERSION;
  title: string;
  summary: string;
  result: AnalyticsInsightResult;
  charts: AnalyticsChartSpec[];
  insights: AnalyticsInsight[];
  recommendations: AnalyticsRecommendation[];
  evidence: AnalyticsEvidence[];
  limitations: string[];
  generation: { source: string; modelVersion: string | null; promptVersion: string | null };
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
  if (value === null || value === undefined || value === "") return null;
  const parsed = Number(value);
  return Number.isFinite(parsed) ? parsed : null;
}

function stringList(value: unknown): string[] | null {
  if (!Array.isArray(value) || !value.every((item) => typeof item === "string")) return null;
  return [...value];
}

function chartType(value: unknown): AnalyticsChartType | null {
  return typeof value === "string" && (ANALYTICS_CHART_TYPES as readonly string[]).includes(value)
    ? (value as AnalyticsChartType)
    : null;
}

function unit(value: unknown): AnalyticsUnit | null {
  return value === "currency" || value === "count" || value === "percent" ? value : null;
}

export function parseAnalyticsCharts(
  value: unknown,
  metricKeys: Set<string>,
): AnalyticsChartSpec[] | null {
  if (!Array.isArray(value)) return null;
  const ids = new Set<string>();
  const charts: AnalyticsChartSpec[] = [];
  for (const item of value) {
    const raw = asRecord(item);
    const type = chartType(raw?.type);
    const id = text(raw?.id);
    const title = text(raw?.title);
    const dimension = text(raw?.dimension);
    const chartUnit = unit(raw?.unit);
    if (!raw || !type || !/^[A-Za-z0-9_-]+$/.test(id) || !title || !dimension
      || !chartUnit || ids.has(id)) return null;
    ids.add(id);
    if (!Array.isArray(raw.series) || !Array.isArray(raw.rows)) return null;
    const seriesKeys = new Set<string>();
    const series: AnalyticsChartSeries[] = [];
    for (const entry of raw.series) {
      const seriesRow = asRecord(entry);
      const key = text(seriesRow?.key);
      const label = text(seriesRow?.label);
      if (!seriesRow || !key || !label || seriesKeys.has(key) || !metricKeys.has(key)) return null;
      seriesKeys.add(key);
      series.push({ key, label });
    }
    if (series.length === 0) return null;
    const rows: AnalyticsChartRow[] = [];
    const rowKeys = new Set<string>();
    for (const entry of raw.rows) {
      const row = asRecord(entry);
      const key = text(row?.key);
      const label = text(row?.label);
      const rawValues = asRecord(row?.values);
      if (!row || !key || !label || !rawValues || rowKeys.has(key)) return null;
      rowKeys.add(key);
      if (Object.keys(rawValues).some((entryKey) => !seriesKeys.has(entryKey))) return null;
      const values = Object.fromEntries(
        Object.entries(rawValues).map(([entryKey, entryValue]) => [entryKey, finiteNumber(entryValue)]),
      );
      rows.push({ key, label, values });
    }
    charts.push({ id, type, title, dimension, unit: chartUnit, series, rows });
  }
  return charts;
}

/**
 * Runtime allowlist for the versioned insight envelope. Unknown chart types,
 * executable-looking fields, dangling evidence references and recommendations
 * without human confirmation are rejected rather than rendered.
 */
export function parseAnalyticsInsightEnvelope(value: unknown): AnalyticsInsightEnvelope | null {
  const raw = asRecord(value);
  if (!raw || raw.schema !== INSIGHT_ENVELOPE_SCHEMA
    || raw.schemaVersion !== ANALYTICS_SCHEMA_VERSION) return null;
  const resultRaw = asRecord(raw.result);
  if (!resultRaw || resultRaw.schema !== METRIC_RESULT_SCHEMA
    || resultRaw.schemaVersion !== ANALYTICS_SCHEMA_VERSION) return null;
  const overview = parseAnalyticsOverview(resultRaw);
  if (!overview) return null;
  const result: AnalyticsInsightResult = { ...overview, schema: METRIC_RESULT_SCHEMA };

  const title = text(raw.title);
  const summary = text(raw.summary);
  const generatedAt = text(raw.generatedAt);
  const rawGeneration = asRecord(raw.generation);
  const generationSource = text(rawGeneration?.source);
  const limitations = stringList(raw.limitations);
  if (!title || !summary || !generatedAt || !rawGeneration || !generationSource || !limitations) return null;

  const metricKeys = new Set(result.metrics.map((metric) => metric.key));
  const charts = parseAnalyticsCharts(raw.charts, metricKeys);
  if (!charts) return null;

  if (!Array.isArray(raw.evidence)) return null;
  const evidence: AnalyticsEvidence[] = [];
  const evidenceIds = new Set<string>();
  for (const item of raw.evidence) {
    const row = asRecord(item);
    const id = text(row?.id);
    const type = text(row?.type);
    const queryId = text(row?.queryId);
    const metricKey = text(row?.metricKey);
    const metricId = text(row?.metricId);
    const definitionVersion = text(row?.definitionVersion);
    const from = text(row?.from);
    const to = text(row?.to);
    if (!row || !id || !type || !queryId || !metricKey || !metricId || !definitionVersion
      || !from || !to || evidenceIds.has(id) || queryId !== result.queryId
      || !metricKeys.has(metricKey)) return null;
    evidenceIds.add(id);
    evidence.push({
      id, type, queryId, metricKey, metricId, definitionVersion, from, to,
      dataAsOf: nullableText(row.dataAsOf),
    });
  }

  if (!Array.isArray(raw.insights)) return null;
  const insightIds = new Set<string>();
  const insights: AnalyticsInsight[] = [];
  for (const item of raw.insights) {
    const row = asRecord(item);
    const id = text(row?.id);
    const kind = text(row?.kind);
    const insightText = text(row?.text);
    const insightMetrics = stringList(row?.metricKeys);
    const insightEvidence = stringList(row?.evidenceIds);
    if (!row || !id || !kind || !insightText || !insightMetrics || !insightEvidence
      || insightIds.has(id) || insightMetrics.length === 0 || insightEvidence.length === 0
      || insightMetrics.some((key) => !metricKeys.has(key))
      || insightEvidence.some((evidenceId) => !evidenceIds.has(evidenceId))) return null;
    insightIds.add(id);
    insights.push({ id, kind, text: insightText, metricKeys: insightMetrics, evidenceIds: insightEvidence });
  }

  if (!Array.isArray(raw.recommendations)) return null;
  const recommendationIds = new Set<string>();
  const recommendations: AnalyticsRecommendation[] = [];
  for (const item of raw.recommendations) {
    const row = asRecord(item);
    const id = text(row?.id);
    const action = text(row?.action);
    const rationale = text(row?.rationale);
    const constraints = stringList(row?.constraints);
    if (!row || !id || !action || !rationale || !constraints || recommendationIds.has(id)
      || row.requiresHumanConfirmation !== true) return null;
    recommendationIds.add(id);
    recommendations.push({ id, action, rationale, constraints, requiresHumanConfirmation: true });
  }

  return {
    schema: INSIGHT_ENVELOPE_SCHEMA,
    schemaVersion: ANALYTICS_SCHEMA_VERSION,
    title,
    summary,
    result,
    charts,
    insights,
    recommendations,
    evidence,
    limitations,
    generation: {
      source: generationSource,
      modelVersion: nullableText(rawGeneration.modelVersion),
      promptVersion: nullableText(rawGeneration.promptVersion),
    },
    generatedAt,
  };
}

/** The envelope result has the same fields as the overview used by report widgets. */
export function analyticsInsightToOverview(envelope: AnalyticsInsightEnvelope): AnalyticsOverview {
  return envelope.result;
}
