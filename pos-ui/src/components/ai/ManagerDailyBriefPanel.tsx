"use client";

import { useEffect, useRef, useState, type RefObject } from "react";
import Link from "next/link";
import { Check, CheckCheck, ChevronRight, CircleAlert, RefreshCw, ThumbsDown, X } from "lucide-react";
import { useDialogFocus } from "@/hooks/useDialogFocus";
import { useAuth } from "@/lib/auth";
import { groupManagerDailyBriefCards, type AiManagerDailyBriefGroup } from "@/lib/manager-daily-brief-groups";
import {
  fetchAiManagerDailyBrief,
  refreshAiManagerDailyBrief,
  sendAiManagerDailyBriefFeedback,
  type AiManagerDailyBrief,
  type AiManagerDailyBriefCard,
} from "@/lib/api";
import { loadAssistantPreferences, type AssistantResponseLanguage } from "@/lib/assistant-preferences";
import { DailyBriefActionItems } from "@/components/ai/DailyBriefActionItems";

type FeedbackStatus = "CONFIRMED" | "INVALID" | "RESOLVED";

const groupLabels: Record<string, { en: string; zh: string }> = {
  INVENTORY_DATA_QUALITY: { en: "Inventory data quality", zh: "库存数据质量" },
  NEGATIVE_STOCK: { en: "Negative stock", zh: "负库存" },
  RECENT_SALES_NO_STOCK: { en: "Sales with no stock", zh: "有销量但无库存" },
  SUPPLIER_DATA_MISSING: { en: "Supplier details", zh: "供应商资料" },
  COST_DATA_MISSING: { en: "Cost data", zh: "成本资料" },
  STORE_GROSS_PROFIT: { en: "Gross profit", zh: "毛利" },
  STORE_REVENUE_TREND: { en: "Takings", zh: "营业额" },
  COST_ABOVE_PRICE: { en: "Cost above pricing basis", zh: "成本高于定价基准" },
  REFUND_ANOMALY: { en: "Refunds", zh: "退款" },
  EXPIRING_STOCK: { en: "Expiring batches", zh: "临期批次" },
};

