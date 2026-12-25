"use client";

import { useCallback, useEffect, useState } from "react";
import Link from "next/link";
import { AlertTriangle, CheckCircle2, LoaderCircle, RefreshCw, TrendingDown } from "lucide-react";
import { apiFailureMessage, fetchProfitLeaks, type ProfitLeakReport } from "@/lib/api";
import { useAuth } from "@/lib/auth";

const money = (value: number | null | undefined) =>
  value == null ? "—" : `$${Number(value).toFixed(2)}`;

export function ProfitLeaksPage() {
  const { ready, hasPermission } = useAuth();
  const allowed = ready && hasPermission("reports.dashboard");
  const [days, setDays] = useState(28);
  const [data, setData] = useState<ProfitLeakReport | null>(null);
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async (refresh = false) => {
    if (refresh) setRefreshing(true);
    else setLoading(true);
    setError(null);
    try {
      setData(await fetchProfitLeaks(days));
    } catch (cause) {
      setError(apiFailureMessage(cause, "Could not load profit leaks.", "Please sign in again."));
    } finally {
      setLoading(false);
      setRefreshing(false);
    }
  }, [days]);

  useEffect(() => {
    if (!ready) return;
    if (!allowed) {
      setLoading(false);
      return;
    }
    void load();
  }, [allowed, load, ready]);

  if (!ready || (loading && !data)) {
    return (
      <main aria-label="Loading profit leaks" className="grid h-full place-items-center bg-[var(--oh-surface)]">
        <LoaderCircle className="animate-spin text-[var(--oh-primary)]" aria-hidden="true" />
      </main>
    );
  }

  if (!allowed) {
    return (
      <main className="grid h-full place-items-center bg-[var(--oh-surface)] p-6">
        <div className="max-w-md rounded-lg border border-[var(--brand-warning)] bg-[var(--brand-warning-tint)] px-4 py-3 text-sm text-[var(--brand-warning)]">
          Only store administrators can review profit leaks.
        </div>
      </main>
    );
  }

  return (
    <main className="h-full min-h-0 overflow-x-hidden overflow-y-auto bg-[var(--oh-surface)] p-4 sm:p-6">
      <div className="mx-auto w-full max-w-[1100px] space-y-5">
        <header className="flex flex-wrap items-start justify-between gap-3">
          <div>
            <h1 className="text-xl font-semibold text-[var(--oh-text)]">Profit leaks</h1>
            <p className="mt-1 text-sm text-[var(--oh-text-secondary)]">
              Where margin is leaking: prices below verified cost, loss-making sale lines and refund drift.
            </p>
          </div>
          <div className="flex items-center gap-2">
            <select
              aria-label="Window"
              value={days}
              onChange={(event) => setDays(Number(event.target.value))}
              className="h-11 rounded-md border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-2 text-sm"
            >
              <option value={7}>Last 7 days</option>
              <option value={28}>Last 28 days</option>
              <option value={90}>Last 90 days</option>
            </select>
            <button
              type="button"
              onClick={() => void load(true)}
              disabled={refreshing || loading}
              className="inline-flex h-11 items-center gap-2 rounded-md border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 text-sm font-medium text-[var(--oh-text)] hover:bg-[var(--oh-surface)] disabled:cursor-wait disabled:opacity-60"
            >
              <RefreshCw size={15} className={refreshing ? "animate-spin" : ""} aria-hidden="true" />
              Refresh
            </button>
          </div>
        </header>

        {error ? (
          <p role="alert" className="rounded-md border border-rose-200 bg-rose-50 px-3 py-2 text-sm text-rose-800">
            {error}
          </p>
        ) : null}

        {data ? (
          <>
            <section className="grid gap-3 sm:grid-cols-3">
              <Stat
                icon={<TrendingDown size={18} aria-hidden="true" />}
                label="Priced below cost"
                value={String(data.belowCostCount)}
                detail="products whose shelf price is under the verified unit cost"
              />
              <Stat
                icon={<AlertTriangle size={18} aria-hidden="true" />}
                label="Loss-making lines"
                value={String(data.lossLines.losingLines)}
                detail={`${money(data.lossLines.lossAmount)} lost in the window`}
              />
              <Stat
                icon={<CheckCircle2 size={18} aria-hidden="true" />}
                label="Refund rate"
                value={`${data.refunds.ratePct.toFixed(2)}%`}
                detail={`${data.refunds.count} refunds · prior ${data.refunds.priorCount}`}
              />
            </section>

            <section className="overflow-hidden rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)]">
              <div className="border-b border-[var(--oh-border)] px-4 py-3">
                <h2 className="text-sm font-semibold text-[var(--oh-text)]">Shelf price below verified cost</h2>
                <p className="mt-0.5 text-xs text-[var(--oh-muted)]">
                  Only products with a landed cost from received purchase lines are judged.
                </p>
              </div>
              {data.belowCost.length === 0 ? (
                <p className="px-4 py-4 text-sm text-[var(--oh-text-secondary)]">
                  No product is priced below its verified cost in this window.
                </p>
              ) : (
                <div className="overflow-x-auto">
                  <table className="w-full text-sm">
                    <thead className="bg-[var(--oh-surface)] text-left text-xs uppercase tracking-wide text-[var(--oh-muted)]">
                      <tr>
                        <th scope="col" className="px-4 py-2 font-medium">Product</th>
                        <th scope="col" className="px-4 py-2 font-medium text-right">Shelf</th>
                        <th scope="col" className="px-4 py-2 font-medium text-right">Net</th>
                        <th scope="col" className="px-4 py-2 font-medium text-right">Cost</th>
                        <th scope="col" className="px-4 py-2 font-medium text-right">Gap / unit</th>
                        <th scope="col" className="px-4 py-2 font-medium text-right">Sold</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-[var(--oh-border)]">
                      {data.belowCost.map((product) => (
                        <tr key={product.productId}>
                          <th scope="row" className="px-4 py-3 text-left font-medium text-[var(--oh-text)]">
                            <Link href={`/products/${product.productId}/view`} className="underline-offset-2 hover:underline">
                              {product.name}
                            </Link>
                            {product.suspectedUnitMismatch ? (
                              <span className="ml-2 inline-flex items-center rounded-full border border-amber-200 bg-amber-50 px-2 py-0.5 text-[11px] font-medium text-amber-800">
                                check pack size
                              </span>
                            ) : null}
                            <Link
                              href={`/stock/price-suggestions?q=${encodeURIComponent(product.name)}`}
                              className="ml-2 inline-flex items-center rounded-full border border-[var(--oh-border)] px-2 py-0.5 text-[11px] font-medium text-[var(--oh-primary)] hover:bg-[var(--oh-surface)]"
                            >
                              suggest a price
                            </Link>
                          </th>
                          <td className="px-4 py-3 text-right tabular-nums">{money(product.shelfPrice)}</td>
                          <td className="px-4 py-3 text-right tabular-nums">{money(product.netPrice)}</td>
                          <td className="px-4 py-3 text-right tabular-nums">{money(product.landedCost)}</td>
                          <td className="px-4 py-3 text-right tabular-nums text-rose-700">{money(product.gapPerUnit)}</td>
                          <td className="px-4 py-3 text-right tabular-nums">{product.unitsSold}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </section>

            <section className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4">
              <h2 className="text-sm font-semibold text-[var(--oh-text)]">How this is measured</h2>
              <ul className="mt-2 space-y-1.5 text-sm text-[var(--oh-text-secondary)]">
                {data.notes.map((note) => (
                  <li key={note} className="flex items-start gap-2">
                    <span className="mt-1.5 h-1.5 w-1.5 shrink-0 rounded-full bg-[var(--oh-muted)]" aria-hidden="true" />
                    <span>{note}</span>
                  </li>
                ))}
              </ul>
            </section>
          </>
        ) : null}
      </div>
    </main>
  );
}

function Stat({ icon, label, value, detail }: { icon: React.ReactNode; label: string; value: string; detail: string }) {
  return (
    <div className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4">
      <div className="flex items-center gap-2 text-[var(--oh-muted)]">
        {icon}
        <span className="text-xs font-medium uppercase tracking-wide">{label}</span>
      </div>
      <p className="mt-2 text-2xl font-semibold tabular-nums text-[var(--oh-text)]">{value}</p>
      <p className="mt-1 text-xs text-[var(--oh-muted)]">{detail}</p>
    </div>
  );
}
