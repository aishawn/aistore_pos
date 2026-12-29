"use client";

import Link from "next/link";
import {
  ArrowRight,
  BarChart3,
  ClipboardCheck,
  MessageCircle,
  Package,
  PackageSearch,
  ScanLine,
  ShoppingCart,
  Wine,
} from "lucide-react";
import { useAuth } from "@/lib/auth";

type AiTask = {
  href: string;
  icon: typeof MessageCircle;
  title: string;
  description: string;
  permission: string | string[];
};

const customerTasks: AiTask[] = [
  {
    href: "/assistant",
    icon: MessageCircle,
    title: "Ask Orithos AI",
    description:
      "Ask about sales, stock, customers or using the POS.",
    permission: "ai.assistant",
  },
  {
    href: "/recommend?kind=wine",
    icon: Wine,
    title: "Recommend wine",
    description:
      "Match taste, budget, food or occasion to three in-stock bottles.",
    permission: ["ai.recommend", "ai.sommelier"],
  },
  {
    href: "/recommend?kind=grocery",
    icon: Package,
    title: "Recommend beer, spirits & snacks",
    description:
      "Pick by category and budget. See three in-stock options.",
    permission: ["ai.recommend", "ai.grocery"],
  },
  {
    href: "/ai/identify",
    icon: ScanLine,
    title: "Identify a product",
    description:
      "Find a product by name or barcode, or scan a wine label.",
    permission: "ai.recommend",
  },
];

const storeTasks: AiTask[] = [
  {
    href: "/ai/evaluation",
    icon: ClipboardCheck,
    title: "Retail AI Evaluation Lab",
    description:
      "Review AI decisions, data quality and feedback.",
    permission: ["stock.replenishment", "ai.price_suggestions"],
  },
  {
    href: "/stock/price-suggestions",
    icon: BarChart3,
    title: "Price Suggestions",
    description:
      "Review price candidates before applying changes.",
    permission: "ai.price_suggestions",
  },
  {
    href: "/purchases?tab=invoices",
    icon: ScanLine,
    title: "Process supplier invoices",
    description:
      "Capture an invoice and start a purchase or receiving draft.",
    permission: "stock.invoices",
  },
  {
    href: "/stock/replenishment",
    icon: PackageSearch,
    title: "Plan replenishment",
    description:
      "Find low stock and prepare your next order.",
    permission: "stock.replenishment",
  },
];

export function AiWorkspacePage() {
  const { ready, hasPermission } = useAuth();
  if (!ready)
    return (
      <p role="status" className="p-6 text-sm text-[var(--oh-muted)]">
        Loading AI workspace…
      </p>
    );
  const visibleCustomerTasks = customerTasks.filter((task) =>
    taskPermissionsVisible(task.permission, hasPermission),
  );
  const visibleStoreTasks = storeTasks.filter((task) =>
    taskPermissionsVisible(task.permission, hasPermission),
  );

  return (
    <main className="h-full min-h-0 overflow-x-hidden overflow-y-auto bg-[var(--oh-surface)] px-4 py-5 text-[var(--oh-text)] sm:px-6 sm:py-7">
      <div className="mx-auto w-full max-w-5xl">
        <header className="max-w-2xl">
          <p className="text-[13px] font-semibold uppercase tracking-[.12em] text-[var(--oh-primary)]">
            Orithos AI
          </p>
          <h1 className="oh-type-title mt-2">Choose a task</h1>
          <p className="mt-2 text-[15px] leading-6 text-[var(--oh-muted)]">
            Choose a task. Suggestions use this store&apos;s data and your
            permissions.
          </p>
        </header>

        <section aria-labelledby="customer-tasks" className="mt-7">
          <div className="flex items-center gap-2">
            <ShoppingCart
              size={18}
              className="text-[var(--oh-primary)]"
              aria-hidden="true"
            />
            <h2 id="customer-tasks" className="text-[16px] font-semibold">
              Help a customer
            </h2>
          </div>
          <div className="mt-3 grid gap-3 md:grid-cols-3">
            {visibleCustomerTasks.map((task) => (
              <TaskCard key={task.href} {...task} />
            ))}
          </div>
        </section>

        <section aria-labelledby="store-tasks" className="mt-8">
          <div className="flex items-center gap-2">
            <PackageSearch
              size={18}
              className="text-[var(--oh-primary)]"
              aria-hidden="true"
            />
            <h2 id="store-tasks" className="text-[16px] font-semibold">
              Run the store
            </h2>
          </div>
          <div className="mt-3 grid gap-3 md:grid-cols-3">
            {visibleStoreTasks.map((task) => (
              <TaskCard key={task.href} {...task} />
            ))}
          </div>
        </section>
      </div>
    </main>
  );
}

function taskPermissionsVisible(permission: string | string[], hasPermission: (permission: string) => boolean) {
  return Array.isArray(permission)
    ? permission.some((required) => hasPermission(required))
    : hasPermission(permission);
}

function TaskCard({ href, icon: Icon, title, description }: AiTask) {
  return (
    <Link
      href={href}
      className="group flex min-h-40 flex-col rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4 shadow-[var(--oh-shadow-card)] transition hover:-translate-y-0.5 hover:border-[var(--oh-primary)] hover:shadow-md focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
    >
      <span className="flex h-10 w-10 items-center justify-center rounded-lg bg-[var(--oh-orange-light)] text-[var(--oh-primary)]">
        <Icon size={19} aria-hidden="true" />
      </span>
      <span className="mt-3 text-[15px] font-semibold">{title}</span>
      <span className="mt-1 flex-1 text-[13px] leading-5 text-[var(--oh-muted)]">
        {description}
      </span>
      <span className="mt-3 inline-flex items-center gap-1 text-[13px] font-semibold text-[var(--oh-primary)]">
        Open <ArrowRight size={14} aria-hidden="true" />
      </span>
    </Link>
  );
}