export function ManagerDailyBriefPanel({ responseLanguage, fullWidth = false, embedded = false }: {
  responseLanguage?: AssistantResponseLanguage;
  fullWidth?: boolean;
  /** Renders without page margins/border so it can sit inside a dialog. */
  embedded?: boolean;
}) {
  const { ready, hasPermission, user } = useAuth();
  // The dashboard mounts the panel without a language prop; read the saved assistant preference once,
  // lazily. The panel renders nothing until auth is ready, so this cannot cause a hydration mismatch.
  const [savedLanguage] = useState<AssistantResponseLanguage>(() => loadAssistantPreferences().responseLanguage);
  const language = responseLanguage ?? savedLanguage;
  const allowed = ready && hasPermission("ai.manager.brief.read");
  const scope = `${user?.vendorId ?? "unknown"}:${user?.outletId ?? "unknown"}`;
  const [briefState, setBriefState] = useState<{ scope: string; value: AiManagerDailyBrief } | null>(null);
  const brief = briefState?.scope === scope ? briefState.value : null;
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [errorState, setErrorState] = useState<{ scope: string; message: string } | null>(null);
  const error = errorState?.scope === scope ? errorState.message : null;
  const [feedbackState, setFeedbackState] = useState<{ scope: string; values: Record<string, FeedbackStatus> } | null>(null);
  const feedback = feedbackState?.scope === scope ? feedbackState.values : {};
  const [selectedGroupType, setSelectedGroupType] = useState<string | null>(null);
  const closeButtonRef = useRef<HTMLButtonElement>(null);
  const chinese = language === "zh";
  const groups = brief ? groupManagerDailyBriefCards(brief.cards) : [];
  const selectedGroup = groups.find((group) => group.type === selectedGroupType) ?? null;
  const briefSummary = brief && groups.length > 0
    ? (chinese ? `${brief.cards.length} 项待核对，分为 ${groups.length} 类。` : `${brief.cards.length} items to review across ${groups.length} categories.`)
    : brief ? (chinese ? brief.summaryZh : brief.summaryEn) : "";

  useDialogFocus(Boolean(selectedGroup), () => setSelectedGroupType(null), selectedGroupType, closeButtonRef);

  useEffect(() => {
    if (!allowed) return;
    let active = true;
    fetchAiManagerDailyBrief()
      .then((value) => { if (active) { setBriefState({ scope, value }); setFeedbackState({ scope, values: {} }); setErrorState(null); } })
      .catch((cause: unknown) => { if (active) setErrorState({ scope, message: cause instanceof Error ? cause.message : "Could not load the daily brief." }); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [allowed, scope]);

  if (!allowed) return null;

  const refresh = async () => {
    if (refreshing) return;
    setRefreshing(true);
    try {
      const next = await refreshAiManagerDailyBrief();
      setBriefState({ scope, value: next });
      setFeedbackState({ scope, values: {} });
      setSelectedGroupType(null);
      setErrorState(null);
    } catch (cause) {
      setErrorState({ scope, message: cause instanceof Error ? cause.message : "Could not refresh the daily brief." });
    } finally {
      setRefreshing(false);
    }
  };

  const submitFeedback = async (card: AiManagerDailyBriefCard, status: FeedbackStatus) => {
    if (!brief) return;
    try {
      await sendAiManagerDailyBriefFeedback(brief.id, card.id, status);
      setFeedbackState((current) => ({
        scope,
        values: { ...(current?.scope === scope ? current.values : {}), [card.id]: status },
      }));
      setErrorState(null);
    } catch (cause) {
      setErrorState({ scope, message: cause instanceof Error ? cause.message : "Could not save feedback." });
    }
  };

  const qualityStatus = brief?.dataQuality.status.toUpperCase();
  const qualityLabel = qualityStatus === "FRESH"
    ? (chinese ? "库存数据已更新" : "Inventory data is up to date")
    : qualityStatus === "STALE"
      ? (chinese ? "库存数据不完整" : "Inventory data is incomplete")
      : qualityStatus === "UNAVAILABLE"
        ? (chinese ? "库存数据不可用" : "Inventory data unavailable")
        : (chinese ? "部分库存记录需要核对" : "Some stock records need review");

  return (
    <section aria-labelledby="manager-brief-title" className={embedded ? "relative z-10 w-full" : `relative z-10 mx-auto mb-6 w-full ${fullWidth ? "max-w-none" : "max-w-[1080px]"} border-b border-[var(--oh-border)] pb-5`}>
      <header className="flex flex-wrap items-start justify-between gap-3">
        <div className="min-w-0">
          <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
            <h2 id="manager-brief-title" className="text-lg font-semibold text-[var(--oh-text)]">
              {chinese ? "每日经营摘要" : "Daily store brief"}
            </h2>
            {brief && <span className="text-xs text-[var(--oh-muted)]">{formatBriefDate(brief.businessDate, chinese)}</span>}
          </div>
          {brief && <p className="mt-1 text-sm text-[var(--oh-text-secondary)]">{briefSummary}</p>}
          {brief && <p className="mt-1 flex flex-wrap items-center gap-x-2 text-xs text-[var(--oh-muted)]">
            <span>{qualityLabel}</span>
            {brief.dataQuality.productCoverage != null && <span>{chinese ? `覆盖率 ${Math.round(brief.dataQuality.productCoverage * 100)}%` : `${Math.round(brief.dataQuality.productCoverage * 100)}% coverage`}</span>}
            {brief.dataAsOf && <span>{chinese ? "最近更新" : "Updated"} {new Intl.DateTimeFormat(chinese ? "zh-CN" : "en-AU", { dateStyle: "medium", timeStyle: "short", timeZone: brief.timezone }).format(new Date(brief.dataAsOf))}</span>}
          </p>}
        </div>
        <button type="button" onClick={() => void refresh()} disabled={refreshing || loading} className="inline-flex h-10 shrink-0 items-center gap-2 rounded-md border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 text-sm font-medium text-[var(--oh-text)] hover:bg-[var(--oh-surface)] disabled:cursor-wait disabled:opacity-60">
          <RefreshCw size={15} className={refreshing ? "animate-spin" : ""} />
          {chinese ? "刷新摘要" : "Refresh brief"}
        </button>
      </header>

      {(loading || (!brief && !error)) && <p role="status" className="mt-3 text-sm text-[var(--oh-muted)]">{chinese ? "正在读取门店数据…" : "Loading store data…"}</p>}
      {error && <p role="alert" className="mt-3 flex items-start gap-2 text-sm text-rose-700"><CircleAlert size={16} className="mt-0.5 shrink-0" />{error}</p>}
      {brief && brief.cards.length === 0 && !loading && <p className="mt-4 text-sm text-[var(--oh-muted)]">{chinese ? "目前没有发现需要核对的库存或商品资料异常。" : "No inventory or catalogue exceptions need review right now."}</p>}

      {groups.length > 0 && <ul aria-label={chinese ? "问题类别" : "Issue categories"} className="mt-4 grid gap-3 sm:grid-cols-2">
        {groups.map((group) => <li key={group.type}><BriefGroupCard group={group} chinese={chinese} onOpen={() => setSelectedGroupType(group.type)} /></li>)}
      </ul>}

      <DailyBriefActionItems chinese={chinese} scope={scope} />

      {selectedGroup && brief && <BriefDetailsDialog
        group={selectedGroup}
        brief={brief}
        chinese={chinese}
        feedback={feedback}
        error={error}
        closeButtonRef={closeButtonRef}
        onClose={() => setSelectedGroupType(null)}
        onFeedback={submitFeedback}
      />}
    </section>
  );
}

function formatBriefDate(businessDate: string, chinese: boolean): string {
  const date = new Date(`${businessDate}T12:00:00Z`);
  if (!Number.isFinite(date.getTime())) return businessDate;
  return new Intl.DateTimeFormat(chinese ? "zh-CN" : "en-AU", { dateStyle: "medium", timeZone: "UTC" }).format(date);
}

function BriefGroupCard({ group, chinese, onOpen }: { group: AiManagerDailyBriefGroup; chinese: boolean; onOpen: () => void }) {
  const first = group.cards[0];
  const category = groupLabels[group.type];
  const title = category ? (chinese ? category.zh : category.en) : (chinese ? first.titleZh : first.titleEn);
  const productCount = group.cards.filter((card) => card.productId != null).length;
  const summary = productCount > 0
    ? (chinese ? `${productCount} 个商品需要核对` : `${productCount} ${productCount === 1 ? "product" : "products"} need review`)
    : (chinese ? first.summaryZh : first.summaryEn);

  return <button type="button" onClick={onOpen} aria-haspopup="dialog" className="group flex h-full w-full items-start justify-between gap-4 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4 text-left shadow-[0_1px_2px_rgba(15,23,42,.04)] transition hover:-translate-y-0.5 hover:border-[var(--oh-primary)]/45 hover:shadow-[0_10px_24px_rgba(20,34,57,.10)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)] focus-visible:ring-offset-2">
    <span className="min-w-0 flex-1">
      <span className="flex items-center gap-2">
        <span className="truncate text-sm font-semibold text-[var(--oh-text)]">{title}</span>
        <span className="shrink-0 rounded-full bg-[var(--oh-orange-light)] px-2 py-0.5 text-xs font-semibold text-[var(--oh-primary)]">{group.cards.length}</span>
      </span>
      <span className="mt-2 block text-[13px] leading-5 text-[var(--oh-text-secondary)]">{summary}</span>
      {first.productName && <span title={first.productName} className="mt-1 block truncate text-xs text-[var(--oh-muted)]">{chinese ? "例如：" : "Example: "}{first.productName}</span>}
    </span>
    <span className="mt-0.5 flex shrink-0 items-center gap-1 text-xs font-medium text-[var(--oh-primary)]">{chinese ? "查看" : "View"}<ChevronRight size={16} className="text-[var(--oh-muted)] transition-transform group-hover:translate-x-0.5" /></span>
  </button>;
}

function BriefDetailsDialog({ group, brief, chinese, feedback, error, closeButtonRef, onClose, onFeedback }: {
  group: AiManagerDailyBriefGroup;
  brief: AiManagerDailyBrief;
  chinese: boolean;
  feedback: Record<string, FeedbackStatus>;
  error: string | null;
  closeButtonRef: RefObject<HTMLButtonElement | null>;
  onClose: () => void;
  onFeedback: (card: AiManagerDailyBriefCard, status: FeedbackStatus) => void;
}) {
  const category = groupLabels[group.type];
  const title = category ? (chinese ? category.zh : category.en) : (chinese ? group.cards[0].titleZh : group.cards[0].titleEn);

  return <div className="fixed inset-0 z-[10000] flex items-center justify-center bg-slate-950/45 p-3 backdrop-blur-sm sm:p-6" onMouseDown={(event) => { if (event.target === event.currentTarget) onClose(); }}>
    <section role="dialog" aria-modal="true" aria-labelledby="brief-dialog-title" className="flex max-h-[min(86vh,760px)] w-full max-w-[780px] flex-col overflow-hidden rounded-2xl border border-white/80 bg-[var(--oh-surface-elevated)] shadow-[0_24px_80px_rgba(20,34,57,.28)]">
      <header className="flex shrink-0 items-start justify-between gap-4 border-b border-[var(--oh-border)] px-5 py-4 sm:px-6">
        <div>
          <h2 id="brief-dialog-title" className="text-lg font-semibold text-[var(--oh-text)]">{title}</h2>
          <p className="mt-1 text-sm text-[var(--oh-muted)]">{group.cards.length} {chinese ? "项 · " : group.cards.length === 1 ? "item · " : "items · "}{formatBriefDate(brief.businessDate, chinese)}</p>
        </div>
        <button ref={closeButtonRef} type="button" aria-label={chinese ? "关闭详情" : "Close details"} onClick={onClose} className="flex h-10 w-10 shrink-0 items-center justify-center rounded-full text-[var(--oh-muted)] transition hover:bg-[var(--oh-surface)] hover:text-[var(--oh-text)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)]"><X size={18} /></button>
      </header>
      <div className="min-h-0 flex-1 overflow-y-auto px-5 py-3 sm:px-6">
        <ul className="divide-y divide-[var(--oh-border)]">
          {group.cards.map((card) => <BriefDetailRow key={card.id} card={card} chinese={chinese} status={feedback[card.id]} onFeedback={onFeedback} />)}
        </ul>
        {error && <p role="alert" className="mt-3 text-sm text-rose-700">{error}</p>}
      </div>
    </section>
  </div>;
}

function BriefDetailRow({ card, chinese, status, onFeedback }: {
  card: AiManagerDailyBriefCard;
  chinese: boolean;
  status?: FeedbackStatus;
  onFeedback: (card: AiManagerDailyBriefCard, status: FeedbackStatus) => void;
}) {
  const title = chinese ? card.titleZh : card.titleEn;
  return <li className="py-4 first:pt-2 last:pb-2">
    <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
      <h3 className="text-sm font-semibold text-[var(--oh-text)]">{title}{card.productName ? ` · ${card.productName}` : ""}</h3>
      {card.requiresReview && <span className="text-xs font-medium text-amber-800">{chinese ? "需人工核对" : "Review required"}</span>}
    </div>
    <p className="mt-1 text-sm leading-5 text-[var(--oh-text-secondary)]">{chinese ? card.summaryZh : card.summaryEn}</p>
    {Object.keys(card.evidence).length > 0 && <dl className="mt-2 flex flex-wrap gap-x-4 gap-y-1 text-xs text-[var(--oh-muted)]">
      {Object.entries(card.evidence).map(([key, value]) => <div key={key} className="flex gap-1"><dt>{evidenceLabel(key, chinese)}:</dt><dd>{evidenceValue(key, value, chinese)}</dd></div>)}
    </dl>}
    <div className="mt-3 flex flex-wrap items-center gap-2">
      <Link href={card.detailsHref} className="inline-flex min-h-9 items-center pr-2 text-sm font-medium text-[var(--oh-primary)] underline-offset-2 hover:underline">{chinese ? card.actionZh : card.actionEn}</Link>
      <button type="button" aria-pressed={status === "CONFIRMED"} onClick={() => onFeedback(card, "CONFIRMED")} className={`inline-flex min-h-9 items-center gap-1.5 rounded-md border px-2.5 text-xs font-medium ${status === "CONFIRMED" ? "border-emerald-600 bg-emerald-50 text-emerald-900" : "border-[var(--oh-border)] hover:bg-[var(--oh-surface)]"}`}><Check size={14} />{chinese ? "有效" : "Valid"}</button>
      <button type="button" aria-pressed={status === "INVALID"} onClick={() => onFeedback(card, "INVALID")} className={`inline-flex min-h-9 items-center gap-1.5 rounded-md border px-2.5 text-xs font-medium ${status === "INVALID" ? "border-rose-600 bg-rose-50 text-rose-900" : "border-[var(--oh-border)] hover:bg-[var(--oh-surface)]"}`}><ThumbsDown size={14} />{chinese ? "无效" : "Invalid"}</button>
      <button type="button" aria-pressed={status === "RESOLVED"} onClick={() => onFeedback(card, "RESOLVED")} className={`inline-flex min-h-9 items-center gap-1.5 rounded-md border px-2.5 text-xs font-medium ${status === "RESOLVED" ? "border-sky-600 bg-sky-50 text-sky-900" : "border-[var(--oh-border)] hover:bg-[var(--oh-surface)]"}`}><CheckCheck size={14} />{chinese ? "已处理" : "Resolved"}</button>
      {status && <span className="sr-only" role="status">{chinese ? "反馈已记录" : "Feedback recorded"}</span>}
    </div>
  </li>;
}

function evidenceLabel(key: string, chinese: boolean): string {
  if (chinese) {
    return ({ source: "来源", onHand: "在手库存", recentSalesUnits: "近 7 天销量", status: "数据状态", expectedProducts: "应有商品", capturedProducts: "已采集商品", coverage: "覆盖率", gapDays: "缺失天数", issue: "问题" } as Record<string, string>)[key] ?? key;
  }
  return ({ source: "Source", onHand: "On hand", recentSalesUnits: "Sales, 7d", status: "Data status", expectedProducts: "Expected products", capturedProducts: "Captured products", coverage: "Coverage", gapDays: "Missing days", issue: "Issue" } as Record<string, string>)[key] ?? key;
}

function evidenceValue(key: string, value: unknown, chinese: boolean): string {
  if (key === "source") {
    if (String(value).includes("STOCK_AND_COMPLETED_SALES")) return chinese ? "Orithos 库存和已完成销售" : "Orithos stock and completed sales";
    if (String(value).includes("PRODUCT_COST")) return chinese ? "Orithos 商品成本资料" : "Orithos product cost records";
    if (String(value).includes("PRODUCT_CATALOGUE")) return chinese ? "Orithos 商品目录" : "Orithos product catalogue";
  }
  return String(value);
}
