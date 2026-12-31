"use client";

import type { ReactNode } from "react";
import {
  ArrowRight,
  ArrowUpRight,
  BadgeDollarSign,
  CalendarDays,
  CircleAlert,
  Clock3,
  Database,
  Info,
  PackageSearch,
  ShoppingBasket,
  Sparkles,
  Tags,
  TrendingUp,
  Trophy,
  TriangleAlert,
  Wine,
} from "lucide-react";
import type { AssistantCardCta } from "@/lib/assistant-card-cta";
import type {
  BriefMeta,
  PricingBriefView,
  ProductCountView,
  RankingBriefView,
  RecommendationBriefView,
  SalesSummaryView,
} from "@/lib/assistant-briefs";
import { formatAud } from "@/lib/assistant-briefs";
import { cn } from "@/lib/utils";

export type BriefStatus = {
  tone: "ready" | "empty" | "partial" | "unavailable";
  label: string;
};

interface ActionProps {
  status: BriefStatus;
  cta: AssistantCardCta | null;
  busy?: boolean;
  onOpenLink: (href: string) => void;
}

const CARD_FRAME =
  "overflow-hidden rounded-[20px] border border-[var(--ai-line,var(--oh-border))] bg-[var(--ai-surface,var(--oh-surface-elevated))] text-[var(--ai-ink,var(--oh-text))] shadow-[0_1px_0_rgba(255,255,255,0.55)_inset,0_24px_54px_-38px_rgba(24,43,34,0.48)] backdrop-blur-[16px]";
const MUTED = "text-[var(--ai-ink-soft,var(--oh-text-secondary))]";
const LINE = "border-[var(--ai-line,var(--oh-border))]";
const SURFACE_SOFT = "bg-[var(--ai-surface-soft,var(--oh-surface-muted))]";
const ACCENT = "text-[var(--ai-accent,var(--oh-primary))]";
const ACCENT_SOFT = "bg-[var(--ai-accent-soft,var(--oh-orange-light))]";
const STATUS_TONE: Record<BriefStatus["tone"], string> = {
  ready: "bg-[var(--brand-success-tint)] text-[var(--brand-success)]",
  partial: "bg-[var(--brand-warning-tint)] text-[var(--brand-warning)]",
  empty: "bg-[var(--oh-surface-muted)] text-[var(--oh-text-secondary)]",
  unavailable: "bg-[var(--brand-danger-tint)] text-[var(--brand-danger)]",
};

function BriefStatusPill({ status }: { status: BriefStatus }) {
  return (
    <span
      className={cn(
        "inline-flex min-h-6 shrink-0 items-center gap-1.5 rounded-full px-2 py-0.5 text-[12px] font-medium leading-4",
        STATUS_TONE[status.tone],
      )}
    >
      <span className="h-1.5 w-1.5 shrink-0 rounded-full bg-current" aria-hidden="true" />
      {status.label}
    </span>
  );
}

function BriefAction({ cta, busy = false, onOpenLink }: Pick<ActionProps, "cta" | "busy" | "onOpenLink">) {
  if (!cta) return null;
  return (
    <button
      type="button"
      disabled={busy}
      onClick={() => onOpenLink(cta.href)}
      className="inline-flex min-h-11 w-full shrink-0 cursor-pointer items-center justify-center gap-2 rounded-xl bg-[var(--ai-action,var(--brand-control))] px-4 text-[13px] font-semibold leading-5 text-[var(--ai-action-ink,var(--brand-on-control))] outline-none transition-colors hover:bg-[var(--ai-action-hover,var(--brand-control-hover))] focus-visible:ring-2 focus-visible:ring-[var(--ai-focus,var(--brand-focus))] focus-visible:ring-offset-2 focus-visible:ring-offset-[var(--ai-surface,var(--oh-surface-elevated))] motion-reduce:transition-none disabled:cursor-not-allowed disabled:opacity-50 sm:w-auto"
    >
      {cta.label}
      <ArrowUpRight size={16} strokeWidth={1.9} aria-hidden="true" />
    </button>
  );
}

