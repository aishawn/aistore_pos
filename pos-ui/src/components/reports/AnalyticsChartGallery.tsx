"use client";

import { useEffect, useMemo, useState } from "react";
import type { EChartsCoreOption } from "echarts/core";
import { AnalyticsEChart } from "@/components/reports/AnalyticsEChart";
import { reportMoney, reportNumber } from "@/components/reports/report-format";
import type { AnalyticsChartSpec } from "@/lib/analytics-insight-contract";
import type { AnalyticsUnit } from "@/lib/analytics-contract";

const SERIES_COLORS = ["#2563eb", "#0d9488", "#c2410c", "#6d28d9", "#be185d", "#475569"];
const LINE_SYMBOLS = ["circle", "rect", "diamond", "triangle", "emptyCircle", "roundRect"];

function formatValue(value: number | null, unit: AnalyticsUnit): string {
  if (value == null) return "—";
  if (unit === "currency") return reportMoney(value);
  if (unit === "percent") return `${reportNumber(value)}%`;
  return reportNumber(value);
}

function buildOption(chart: AnalyticsChartSpec, reducedMotion: boolean): EChartsCoreOption {
  const horizontal = chart.type === "ranking";
  const line = chart.type === "line";
  const categories = chart.rows.map((row) => row.label);
  const axisValue = (value: number) => formatValue(value, chart.unit);
  return {
    animation: !reducedMotion,
    animationDuration: reducedMotion ? 0 : 280,
    color: SERIES_COLORS,
    aria: { enabled: true, decal: { show: true } },
    tooltip: {
      trigger: "axis",
      axisPointer: { type: horizontal ? "shadow" : "line" },
      renderMode: "richText",
      valueFormatter: (value: unknown) => formatValue(typeof value === "number" ? value : null, chart.unit),
    },
    legend: chart.series.length > 1
      ? { bottom: 0, data: chart.series.map((series) => series.label), textStyle: { color: "#334155" } }
      : { show: false },
    grid: {
      left: 16,
      right: 24,
      top: chart.series.length > 1 ? 20 : 12,
      bottom: chart.series.length > 1 ? 44 : 28,
      containLabel: true,
    },
    xAxis: horizontal
      ? { type: "value", axisLabel: { formatter: axisValue } }
      : { type: "category", data: categories, axisLabel: { hideOverlap: true } },
    yAxis: horizontal
      ? {
        type: "category",
        data: categories,
        inverse: true,
        axisLabel: { width: 170, overflow: "truncate" },
      }
      : { type: "value", axisLabel: { formatter: axisValue } },
    series: chart.series.map((series, index) => ({
      name: series.label,
      type: line ? "line" : "bar",
      stack: chart.type === "stacked_bar" ? "total" : undefined,
      data: chart.rows.map((row) => row.values[series.key] ?? null),
      smooth: false,
      symbol: LINE_SYMBOLS[index % LINE_SYMBOLS.length],
      symbolSize: line ? 6 : undefined,
      lineStyle: line ? { width: 2, type: index % 2 === 1 ? "dashed" : "solid" } : undefined,
      barMaxWidth: 28,
      connectNulls: false,
    })),
  };
}

