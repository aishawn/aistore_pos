"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { ChevronRight, Clock3, ShoppingCart, Tags, TrendingDown, type LucideIcon } from "lucide-react";
import { fetchRetailShadow } from "@/lib/ai-retail-shadow";
import { fetchProfitLeaks } from "@/lib/api";
import { backlogNeedsAction, fetchLeadTimeBacklog } from "@/lib/lead-time-backlog";

type ActionItem = {
  key: string;
  title: string;
  detail: string;
  source: string;
  link: string;
  linkLabel: string;
  icon: LucideIcon;
};

function formatAsOf(value: string | null): string {
  if (!value) return "";
  const date = new Date(value);
  if (!Number.isFinite(date.getTime())) return value;
  return new Intl.DateTimeFormat("en-AU", { dateStyle: "medium", timeStyle: "short" }).format(date);
}

/**
 * Dashboard action list built from read-only operational APIs. It does not call
 * the LLM; every number is deterministic and links to the surface that owns
 * the underlying work. Items with no data or no permission are simply omitted.
 */
export function DailyBriefActionItems({ chinese, scope }: { chinese: boolean; scope: string }) {
  const [items, setItems] = useState<ActionItem[]>([]);

  useEffect(() => {
    let active = true;
    Promise.allSettled([fetchRetailShadow(), fetchLeadTimeBacklog(), fetchProfitLeaks(28)])
      .then(([shadowResult, backlogResult, leaksResult]) => {
        if (!active) return;
        const next: ActionItem[] = [];

        if (shadowResult.status === "fulfilled") {
          const snapshot = shadowResult.value;
          const replenishment = snapshot.replenishment;
          const pending = replenishment
            && replenishment.recommendationId
            && (replenishment.status === "PENDING_APPROVAL" || replenishment.status === "DRAFT")
            && replenishment.summary.skusToOrder > 0;
          if (pending) {
            const summary = replenishment.summary;
            const value = summary.orderValueExGst == null ? "" : ` · A$${summary.orderValueExGst} ex GST`;
            next.push({
              key: "ai-replenishment",
              title: chinese ? "待审核的 AI 补货建议" : "AI replenishment suggestions to review",
              detail: `${summary.skusToOrder} SKU${summary.skusToOrder === 1 ? "" : "s"} · ${summary.unitsToOrder} units${value}`,
              source: `AI retail platform${replenishment.asOf ? ` · as of ${formatAsOf(replenishment.asOf)}` : ""}`,
              link: "/stock/replenishment#ai-replenishment-handoff",
              linkLabel: chinese ? "查看补货" : "Review replenishment",
              icon: ShoppingCart,
            });
          }
          const pricing = snapshot.pricing;
          if (pricing && pricing.summary.review > 0) {
            next.push({
              key: "ai-pricing",
              title: chinese ? "待审核的定价建议" : "AI pricing suggestions to review",
              detail: `${pricing.summary.review} price${pricing.summary.review === 1 ? "" : "s"} flagged for review`,
              source: `AI retail platform${pricing.asOf ? ` · as of ${formatAsOf(pricing.asOf)}` : ""}`,
              link: "/stock/price-suggestions",
              linkLabel: chinese ? "查看定价" : "Review pricing",
              icon: Tags,
            });
          }
        }

        if (backlogResult.status === "fulfilled") {
          const backlog = backlogResult.value;
          const summary = backlog.summary;
          if (backlogNeedsAction(backlog) && summary) {
            next.push({
              key: "lead-time-backlog",
              title: chinese ? "待确认的供应商交期" : "Supplier lead times to confirm",
              detail: `${summary.unresolvedSupplierCount} supplier${summary.unresolvedSupplierCount === 1 ? "" : "s"} · ${summary.recentlySoldUnresolvedProductTerms} recently sold product${summary.recentlySoldUnresolvedProductTerms === 1 ? "" : "s"} affected`,
              source: `AI retail platform${backlog.generatedAt ? ` · as of ${formatAsOf(backlog.generatedAt)}` : ""}`,
              link: "/stock/replenishment#supplier-lead-times",
              linkLabel: chinese ? "确认交期" : "Set lead times",
              icon: Clock3,
            });
          }
        }

        if (leaksResult.status === "fulfilled") {
          const report = leaksResult.value;
          if (report.belowCostCount > 0 || report.lossLines.losingLines > 0) {
            const parts: string[] = [];
            if (report.belowCostCount > 0) parts.push(`${report.belowCostCount} product${report.belowCostCount === 1 ? "" : "s"} below cost`);
            if (report.lossLines.losingLines > 0) parts.push(`${report.lossLines.losingLines} loss-making line${report.lossLines.losingLines === 1 ? "" : "s"}`);
            next.push({
              key: "profit-leaks",
              title: chinese ? "低于成本或亏损的销售" : "Below-cost and loss-making sales",
              detail: parts.join(" · "),
              source: `Profit leaks report · last ${report.windowDays} days`,
              link: "/reports/profit-leaks",
              linkLabel: chinese ? "查看利润泄漏" : "Open profit leaks",
              icon: TrendingDown,
            });
          }
        }

        setItems(next.slice(0, 5));
      })
      .catch(() => {
        if (active) setItems([]);
      });
    return () => {
      active = false;
    };
  }, [chinese, scope]);

  if (items.length === 0) return null;

  return (
    <section aria-labelledby="daily-brief-actions-title" className="mt-4 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4 shadow-[0_1px_2px_rgba(15,23,42,.04)]">
      <h3 id="daily-brief-actions-title" className="text-sm font-semibold text-[var(--oh-text)]">{chinese ? "今日跟进" : "Actions for today"}</h3>
      <p className="mt-0.5 text-xs text-[var(--oh-muted)]">{chinese ? "来自经营数据，按优先级排序；点击进入对应页面处理。" : "Read-only signals from your operating data, most important first. Open the owning page to act."}</p>
      <ul className="mt-3 grid gap-2 sm:grid-cols-2">
        {items.map((item) => {
          const Icon = item.icon;
          return (
            <li key={item.key}>
              <Link href={item.link} className="group flex h-full items-start gap-3 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-3 transition hover:border-[var(--oh-primary)]/45 hover:shadow-[0_6px_18px_rgba(20,34,57,.08)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)] focus-visible:ring-offset-2">
                <span className="mt-0.5 flex h-8 w-8 shrink-0 items-center justify-center rounded-md bg-[var(--oh-orange-light)] text-[var(--oh-primary)]"><Icon size={16} aria-hidden="true" /></span>
                <span className="min-w-0 flex-1">
                  <span className="block text-sm font-semibold leading-5 text-[var(--oh-text)]">{item.title}</span>
                  <span className="mt-0.5 block text-xs font-medium text-[var(--oh-text-secondary)]">{item.detail}</span>
                  <span className="mt-1 block text-[11px] text-[var(--oh-muted)]">{item.source}</span>
                  <span className="mt-1 flex items-center gap-0.5 text-xs font-medium text-[var(--oh-primary)]">{item.linkLabel}<ChevronRight size={14} className="transition-transform group-hover:translate-x-0.5" aria-hidden="true" /></span>
                </span>
              </Link>
            </li>
          );
        })}
      </ul>
    </section>
  );
}