function BriefHeader({
  icon,
  title,
  subtitle,
  status,
  cta,
  busy,
  onOpenLink,
}: {
  icon: ReactNode;
  title: string;
  subtitle?: string | null;
} & ActionProps) {
  return (
    <header className="flex flex-col gap-4 sm:flex-row sm:items-start sm:justify-between">
      <div className="flex min-w-0 items-start gap-3.5">
        <span
          className={cn("mt-0.5 flex h-10 w-10 shrink-0 items-center justify-center rounded-xl", ACCENT_SOFT, ACCENT)}
          aria-hidden="true"
        >
          {icon}
        </span>
        <div className="min-w-0">
          <div className="flex flex-wrap items-center gap-2">
            <h3 className="text-[18px] font-semibold leading-6 tracking-[-0.015em] text-[var(--ai-ink-strong,var(--oh-text))]">
              {title}
            </h3>
            <BriefStatusPill status={status} />
          </div>
          {subtitle ? <p className={cn("mt-1 text-[13px] leading-5", MUTED)}>{subtitle}</p> : null}
        </div>
      </div>
      <BriefAction cta={cta} busy={busy} onOpenLink={onOpenLink} />
    </header>
  );
}

function BriefMetaFooter({ meta }: { meta: BriefMeta }) {
  const hasMeta = Boolean(meta.sourceLabel || meta.periodLabel || meta.timestampLabel || meta.storeLabel);
  if (!hasMeta) return null;
  const zh = meta.chinese;
  return (
    <footer className={cn("mt-4 flex flex-wrap items-center gap-x-3.5 gap-y-1.5 border-t pt-3 text-[12px] leading-5", MUTED, LINE)}>
      {meta.sourceLabel ? (
        <span className="inline-flex items-center gap-1.5">
          <Database size={13} strokeWidth={1.8} className="shrink-0" aria-hidden="true" />
          {meta.sourceLabel}
        </span>
      ) : null}
      {meta.periodLabel ? (
        <span className="inline-flex items-center gap-1.5">
          <CalendarDays size={13} strokeWidth={1.8} className="shrink-0" aria-hidden="true" />
          {zh ? "期间" : "Period"} {meta.periodLabel}
        </span>
      ) : null}
      {meta.timestampLabel ? (
        <span className="inline-flex items-start gap-1.5">
          <Clock3 size={13} strokeWidth={1.8} className="mt-0.5 shrink-0" aria-hidden="true" />
          <span>
            {zh ? "数据时间" : "Data as of"}{" "}
            <time dateTime={meta.timestampRaw ?? undefined} title={meta.timestampRaw ?? undefined} className="tabular-nums">
              {meta.timestampLabel}
            </time>
            {meta.timeZoneLabel ? (
              <span className="ml-1.5 inline-block whitespace-nowrap">
                {zh ? `（${meta.timeZoneLabel}）` : `(${meta.timeZoneLabel})`}
              </span>
            ) : null}
          </span>
        </span>
      ) : null}
      {meta.timeZoneLabel && !meta.timestampLabel ? (
        <span>{zh ? `（${meta.timeZoneLabel}）` : `(${meta.timeZoneLabel})`}</span>
      ) : null}
      {meta.storeLabel ? <span>{meta.storeLabel}</span> : null}
    </footer>
  );
}