function ChartDataTable({ chart }: { chart: AnalyticsChartSpec }) {
  return (
    <div className="overflow-x-auto">
      <table className="w-full min-w-[420px] border-collapse text-left text-sm">
        <caption className="sr-only">{chart.title} data</caption>
        <thead>
          <tr className="border-b border-[var(--oh-border)] text-xs text-[var(--oh-muted)]">
            <th scope="col" className="py-2 pr-4 font-medium">{chart.dimension}</th>
            {chart.series.map((series) => (
              <th key={series.key} scope="col" className="py-2 pl-4 text-right font-medium">
                {series.label}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {chart.rows.map((row) => (
            <tr key={row.key} className="border-b border-[var(--oh-border)]/60 last:border-0">
              <th scope="row" className="py-2 pr-4 font-medium text-[var(--oh-text)]">{row.label}</th>
              {chart.series.map((series) => (
                <td key={series.key} className="py-2 pl-4 text-right tabular-nums text-[var(--oh-text-secondary)]">
                  {formatValue(row.values[series.key] ?? null, chart.unit)}
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

/**
 * Single allowlisted renderer for governed charts. Every ECharts view keeps a
 * native data table alternative; line series also differ by symbol and dash,
 * and ECharts applies decorative patterns in addition to color.
 */
export function AnalyticsChartGallery({
  charts,
  loading = false,
  emptyMessage = "No chart data for this period.",
}: {
  charts: AnalyticsChartSpec[];
  loading?: boolean;
  emptyMessage?: string;
}) {
  const [selectedId, setSelectedId] = useState("");
  const [reducedMotion, setReducedMotion] = useState(false);
  const selected = charts.find((chart) => chart.id === selectedId) ?? charts[0];

  useEffect(() => {
    const media = window.matchMedia("(prefers-reduced-motion: reduce)");
    const update = () => setReducedMotion(media.matches);
    update();
    media.addEventListener("change", update);
    return () => media.removeEventListener("change", update);
  }, []);

  const option = useMemo(
    () => selected && selected.type !== "table" && selected.rows.length > 0
      ? buildOption(selected, reducedMotion)
      : null,
    [reducedMotion, selected],
  );

  if (loading) {
    return (
      <section aria-label="Report charts" aria-busy="true" className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4">
        <div className="h-4 w-36 animate-pulse rounded bg-[var(--oh-border)]" />
        <div className="mt-4 h-[260px] animate-pulse rounded-lg bg-[var(--oh-surface)]" />
      </section>
    );
  }

  if (!selected) {
    return (
      <section className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5 text-sm text-[var(--oh-muted)]">
        {emptyMessage}
      </section>
    );
  }

  const label = `${selected.title} (${selected.dimension})`;
  const panelId = `analytics-chart-panel-${selected.id}`;
  return (
    <section className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4 md:p-5">
      {charts.length > 1 ? (
        <div role="tablist" aria-label="Chart view" className="mb-3 flex flex-wrap gap-1.5">
          {charts.map((chart) => (
            <button
              key={chart.id}
              type="button"
              role="tab"
              id={`analytics-chart-tab-${chart.id}`}
              aria-selected={chart.id === selected.id}
              aria-controls={chart.id === selected.id ? panelId : undefined}
              onClick={() => setSelectedId(chart.id)}
              className={
                chart.id === selected.id
                  ? "min-h-10 rounded-md bg-[var(--oh-primary)] px-3 text-xs font-semibold text-white"
                  : "min-h-10 rounded-md px-3 text-xs font-semibold text-[var(--oh-text-secondary)] hover:bg-[var(--oh-surface)]"
              }
            >
              {chart.title}
            </button>
          ))}
        </div>
      ) : (
        <h2 className="mb-3 text-sm font-semibold text-[var(--oh-text)]">{selected.title}</h2>
      )}
      <div
        id={panelId}
        role="tabpanel"
        aria-labelledby={charts.length > 1 ? `analytics-chart-tab-${selected.id}` : undefined}
      >
        {selected.rows.length === 0 ? (
          <p className="py-8 text-center text-sm text-[var(--oh-muted)]">{emptyMessage}</p>
        ) : selected.type === "table" ? (
          <ChartDataTable chart={selected} />
        ) : (
          <>
            {option ? <AnalyticsEChart option={option} ariaLabel={label} /> : null}
            <details className="mt-3 border-t border-[var(--oh-border)] pt-3">
              <summary className="cursor-pointer text-xs font-semibold text-[var(--oh-primary)]">
                View data table · {selected.title}
              </summary>
              <div className="mt-3">
                <ChartDataTable chart={selected} />
              </div>
            </details>
          </>
        )}
      </div>
    </section>
  );
}
