"use client";

import { useEffect, useState } from "react";

type StockoutLossItem = {
  productId: number;
  name: string;
  baselineAvailableDays: number;
  stockoutDays: number;
  baselineDailyUnits: number;
  soldOnStockoutDays: number;
  estimatedLostUnits: number;
  estimatedLostRevenueExGst: number;
  netUnitPrice: number;
};

type StockoutLossResponse = {
  status: string;
  source: string;
  lookbackDays: number;
  baselineDays: number;
  fromDate: string;
  toDate: string;
  estimatedLostUnits: number;
  estimatedLostRevenueExGst: number;
  productCount: number;
  items: StockoutLossItem[];
};

const units = new Intl.NumberFormat("en-AU", { maximumFractionDigits: 0 });
const money = new Intl.NumberFormat("en-AU", { style: "currency", currency: "AUD", maximumFractionDigits: 0 });

export function StockoutLossSummary() {
  const [data, setData] = useState<StockoutLossResponse | null>(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    const controller = new AbortController();
    fetch("/api/ai/forecast/stockout-loss?lookbackDays=28&baselineDays=90", {
      method: "POST",
      credentials: "same-origin",
      cache: "no-store",
      signal: controller.signal,
    })
      .then(async (response) => {
        if (!response.ok) throw new Error(String(response.status));
        const body = await response.json();
        if (!body?.data) throw new Error("missing data");
        setData(body.data as StockoutLossResponse);
      })
      .catch((cause) => {
        if ((cause as Error)?.name !== "AbortError") setFailed(true);
      });
    return () => controller.abort();
  }, []);

  if (failed) {
    return <p className="mt-2 text-xs text-[var(--oh-muted)]">Stockout loss estimate is unavailable.</p>;
  }
  if (!data) {
    return <p className="mt-2 text-xs text-[var(--oh-muted)]">Loading stockout loss estimate…</p>;
  }
  if (data.productCount === 0) {
    return <p className="mt-2 text-xs text-[var(--oh-muted)]">No verified stockout loss in the last {data.lookbackDays} days.</p>;
  }
  return (
    <div className="mt-2 rounded-md border border-[var(--oh-border)] bg-white px-3 py-2 text-xs text-[var(--oh-text-secondary)]">
      <p>
        <span className="font-semibold text-[var(--oh-text)]">Stockout loss · last {data.lookbackDays} days:</span>{" "}
        {units.format(data.estimatedLostUnits)} units · {money.format(data.estimatedLostRevenueExGst)} est. lost net revenue
      </p>
      <details className="mt-1">
        <summary className="cursor-pointer text-[var(--oh-muted)]">Top products</summary>
        <ul className="mt-1 space-y-1">
          {data.items.slice(0, 5).map((item) => (
            <li key={item.productId} className="flex justify-between gap-3">
              <span className="min-w-0 truncate">{item.name}</span>
              <span className="shrink-0 tabular-nums">{units.format(item.estimatedLostUnits)} units · {money.format(item.estimatedLostRevenueExGst)}</span>
            </li>
          ))}
        </ul>
      </details>
    </div>
  );
}
