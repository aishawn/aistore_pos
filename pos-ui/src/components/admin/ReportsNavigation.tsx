"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { useEffect, useRef } from "react";
import { AlertTriangle, ArrowLeftRight, BarChart3, Boxes, PackageSearch, ReceiptText, ShieldAlert, ShoppingBag, TrendingUp, WalletCards } from "lucide-react";
import { cn } from "@/lib/utils";

type ReportTab = {
  label: string;
  href: string;
  icon: typeof BarChart3;
  match: string[];
};

const TABS: ReportTab[] = [
  {
    label: "Overview",
    href: "/reports/dashboard",
    icon: BarChart3,
    match: ["/reports/dashboard", "/reports/ai"],
  },
  {
    label: "Sales",
    href: "/reports/sales?period=last_7_days",
    icon: ReceiptText,
    match: ["/reports/sales", "/history"],
  },
  {
    label: "Products",
    href: "/reports/products?period=last_30_days",
    icon: PackageSearch,
    match: ["/reports/products"],
  },
  {
    label: "Data quality",
    href: "/reports/data-quality?period=last_30_days",
    icon: ShieldAlert,
    match: ["/reports/data-quality"],
  },
  {
    label: "Sales forecast",
    href: "/reports/sales-forecast",
    icon: TrendingUp,
    match: ["/reports/sales-forecast"],
  },
  {
    label: "Inventory",
    href: "/reports/inventory",
    icon: Boxes,
    match: ["/reports/inventory"],
  },
  {
    label: "Purchase",
    href: "/reports/purchase?period=today",
    icon: ShoppingBag,
    match: ["/reports/purchase"],
  },
  {
    label: "Closures",
    href: "/reports/closures",
    icon: WalletCards,
    match: ["/reports/closures"],
  },
  {
    label: "Transfers",
    href: "/reports/transfer",
    icon: ArrowLeftRight,
    match: ["/reports/transfer"],
  },
  {
    label: "Profit leaks",
    href: "/reports/profit-leaks",
    icon: AlertTriangle,
    match: ["/reports/profit-leaks"],
  },
];

function isActive(pathname: string, tab: ReportTab) {
  return tab.match.some((prefix) => pathname === prefix || pathname.startsWith(`${prefix}/`));
}

export function ReportsNavigation() {
  const pathname = usePathname();
  const activeTabRef = useRef<HTMLAnchorElement>(null);
  const active = TABS.find((tab) => isActive(pathname, tab)) ?? TABS[0];
  useEffect(() => {
    const frame = window.requestAnimationFrame(() => {
      activeTabRef.current?.scrollIntoView({ behavior: "smooth", block: "nearest", inline: "center" });
    });
    return () => window.cancelAnimationFrame(frame);
  }, [active.href]);

  // This admin health page belongs to Setup, rather than business reports.
  if (pathname === "/reports/ai/metrics") return null;

  return (
    <div className="print:hidden shrink-0 border-b border-[var(--oh-border)] bg-[var(--oh-surface-elevated)]">
      <nav aria-label="Report sections" className="overflow-x-auto px-3 lg:px-5 [scrollbar-width:thin]">
        <div className="flex min-w-max items-center gap-1">
          {TABS.map((tab) => {
            const Icon = tab.icon;
            const selected = isActive(pathname, tab);
            return (
              <Link
                key={tab.href}
                href={tab.href}
                ref={selected ? activeTabRef : undefined}
                aria-current={selected ? "page" : undefined}
                className={cn(
                  "inline-flex min-h-12 items-center gap-2 border-b-2 px-3 text-sm font-semibold transition-colors",
                  selected
                    ? "border-[var(--oh-primary)] bg-[var(--oh-orange-light)] text-[var(--oh-primary)]"
                    : "border-transparent text-[var(--oh-text-secondary)] hover:bg-[var(--oh-surface)] hover:text-[var(--oh-text)]",
                )}
              >
                <Icon size={16} aria-hidden="true" />
                {tab.label}
              </Link>
            );
          })}
        </div>
      </nav>
    </div>
  );
}
