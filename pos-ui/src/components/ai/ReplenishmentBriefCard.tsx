"use client";

import { Fragment, useId, useState } from "react";
import {
  ArrowUpRight,
  ChevronDown,
  CircleAlert,
  Clock3,
  ClipboardList,
  Database,
  ExternalLink,
  TriangleAlert,
} from "lucide-react";
import type { AssistantCardCta } from "@/lib/assistant-card-cta";
import {
  formatReplenishmentDate,
  formatReplenishmentRange,
  formatReplenishmentTimestamp,
  replenishmentTimeZoneLabel,
  type ReplenishmentBriefView,
} from "@/lib/assistant-replenishment";
import { cn } from "@/lib/utils";

export interface ReplenishmentSecondaryAction {
  label: string;
  href: string;
}

export interface ReplenishmentBriefCardProps {
  view: ReplenishmentBriefView;
  status: { tone: "ready" | "empty" | "partial" | "unavailable"; label: string };
  cta: AssistantCardCta | null;
  secondaryActions?: ReplenishmentSecondaryAction[];
  busy?: boolean;
  onOpenLink: (href: string) => void;
}

const STATUS_TONE: Record<ReplenishmentBriefCardProps["status"]["tone"], string> = {
  ready: "bg-[var(--brand-success-tint)] text-[var(--brand-success)]",
  partial: "bg-[var(--brand-warning-tint)] text-[var(--brand-warning)]",
  empty: "bg-[var(--ai-surface-soft,var(--oh-surface-muted))] text-[var(--ai-ink-soft,var(--oh-text-secondary))]",
  unavailable: "bg-[var(--brand-danger-tint)] text-[var(--brand-danger)]",
};

function metric(count: number | string): string {
  return typeof count === "number" ? new Intl.NumberFormat("en-AU").format(count) : count;
}

/**
 * Dedicated replenishment answer: decision first, evidence second.
 * The full source note remains available under the disclosure for auditability.
 */