export function SalesSummaryCard({
  view,
  status,
  cta,
  busy,
  onOpenLink,
}: { view: SalesSummaryView } & ActionProps) {
  const zh = view.chinese;
  const averageTicket = view.transactions && view.transactions > 0 ? view.revenue / view.transactions : null;
  const transactionText = view.transactions === null
    ? zh ? "未提供" : "n/a"
    : new Intl.NumberFormat(zh ? "zh-CN" : "en-AU").format(view.transactions);
  return (
    <article data-assistant-brief="sales" aria-label={view.title} className={CARD_FRAME}>
      <div className="px-4 py-4 sm:px-5">
        <BriefHeader
          icon={<TrendingUp size={19} strokeWidth={1.8} />}
          title={view.title}
          subtitle={zh ? "本期销售表现概览。" : "A quick look at sales for this period."}
          status={status}
          cta={cta}
          busy={busy}
          onOpenLink={onOpenLink}
        />
        {/* The assistant panel is ~420px wide on desktop, so the metrics use a
            two-column grid that fits the panel rather than viewport breakpoints. */}
        <div className={cn("mt-4 grid grid-cols-2 gap-px overflow-hidden rounded-2xl border", LINE, SURFACE_SOFT)}>
          <div className="col-span-2 min-w-0 px-4 py-4 sm:px-5">
            <p className={cn("text-[12px] font-medium leading-5", MUTED)}>{zh ? "销售额" : "Sales"}</p>
            <p className="mt-1 break-words text-[29px] font-semibold leading-9 tracking-[-0.025em] tabular-nums text-[var(--ai-ink-strong,var(--oh-text))] [overflow-wrap:anywhere]">
              {formatAud(view.revenue)}
            </p>
          </div>
          <div className="min-w-0 bg-[var(--ai-surface,var(--oh-surface-elevated))] px-4 py-4">
            <p className={cn("text-[12px] font-medium leading-5", MUTED)}>{zh ? "交易笔数" : "Transactions"}</p>
            <p className="mt-1 break-words text-[23px] font-semibold leading-8 tracking-[-0.02em] tabular-nums text-[var(--ai-ink-strong,var(--oh-text))]">
              {transactionText}
            </p>
          </div>
          <div className="min-w-0 bg-[var(--ai-surface,var(--oh-surface-elevated))] px-4 py-4">
            <p className={cn("text-[12px] font-medium leading-5", MUTED)}>{zh ? "平均客单价" : "Avg. ticket"}</p>
            <p className="mt-1 break-words text-[23px] font-semibold leading-8 tracking-[-0.02em] tabular-nums text-[var(--ai-ink-strong,var(--oh-text))]">
              {averageTicket === null ? "—" : formatAud(averageTicket)}
            </p>
          </div>
        </div>
        {view.profit ? (
          <div
            className={cn(
              "mt-3 flex flex-wrap items-center justify-between gap-x-4 gap-y-2 rounded-xl border px-4 py-3",
              LINE,
              view.profit.amount === null ? "bg-[var(--brand-warning-tint)]" : SURFACE_SOFT,
            )}
          >
            <div className="flex min-w-0 items-center gap-2.5">
              {view.profit.amount === null ? (
                <TriangleAlert size={16} className="shrink-0 text-[var(--brand-warning)]" aria-hidden="true" />
              ) : (
                <TrendingUp size={16} className={cn("shrink-0", ACCENT)} aria-hidden="true" />
              )}
              <div className="min-w-0">
                <p className="text-[13px] font-semibold text-[var(--ai-ink-strong,var(--oh-text))]">{zh ? "毛利" : "Gross profit"}</p>
                {view.profit.note ? <p className={cn("text-[12px] leading-5", MUTED)}>{view.profit.note}</p> : null}
              </div>
            </div>
            <strong className={cn("text-[21px] font-semibold leading-7 tabular-nums", view.profit.amount === null ? "text-[var(--brand-warning)]" : "text-[var(--ai-ink-strong,var(--oh-text))]")}>
              {view.profit.amount === null ? (zh ? "暂不可用" : "Unavailable") : formatAud(view.profit.amount)}
            </strong>
          </div>
        ) : null}
        {view.note ? (
          <p className={cn("mt-3 flex items-start gap-1.5 text-[12px] leading-5", MUTED)}>
            <Info size={13} className="mt-1 shrink-0" aria-hidden="true" />
            <span>{view.note}</span>
          </p>
        ) : null}
        <BriefMetaFooter meta={view.meta} />
      </div>
    </article>
  );
}

