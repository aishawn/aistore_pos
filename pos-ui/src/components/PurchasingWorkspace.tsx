"use client";

import { useEffect } from "react";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { ReceiptExpiryReview } from "@/components/ReceiptExpiryReview";
import { useAuth } from "@/lib/auth";
import { OdooPurchaseOrdersPage } from "@/components/OdooPurchaseOrdersPage";
import { OrithosPurchaseOrdersPage } from "@/components/OrithosPurchaseOrdersPage";
import { InvoiceScansListPage } from "@/components/admin/InvoiceScansListPage";
import { SupplierDirectoryPage } from "@/components/OdooSupplierDirectoryPage";
import { legacyReplenishmentDestination, PURCHASING_VIEWS as views } from "@/lib/purchasing-workspace";

export function PurchasingWorkspace() {
  const { ready, hasPermission } = useAuth();
  const params = useSearchParams();
  const router = useRouter();
  const requested = params.get("tab") || "orders";
  const legacyReplenishment = requested === "replenishment";
  const replenishmentHref = legacyReplenishmentDestination(params);
  const expiryParam = params.get("expiryStatus");
  const expiryStatus = expiryParam === "upcoming" || expiryParam === "expired" ? expiryParam : "all";
  const dateTypeParam = params.get("dateType");
  const expiryDateType = dateTypeParam === "USE_BY" || dateTypeParam === "BEST_BEFORE" ? dateTypeParam : null;
  const transfers = requested === "transfers" || requested === "transfer-new";
  const available = views.filter((view) => hasPermission(view.permission));
  const permitted = transfers ? hasPermission("stock.purchases") : available.some((view) => view.key === requested);
  const active = permitted ? requested : available[0]?.key;
  useEffect(() => {
    if (ready && replenishmentHref) router.replace(replenishmentHref);
  }, [ready, replenishmentHref, router]);
  useEffect(() => {
    if (ready && !legacyReplenishment && !permitted && active) router.replace(`/purchases?tab=${active}`);
  }, [ready, legacyReplenishment, permitted, active, router]);
  if (!ready || legacyReplenishment) return <p role="status" className="p-6">{legacyReplenishment && ready ? "Redirecting to Replenishment…" : "Loading purchasing…"}</p>;
  if (!active) return <p role="alert" className="p-6">You do not have access to purchasing.</p>;
  return (
    <div className="flex h-full min-h-0 flex-col bg-[var(--oh-surface)]">
      <header className="flex shrink-0 flex-wrap items-center justify-between gap-3 border-b border-[var(--oh-border)] bg-white px-4 py-3 md:px-6">
        <nav aria-label="Purchasing views" className="flex min-w-0 flex-wrap items-center gap-2">
          {available.map((view) => <Link key={view.key} href={view.key === "orders" ? "/purchases" : `/purchases?tab=${view.key}`} aria-current={active === view.key ? "page" : undefined} className={`inline-flex min-h-10 items-center rounded-full px-4 text-sm font-semibold focus-visible:outline-2 focus-visible:outline-[var(--oh-primary)] ${active === view.key ? "bg-[var(--oh-primary)] text-white" : "bg-[var(--oh-surface)] text-[var(--oh-text-secondary)]"}`}>{view.label}</Link>)}
        </nav>
        {hasPermission("stock.purchases") && (
          <details className="relative shrink-0">
            <summary className="flex min-h-10 cursor-pointer list-none items-center rounded-lg border border-[var(--oh-border)] px-4 text-sm font-medium">More</summary>
            <div className="absolute right-0 z-20 mt-2 min-w-48 rounded-lg border bg-white p-2 shadow-lg">
              <Link className="block rounded px-3 py-2 text-sm" href="/purchases?tab=transfers">Stock Transfers</Link>
            </div>
          </details>
        )}
      </header>
      <div className="min-h-0 flex-1 overflow-auto">
        {permitted && active === "orders" && <OrithosPurchaseOrdersPage embedded />}
        {permitted && transfers && <OdooPurchaseOrdersPage key={params.get("state") ?? "all"} embedded />}
        {permitted && active === "expiry-review" && <ReceiptExpiryReview key={`${expiryStatus}-${expiryDateType ?? "all"}`} initialStatus={expiryStatus} initialDateType={expiryDateType} />}
        {permitted && active === "invoices" && <InvoiceScansListPage embedded />}
        {permitted && active === "suppliers" && <SupplierDirectoryPage />}
      </div>
    </div>
  );
}