export function ReplenishmentBriefCard({
  view,
  status,
  cta,
  secondaryActions = [],
  busy = false,
  onOpenLink,
}: ReplenishmentBriefCardProps) {
  const zh = view.chinese;
  const { provenance, quality, items } = view;
  const [qualityOpen, setQualityOpen] = useState(false);
  const [dataNotesOpen, setDataNotesOpen] = useState(false);
  const qualityId = useId();
  const dataNotesId = useId();
  const range = formatReplenishmentRange(provenance.periodFrom, provenance.periodTo, zh);
  const timeZoneLabel = replenishmentTimeZoneLabel(provenance.timeZone, zh);
  const timestampLabel: Record<"sales" | "inventory" | "data", string> = {
    sales: zh ? "销售更新于" : "Sales updated",
    inventory: zh ? "库存更新于" : "Inventory updated",
    data: zh ? "数据更新于" : "Data updated",
  };
  const detailRows: Array<{ label: string; value: string }> = [];
  if (range) detailRows.push({ label: zh ? "销售窗口" : "Sales window", value: range });
  if (provenance.comparison) detailRows.push({ label: zh ? "对比方法" : "Comparison", value: provenance.comparison });
  if (provenance.scope) detailRows.push({ label: zh ? "商品范围" : "Scope", value: provenance.scope });
  if (provenance.storeLabel) detailRows.push({ label: zh ? "门店" : "Store", value: provenance.storeLabel });
  if (provenance.timeZone) {
    detailRows.push({
      label: zh ? "门店时区" : "Store timezone",
      value: timeZoneLabel && timeZoneLabel !== provenance.timeZone
        ? `${timeZoneLabel}（${provenance.timeZone}）`
        : provenance.timeZone,
    });
  }
  if (provenance.caveat) detailRows.push({ label: zh ? "计算边界" : "Guardrails", value: provenance.caveat });
  const showRawSource = Boolean(provenance.sourceNote && !provenance.sourceParsedFully);
  const hasDetails = showRawSource || detailRows.length > 0;

  return (
    <section
      aria-label={view.title}
      data-assistant-replenishment-brief
      className="overflow-hidden rounded-[20px] border border-[var(--ai-line,var(--oh-border))] bg-[var(--ai-surface,var(--oh-surface-elevated))] text-[var(--ai-ink,var(--oh-text))] shadow-[0_1px_0_rgba(255,255,255,0.55)_inset,0_24px_54px_-38px_rgba(24,43,34,0.48)] backdrop-blur-[16px]"
    >
      <div className="px-4 py-4 sm:px-5">
        <header className="flex flex-col gap-4 sm:flex-row sm:items-start sm:justify-between">
          <div className="flex min-w-0 items-start gap-3.5">
            <span
              className="mt-0.5 flex h-10 w-10 shrink-0 items-center justify-center rounded-xl bg-[var(--ai-accent-soft,var(--oh-orange-light))] text-[var(--ai-accent,var(--oh-primary))]"
              aria-hidden="true"
            >
              <ClipboardList size={19} strokeWidth={1.8} />
            </span>
            <div className="min-w-0">
              <div className="flex flex-wrap items-center gap-2">
                <h3 className="text-[18px] font-semibold leading-6 tracking-[-0.015em] text-[var(--ai-ink-strong,var(--oh-text))]">
                  {view.title}
                </h3>
                <span
                  className={cn(
                    "inline-flex min-h-6 items-center gap-1.5 rounded-full px-2 py-0.5 text-[12px] font-medium leading-4",
                    STATUS_TONE[status.tone],
                  )}
                >
                  <span className="h-1.5 w-1.5 shrink-0 rounded-full bg-current" aria-hidden="true" />
                  {status.label}
                </span>
              </div>
              <p className="mt-1 text-[13px] leading-5 text-[var(--ai-ink-soft,var(--oh-text-secondary))]">
                {zh
                  ? "按近期销量与当前库存生成补货建议；负库存、缺失或过期库存不参与数量计算。"
                  : "Suggested from recent sales and verifiable stock; negative, missing or stale inventory is excluded from quantities."}
              </p>
            </div>
          </div>
          {cta ? (
            <button
              type="button"
              disabled={busy}
              data-replenishment-primary
              onClick={() => onOpenLink(cta.href)}
              className="inline-flex min-h-11 w-full shrink-0 cursor-pointer items-center justify-center gap-2 rounded-lg bg-[var(--ai-action,var(--brand-control))] px-4 text-[13px] font-semibold leading-5 text-[var(--ai-action-ink,var(--brand-on-control))] outline-none transition-colors hover:bg-[var(--ai-action-hover,var(--brand-control-hover))] focus-visible:ring-2 focus-visible:ring-[var(--ai-focus,var(--brand-focus))] focus-visible:ring-offset-2 focus-visible:ring-offset-[var(--ai-surface,var(--oh-surface-elevated))] motion-reduce:transition-none disabled:cursor-not-allowed disabled:opacity-50 sm:w-auto"
            >
              {cta.label}
              <ArrowUpRight size={16} strokeWidth={1.9} aria-hidden="true" />
            </button>
          ) : null}
        </header>

        <div
          role="group"
          aria-label={zh
            ? `${view.count} 个商品需要补货，建议覆盖 ${view.coverageDays} 天`
            : `${view.count} products need restocking; suggested cover is ${view.coverageDays} days`}
          className="mt-3.5 grid w-full grid-cols-2 overflow-hidden rounded-xl border border-[var(--ai-line,var(--oh-border))] bg-[var(--ai-surface-soft,var(--oh-surface))] sm:inline-grid sm:w-auto sm:min-w-[330px]"
        >
          <div className="min-w-0 px-4 py-3">
            <p className="text-[12px] font-medium leading-5 text-[var(--ai-ink-soft,var(--oh-text-secondary))]">
              {zh ? "需要补货" : "Products to reorder"}
            </p>
            <p className="mt-1 flex items-baseline gap-1.5">
              <strong className="text-[30px] font-semibold leading-8 tracking-[-0.025em] tabular-nums text-[var(--ai-ink-strong,var(--oh-text))] sm:text-[32px]">
                {metric(view.count)}
              </strong>
              <span className="text-[13px] text-[var(--ai-ink-soft,var(--oh-text-secondary))]">{zh ? "个商品" : "items"}</span>
            </p>
          </div>
          <div className="min-w-0 border-l border-[var(--ai-line,var(--oh-border))] px-4 py-3">
            <p className="text-[12px] font-medium leading-5 text-[var(--ai-ink-soft,var(--oh-text-secondary))]">
              {zh ? "建议覆盖" : "Suggested cover"}
            </p>
            <p className="mt-1 flex items-baseline gap-1.5">
              <strong className="text-[30px] font-semibold leading-8 tracking-[-0.025em] tabular-nums text-[var(--ai-ink-strong,var(--oh-text))] sm:text-[32px]">
                {metric(view.coverageDays)}
              </strong>
              <span className="text-[13px] text-[var(--ai-ink-soft,var(--oh-text-secondary))]">{zh ? "天" : "days"}</span>
            </p>
          </div>
        </div>

        {quality ? (
          <div
            role="note"
            aria-label={quality.title}
            className="mt-2.5 rounded-xl bg-[var(--brand-warning-tint)] px-3.5 py-2.5 sm:px-4"
          >
            <div className="flex items-start gap-2.5">
              <TriangleAlert
                size={17}
                strokeWidth={1.9}
                className="mt-0.5 shrink-0 text-[var(--brand-warning)]"
                aria-hidden="true"
              />
              <div className="min-w-0 flex-1">
                {quality.total > 0 ? (
                  <>
                    <div className="flex flex-wrap items-center gap-x-3 gap-y-2">
                      <p className="text-[14px] font-semibold leading-5 text-[var(--brand-warning)]">
                        {quality.title}
                        <span className="ml-2 inline-block whitespace-nowrap font-medium text-[var(--ai-ink-soft,var(--oh-text-secondary))]">
                          {zh ? `共 ${quality.total} 项资料待补齐` : `${quality.total} data gaps need attention`}
                        </span>
                      </p>
                      <ul
                        aria-label={zh ? "数据缺口分类" : "Data gap categories"}
                        className="flex flex-wrap gap-1.5"
                      >
                        {quality.counts.inventory > 0 ? (
                          <li className="inline-flex items-center rounded-full bg-[var(--ai-surface,var(--oh-surface-elevated))]/85 px-2.5 py-1 text-[12px] leading-4 text-[var(--ai-ink-strong,var(--oh-text))]">
                            <span className="text-[var(--ai-ink-soft,var(--oh-text-secondary))]">{zh ? "库存异常" : "Inventory issues"}</span>
                            <strong className="ml-1.5 font-semibold tabular-nums">{metric(quality.counts.inventory)}</strong>
                          </li>
                        ) : null}
                        {quality.counts.supplier > 0 ? (
                          <li className="inline-flex items-center rounded-full bg-[var(--ai-surface,var(--oh-surface-elevated))]/85 px-2.5 py-1 text-[12px] leading-4 text-[var(--ai-ink-strong,var(--oh-text))]">
                            <span className="text-[var(--ai-ink-soft,var(--oh-text-secondary))]">{zh ? "供应商资料缺失" : "Supplier details missing"}</span>
                            <strong className="ml-1.5 font-semibold tabular-nums">{metric(quality.counts.supplier)}</strong>
                          </li>
                        ) : null}
                        {quality.counts.cost > 0 ? (
                          <li className="inline-flex items-center rounded-full bg-[var(--ai-surface,var(--oh-surface-elevated))]/85 px-2.5 py-1 text-[12px] leading-4 text-[var(--ai-ink-strong,var(--oh-text))]">
                            <span className="text-[var(--ai-ink-soft,var(--oh-text-secondary))]">{zh ? "缺少采购成本" : "Purchase cost missing"}</span>
                            <strong className="ml-1.5 font-semibold tabular-nums">{metric(quality.counts.cost)}</strong>
                          </li>
                        ) : null}
                      </ul>
                      {quality.excluded.length > 0 || quality.action || secondaryActions.length > 0 ? (
                        <button
                          type="button"
                          data-replenishment-gaps
                          aria-expanded={qualityOpen}
                          aria-controls={qualityId}
                          onClick={() => setQualityOpen((open) => !open)}
                          className="inline-flex min-h-9 shrink-0 cursor-pointer items-center gap-1 rounded-md text-[13px] font-medium leading-5 text-[var(--ai-accent,var(--oh-primary))] outline-none transition-colors hover:text-[var(--ai-action-hover,var(--brand-control-hover))] focus-visible:ring-2 focus-visible:ring-[var(--ai-focus,var(--brand-focus))] focus-visible:ring-offset-2 focus-visible:ring-offset-[var(--brand-warning-tint)] motion-reduce:transition-none sm:ml-auto sm:min-h-8"
                        >
                          {quality.excluded.length > 0
                            ? zh
                              ? `查看缺口与处理建议（${quality.excluded.length} 项示例）`
                              : `View data gaps and next steps (${quality.excluded.length} examples)`
                            : zh ? "查看数据缺口与处理建议" : "View data gaps and next steps"}
                          <ChevronDown
                            size={15}
                            strokeWidth={1.9}
                            className={cn("transition-transform motion-reduce:transition-none", qualityOpen && "rotate-180")}
                            aria-hidden="true"
                          />
                        </button>
                      ) : null}
                    </div>
                    {qualityOpen ? (
                        <div id={qualityId} className="mt-2 w-full space-y-3 rounded-lg border border-[var(--ai-line,var(--oh-border))] bg-[var(--ai-surface,var(--oh-surface-elevated))]/85 px-3.5 py-3">
                          <div className="space-y-1 text-[13px] leading-5">
                            <p className="text-[var(--ai-ink-soft,var(--oh-text-secondary))]">{quality.note}</p>
                            {quality.action ? <p className="text-[var(--ai-ink-strong,var(--oh-text))]">{quality.action}</p> : null}
                          </div>
                          {quality.excluded.length > 0 ? (
                            <ul className="space-y-2">
                              {quality.excluded.map((item, index) => (
                                <li
                                  key={`${item.name}-${index}`}
                                  className="flex flex-col gap-0.5 sm:flex-row sm:items-baseline sm:justify-between sm:gap-4"
                                >
                                  <span className="min-w-0 break-words text-[13px] font-medium leading-5 text-[var(--ai-ink-strong,var(--oh-text))]">
                                    {item.name}
                                  </span>
                                  <span className="shrink-0 text-[12px] leading-5 text-[var(--ai-ink-soft,var(--oh-text-secondary))]">
                                    {item.reason}
                                  </span>
                                </li>
                              ))}
                            </ul>
                          ) : null}
                          {secondaryActions.length > 0 ? (
                            <div role="group" aria-label={zh ? "补齐数据" : "Fix data"} className="flex flex-wrap gap-x-4 border-t border-[var(--ai-line,var(--oh-border))] pt-1">
                              {secondaryActions.map((action) => (
                                <button
                                  key={`${action.href}-${action.label}`}
                                  type="button"
                                  disabled={busy}
                                  data-replenishment-secondary
                                  onClick={() => onOpenLink(action.href)}
                                  className="inline-flex min-h-11 cursor-pointer items-center gap-1 rounded-md text-[13px] font-medium leading-5 text-[var(--ai-accent,var(--oh-primary))] outline-none transition-colors hover:text-[var(--ai-action-hover,var(--brand-control-hover))] focus-visible:ring-2 focus-visible:ring-[var(--ai-focus,var(--brand-focus))] focus-visible:ring-offset-2 focus-visible:ring-offset-[var(--ai-surface,var(--oh-surface-elevated))] motion-reduce:transition-none disabled:cursor-not-allowed disabled:opacity-50"
                                >
                                  {action.label}
                                  <ExternalLink size={12} className="shrink-0 opacity-75" aria-hidden="true" />
                                </button>
                              ))}
                            </div>
                          ) : null}
                        </div>
                    ) : null}
                  </>
                ) : (
                  <p className="text-[13px] leading-5 text-[var(--ai-ink-soft,var(--oh-text-secondary))]">
                    <strong className="font-semibold text-[var(--brand-warning)]">{quality.title}</strong>
                    {zh ? "：" : ": "}{quality.note}
                  </p>
                )}
              </div>
            </div>
          </div>
        ) : null}

        {items.length > 0 ? (
          <div className="mt-3">
            <div className="mb-1.5 flex items-baseline justify-between gap-3">
              <h4 className="text-[14px] font-semibold leading-5 text-[var(--ai-ink-strong,var(--oh-text))]">
                {zh ? "优先查看" : "Review first"}
              </h4>
              <span className="text-[12px] leading-5 text-[var(--ai-ink-soft,var(--oh-text-secondary))]">
                {zh ? `建议清单前 ${items.length} 项` : `First ${items.length} suggestions`}
              </span>
            </div>
            <ol className="divide-y divide-[var(--ai-line,var(--oh-border))] overflow-hidden rounded-xl border border-[var(--ai-line,var(--oh-border))] bg-[var(--ai-surface,var(--oh-surface-elevated))]">
              {items.map((item, index) => {
                const stockClass = item.stock?.kind === "out"
                  ? "bg-[var(--brand-danger-tint)] text-[var(--brand-danger)]"
                  : item.stock?.kind === "low"
                    ? "bg-[var(--brand-warning-tint)] text-[var(--brand-warning)]"
                    : "bg-[var(--ai-surface-soft,var(--oh-surface-muted))] text-[var(--ai-ink-soft,var(--oh-text-secondary))]";
                return (
                  <li
                    key={`${item.name}-${index}`}
                    className="grid grid-cols-1 items-center gap-2.5 px-4 py-2.5 sm:grid-cols-[minmax(0,1fr)_auto] sm:gap-6 sm:py-2"
                  >
                    <div className="flex min-w-0 items-start gap-3">
                      <span
                        className="mt-0.5 flex h-6 w-6 shrink-0 items-center justify-center rounded-md bg-[var(--ai-surface-soft,var(--oh-surface-muted))] text-[12px] font-semibold leading-4 tabular-nums text-[var(--ai-ink-soft,var(--oh-text-secondary))]"
                        aria-hidden="true"
                      >
                        {index + 1}
                      </span>
                      <div className="min-w-0 flex-1">
                        <p className="break-words text-[15px] font-semibold leading-6 text-[var(--ai-ink-strong,var(--oh-text))] [overflow-wrap:anywhere]">
                          {item.name}
                        </p>
                        {item.stock || item.pack || item.leadTimeLabel || item.notes.length > 0 ? (
                          <div className="mt-1 flex flex-wrap items-center gap-x-2.5 gap-y-1.5 text-[12px] leading-5 text-[var(--ai-ink-soft,var(--oh-text-secondary))] sm:text-[13px]">
                            {item.stock ? (
                              <span
                                className={cn(
                                  "inline-flex items-center gap-1 rounded-md px-1.5 py-0.5 text-[12px] font-medium leading-4",
                                  stockClass,
                                )}
                              >
                                {item.stock.kind === "out" ? (
                                  <CircleAlert size={12} strokeWidth={2} className="shrink-0" aria-hidden="true" />
                                ) : null}
                                {item.stock.label}
                              </span>
                            ) : null}
                            {item.pack ? <span>{item.pack}</span> : null}
                            {item.leadTimeLabel ? (
                              <span className="inline-flex items-start gap-1.5">
                                <Clock3 size={13} strokeWidth={1.8} className="mt-1 shrink-0" aria-hidden="true" />
                                <span>
                                  {item.leadTimeLabel}
                                  {item.leadTimeDetail ? (
                                    <span className="text-[var(--ai-ink-soft,var(--oh-text-secondary))]">
                                      {`（${item.leadTimeDetail}）`}
                                    </span>
                                  ) : null}
                                  {item.arrivalDate ? (
                                    <>
                                      {" · "}
                                      {zh ? "预计 " : "Est. "}
                                      {formatReplenishmentDate(item.arrivalDate, zh)}
                                      {zh ? " 到货" : " arrival"}
                                    </>
                                  ) : null}
                                </span>
                              </span>
                            ) : null}
                            {item.notes.map((note, noteIndex) => (
                              <span key={`${note}-${noteIndex}`}>{note}</span>
                            ))}
                          </div>
                        ) : null}
                      </div>
                    </div>
                    <div className="flex items-baseline gap-1.5 pl-9 sm:flex-col sm:items-end sm:gap-0 sm:pl-0">
                      <span className="text-[12px] leading-5 text-[var(--ai-ink-soft,var(--oh-text-secondary))]">
                        {zh ? "建议订购" : "Suggested order"}
                      </span>
                      <span className="ml-auto inline-flex items-baseline whitespace-nowrap sm:ml-0">
                        <strong className="text-[24px] font-semibold leading-7 tracking-[-0.015em] tabular-nums text-[var(--ai-ink-strong,var(--oh-text))]">
                          {metric(item.quantity)}
                        </strong>
                        <span className="ml-1 text-[12px] font-medium leading-5 text-[var(--ai-ink-soft,var(--oh-text-secondary))]">
                          {item.unit}
                        </span>
                      </span>
                    </div>
                  </li>
                );
              })}
            </ol>
          </div>
        ) : null}
      </div>

      {provenance.sourceLabel || provenance.timestamps.length > 0 || hasDetails ? (
        <footer className="border-t border-[var(--ai-line,var(--oh-border))] bg-[var(--ai-surface-soft,var(--oh-surface))]/45 px-5 py-2.5">
          <div className="flex flex-col gap-1 sm:flex-row sm:items-center sm:gap-4">
            <div className="flex flex-wrap items-center gap-x-3.5 gap-y-1.5 text-[12px] leading-5 text-[var(--ai-ink-soft,var(--oh-text-secondary))]">
              {provenance.sourceLabel ? (
                <span className="inline-flex items-center gap-1.5">
                  <Database size={13} strokeWidth={1.8} className="shrink-0" aria-hidden="true" />
                  {provenance.sourceLabel}
                </span>
              ) : null}
              {provenance.timestamps.length > 0 ? (
                <span className="inline-flex flex-wrap items-center gap-x-1.5 gap-y-1">
                  <Clock3 size={13} strokeWidth={1.8} className="shrink-0" aria-hidden="true" />
                  {provenance.timestamps.map((timestamp, index) => (
                    <Fragment key={timestamp.kind}>
                      {index > 0 ? <span aria-hidden="true" className="px-0.5">·</span> : null}
                      <span>
                        {timestampLabel[timestamp.kind]}{" "}
                        <time dateTime={timestamp.value} title={timestamp.value} className="tabular-nums">
                          {formatReplenishmentTimestamp(timestamp.value, provenance.timeZone, zh)}
                        </time>
                      </span>
                    </Fragment>
                  ))}
                  {timeZoneLabel ? <span>（{timeZoneLabel}）</span> : null}
                </span>
              ) : null}
            </div>
            {hasDetails ? (
              <button
                type="button"
                data-replenishment-notes
                aria-expanded={dataNotesOpen}
                aria-controls={dataNotesId}
                onClick={() => setDataNotesOpen((open) => !open)}
                className="inline-flex min-h-11 w-fit shrink-0 cursor-pointer items-center gap-1 rounded-md text-[13px] font-medium leading-5 text-[var(--ai-ink-soft,var(--oh-text-secondary))] outline-none transition-colors hover:text-[var(--ai-ink-strong,var(--oh-text))] focus-visible:ring-2 focus-visible:ring-[var(--ai-focus,var(--brand-focus))] focus-visible:ring-offset-2 focus-visible:ring-offset-[var(--ai-surface,var(--oh-surface-elevated))] motion-reduce:transition-none sm:ml-auto"
              >
                {zh ? "查看统计口径" : "View data notes"}
                <ChevronDown
                  size={15}
                  strokeWidth={1.9}
                  className={cn("transition-transform motion-reduce:transition-none", dataNotesOpen && "rotate-180")}
                  aria-hidden="true"
                />
              </button>
            ) : null}
          </div>
          {hasDetails && dataNotesOpen ? (
            <div id={dataNotesId} className="mt-1">
              {showRawSource ? (
                <p className="whitespace-pre-wrap break-words rounded-lg bg-[var(--ai-surface,var(--oh-surface-elevated))] px-3.5 py-3 text-[12px] leading-5 text-[var(--ai-ink-soft,var(--oh-text-secondary))]">
                  {provenance.sourceNote}
                </p>
              ) : (
                <dl className="grid gap-x-4 gap-y-2 rounded-lg bg-[var(--ai-surface,var(--oh-surface-elevated))] px-3.5 py-3 text-[12px] leading-5 sm:grid-cols-[84px_minmax(0,1fr)]">
                  {detailRows.map((row) => (
                    <Fragment key={row.label}>
                      <dt className="font-medium text-[var(--ai-ink-soft,var(--oh-text-secondary))]">{row.label}</dt>
                      <dd className="min-w-0 break-words text-[var(--ai-ink-strong,var(--oh-text))]">{row.value}</dd>
                    </Fragment>
                  ))}
                </dl>
              )}
            </div>
          ) : null}
        </footer>
      ) : null}
    </section>
  );
}