export function RankingBriefCard({
  view,
  status,
  cta,
  busy,
  onOpenLink,
}: { view: RankingBriefView } & ActionProps) {
  const zh = view.chinese;
  const visibleItems = view.items.slice(0, 8);
  const unitNumber = new Intl.NumberFormat(zh ? "zh-CN" : "en-AU", { maximumFractionDigits: 2 });
  return (
    <article data-assistant-brief="ranking" aria-label={view.title} className={CARD_FRAME}>
      <div className="px-4 py-4 sm:px-5">
        <BriefHeader
          icon={<Trophy size={19} strokeWidth={1.8} />}
          title={view.title}
          subtitle={view.subtitle}
          status={status}
          cta={cta}
          busy={busy}
          onOpenLink={onOpenLink}
        />
        <ol className={cn("mt-4 divide-y overflow-hidden rounded-2xl border", LINE, SURFACE_SOFT)}>
          {visibleItems.map((item, index) => (
            <li
              key={`${item.name}-${index}`}
              className="flex flex-col gap-2 px-4 py-3.5 sm:flex-row sm:items-center sm:justify-between sm:gap-5"
            >
              <div className="flex min-w-0 items-start gap-3">
                <span
                  className={cn(
                    "mt-0.5 flex h-6 w-6 shrink-0 items-center justify-center rounded-lg text-[12px] font-semibold leading-4 tabular-nums",
                    index === 0
                      ? cn(ACCENT_SOFT, ACCENT)
                      : "bg-[var(--ai-surface,var(--oh-surface-elevated))] text-[var(--ai-ink-soft,var(--oh-text-secondary))]",
                  )}
                  aria-hidden="true"
                >
                  {index + 1}
                </span>
                <p className="min-w-0 break-words text-[14px] font-semibold leading-6 text-[var(--ai-ink-strong,var(--oh-text))] [overflow-wrap:anywhere]">
                  {item.name}
                </p>
              </div>
              <div className="flex shrink-0 flex-wrap items-baseline gap-x-4 gap-y-1 pl-9 tabular-nums sm:justify-end sm:pl-0">
                {item.unitsSold !== null ? (
                  <span className="text-[18px] font-semibold leading-7 text-[var(--ai-ink-strong,var(--oh-text))]">
                    {unitNumber.format(item.unitsSold)}
                    <span className={cn("ml-1 text-[12px] font-medium", MUTED)}>{zh ? "件" : "units"}</span>
                  </span>
                ) : null}
                {item.salesAmount !== null ? (
                  <span className={cn("text-[13px] font-medium leading-5", MUTED)}>
                    {formatAud(item.salesAmount)}
                  </span>
                ) : null}
              </div>
            </li>
          ))}
        </ol>
        {view.items.length > visibleItems.length ? (
          <p className={cn("mt-2 text-[12px] leading-5", MUTED)}>
            {zh ? `仅显示前 ${visibleItems.length} 项。` : `Showing the top ${visibleItems.length}.`}
          </p>
        ) : null}
        <BriefMetaFooter meta={view.meta} />
      </div>
    </article>
  );
}

export function PricingBriefCard({
  view,
  status,
  cta,
  busy,
  onOpenLink,
}: { view: PricingBriefView } & ActionProps) {
  const zh = view.chinese;
  return (
    <article data-assistant-brief="pricing" aria-label={view.title} className={CARD_FRAME}>
      <div className="px-4 py-4 sm:px-5">
        <BriefHeader
          icon={<BadgeDollarSign size={19} strokeWidth={1.8} />}
          title={view.title}
          subtitle={zh ? "按本店成本、税率和目标净毛利计算。" : "Based on store cost, tax and target net margin."}
          status={status}
          cta={cta}
          busy={busy}
          onOpenLink={onOpenLink}
        />
        {view.targetMarginPct !== null ? (
          <p className="mt-3 flex flex-wrap items-center gap-2">
            <span className={cn("inline-flex items-center gap-1.5 rounded-full px-2.5 py-1 text-[12px] font-medium leading-4", ACCENT_SOFT, ACCENT)}>
              <Tags size={13} strokeWidth={1.8} aria-hidden="true" />
              {zh ? `目标净毛利约 ${view.targetMarginPct}%` : `Target ≈ ${view.targetMarginPct}% net margin`}
            </span>
          </p>
        ) : null}
        <ol className={cn("mt-3 divide-y overflow-hidden rounded-2xl border bg-[var(--ai-surface-soft,var(--oh-surface-muted))]", LINE)}>
          {view.items.map((item, index) => (
            <li
              key={`${item.name}-${index}`}
              className="flex flex-col gap-2.5 px-4 py-3.5 sm:flex-row sm:items-center sm:justify-between sm:gap-5"
            >
              <div className="flex min-w-0 items-start gap-3">
                <span
                  className="mt-0.5 flex h-6 w-6 shrink-0 items-center justify-center rounded-lg bg-[var(--ai-surface,var(--oh-surface-elevated))] text-[12px] font-semibold leading-4 tabular-nums text-[var(--ai-ink-soft,var(--oh-text-secondary))]"
                  aria-hidden="true"
                >
                  {index + 1}
                </span>
                <div className="min-w-0">
                  <p className="break-words text-[14px] font-semibold leading-6 text-[var(--ai-ink-strong,var(--oh-text))] [overflow-wrap:anywhere]">
                    {item.name}
                  </p>
                  {item.status ? (
                    <span className="mt-1 inline-flex items-center gap-1 rounded-md bg-[var(--brand-warning-tint)] px-1.5 py-0.5 text-[12px] font-medium leading-4 text-[var(--brand-warning)]">
                      <TriangleAlert size={12} strokeWidth={1.9} aria-hidden="true" />
                      {item.status}
                    </span>
                  ) : null}
                </div>
              </div>
              <div className="flex shrink-0 items-center gap-2 pl-9 sm:pl-0">
                {item.currentPrice !== null ? (
                  <span className={cn("text-[15px] font-medium tabular-nums", item.suggestedPrice !== null ? MUTED : "text-[var(--ai-ink-strong,var(--oh-text))]")}>
                    {formatAud(item.currentPrice)}
                  </span>
                ) : null}
                {item.suggestedPrice !== null ? (
                  <>
                    <ArrowRight size={15} className={MUTED} aria-hidden="true" />
                    <span className={cn("rounded-lg px-2 py-1 text-[18px] font-semibold leading-6 tabular-nums", ACCENT_SOFT, ACCENT)}>
                      {formatAud(item.suggestedPrice)}
                    </span>
                    {item.deltaPct !== null ? (
                      <span className="rounded-full bg-[var(--brand-success-tint)] px-2 py-0.5 text-[12px] font-semibold leading-4 tabular-nums text-[var(--brand-success)]">
                        {item.deltaPct > 0 ? "+" : ""}{item.deltaPct}%
                      </span>
                    ) : null}
                  </>
                ) : null}
              </div>
            </li>
          ))}
        </ol>
        <p className={cn("mt-3 flex items-start gap-1.5 text-[12px] leading-5", MUTED)}>
          <Info size={13} className="mt-1 shrink-0" aria-hidden="true" />
          <span>{view.guardrail}</span>
        </p>
        <BriefMetaFooter meta={view.meta} />
      </div>
    </article>
  );
}

export function RecommendationBriefCard({
  view,
  status,
  cta,
  busy,
  onOpenLink,
}: { view: RecommendationBriefView } & ActionProps) {
  const zh = view.chinese;
  const wine = view.kind === "wine";
  return (
    <article
      data-assistant-brief="recommendations"
      data-recommendation-kind={view.kind}
      aria-label={view.title}
      className={CARD_FRAME}
    >
      <div className="px-4 py-4 sm:px-5">
        <BriefHeader
          icon={wine ? <Wine size={19} strokeWidth={1.8} /> : <ShoppingBasket size={19} strokeWidth={1.8} />}
          title={view.title}
          subtitle={view.subtitle}
          status={status}
          cta={cta}
          busy={busy}
          onOpenLink={onOpenLink}
        />
        <ol className="mt-4 space-y-2.5">
          {view.items.map((item, index) => {
            const notes = [
              item.tags.join(" · "),
              item.saleQuantity && item.saleQuantity > 1
                ? zh ? `${item.saleQuantity} 件此价` : `${item.saleQuantity} for this price`
                : null,
              item.note,
            ].filter((part): part is string => Boolean(part));
            const match = item.matchPct === null ? null : Math.max(0, Math.min(100, item.matchPct));
            return (
              <li
                key={`${item.name}-${index}`}
                className={cn(
                  "rounded-2xl border px-4 py-3.5 text-[var(--ai-ink-strong,var(--oh-text))]",
                  LINE,
                  SURFACE_SOFT,
                )}
              >
                <div className="flex items-start justify-between gap-4">
                  <div className="min-w-0 flex-1">
                    <div className="flex flex-wrap items-center gap-1.5">
                      <span className={cn("inline-flex items-center gap-1 rounded-full px-2 py-0.5 text-[12px] font-semibold leading-4", ACCENT_SOFT, ACCENT)}>
                        <Sparkles size={12} strokeWidth={1.9} aria-hidden="true" />
                        {item.badge}
                      </span>
                      {item.matchPct !== null ? (
                        <span className={cn("text-[12px] leading-4", MUTED)}>
                          {zh ? `匹配度 ${item.matchPct}%` : `${item.matchPct}% match`}
                        </span>
                      ) : null}
                    </div>
                    <h4 className="mt-2 break-words text-[15px] font-semibold leading-6 text-[var(--ai-ink-strong,var(--oh-text))] [overflow-wrap:anywhere]">
                      {item.name}
                    </h4>
                    {notes.length > 0 ? (
                      <p className={cn("mt-1.5 break-words text-[12px] leading-5", MUTED)}>
                        {notes.join(" · ")}
                      </p>
                    ) : null}
                  </div>
                  <div className="shrink-0 text-right">
                    {item.price !== null ? (
                      <p className="text-[20px] font-semibold leading-7 tracking-[-0.015em] tabular-nums text-[var(--ai-ink-strong,var(--oh-text))]">
                        {formatAud(item.price)}
                      </p>
                    ) : null}
                    {item.stock ? (
                      <span
                        className={cn(
                          "mt-1.5 inline-flex items-center gap-1 rounded-md px-1.5 py-0.5 text-[12px] font-medium leading-4",
                          item.stock === "out"
                            ? "bg-[var(--brand-danger-tint)] text-[var(--brand-danger)]"
                            : "bg-[var(--brand-success-tint)] text-[var(--brand-success)]",
                        )}
                      >
                        {item.stock === "out" ? <CircleAlert size={12} strokeWidth={2} aria-hidden="true" /> : null}
                        {item.stock === "out"
                          ? (zh ? "缺货" : "Out of stock")
                          : item.stockQuantity !== null
                            ? (zh ? `库存 ${item.stockQuantity}` : `Stock ${item.stockQuantity}`)
                            : (zh ? "有货" : "In stock")}
                      </span>
                    ) : null}
                  </div>
                </div>
                {match !== null ? (
                  <div className="mt-3 h-1.5 overflow-hidden rounded-full bg-[var(--ai-line,var(--oh-border))]" aria-hidden="true">
                    <div
                      className="h-full rounded-full bg-[var(--ai-accent,var(--oh-primary))]"
                      style={{ width: `${match}%` }}
                    />
                  </div>
                ) : null}
              </li>
            );
          })}
        </ol>
      </div>
    </article>
  );
}

export function ProductCountCard({
  view,
  status,
  cta,
  busy,
  onOpenLink,
}: { view: ProductCountView } & ActionProps) {
  const zh = view.chinese;
  return (
    <article data-assistant-brief="product-count" aria-label={view.title} className={CARD_FRAME}>
      <div className="px-4 py-4 sm:px-5">
        <BriefHeader
          icon={<PackageSearch size={19} strokeWidth={1.8} />}
          title={view.title}
          subtitle={zh ? "当前商品目录概览。" : "Current product catalogue."}
          status={status}
          cta={cta}
          busy={busy}
          onOpenLink={onOpenLink}
        />
        <div className={cn("mt-4 rounded-2xl border px-4 py-4 sm:px-5", LINE, SURFACE_SOFT)}>
          <p className={cn("text-[12px] font-medium leading-5", MUTED)}>{zh ? "当前可售商品" : "Sellable products"}</p>
          <p className="mt-1 flex items-baseline gap-2">
            <strong className="text-[40px] font-semibold leading-[1.05] tracking-[-0.03em] tabular-nums text-[var(--ai-ink-strong,var(--oh-text))]">
              {new Intl.NumberFormat(zh ? "zh-CN" : "en-AU").format(view.count)}
            </strong>
            <span className={cn("text-[13px]", MUTED)}>{zh ? "个商品" : "items"}</span>
          </p>
          <p className={cn("mt-2 text-[12px] leading-5", MUTED)}>
            {zh ? "来自本店当前商品目录。" : "From the store's current product catalogue."}
          </p>
        </div>
        <BriefMetaFooter meta={view.meta} />
      </div>
    </article>
  );
}
