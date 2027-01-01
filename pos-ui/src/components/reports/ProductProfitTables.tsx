import { reportMoney, reportNumber } from "@/components/reports/report-format";
import type {
  AnalyticsProductPerformance,
  AnalyticsProductRankingQuality,
} from "@/lib/analytics-product-contract";

function EmptyRanking({ children }: { children: string }) {
  return <p className="px-4 py-8 text-center text-sm text-[var(--oh-muted)]">{children}</p>;
}

function LoadingRows() {
  return (
    <div aria-busy="true" aria-label="Loading product rankings" className="space-y-2 p-4">
      {[0, 1, 2].map((row) => (
        <div key={row} className="h-10 animate-pulse rounded-md bg-[var(--oh-surface)]" aria-hidden="true" />
      ))}
    </div>
  );
}

function RankingTable({
  title,
  caption,
  rows,
}: {
  title: string;
  caption: string;
  rows: AnalyticsProductPerformance[];
}) {
  return (
    <div className="min-w-0 overflow-x-auto">
      <table className="w-full min-w-[680px] border-collapse text-left text-sm" aria-label={caption}>
        <caption className="sr-only">{caption}</caption>
        <thead>
          <tr className="border-b border-[var(--oh-border)] text-xs text-[var(--oh-muted)]">
            <th scope="col" className="w-12 py-2 pl-4 pr-2 font-medium">#</th>
            <th scope="col" className="py-2 pr-4 font-medium">Product</th>
            <th scope="col" className="py-2 pr-4 text-right font-medium">Units sold</th>
            <th scope="col" className="py-2 pr-4 text-right font-medium">Net sales (ex GST)</th>
            <th scope="col" className="py-2 pr-4 text-right font-medium">Recorded COGS</th>
            <th scope="col" className="py-2 pr-4 text-right font-medium">Gross profit</th>
            <th scope="col" className="py-2 pr-4 text-right font-medium">Gross margin</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((product, index) => (
            <tr key={product.id} className="border-b border-[var(--oh-border)]/60 last:border-0">
              <td className="py-2 pl-4 pr-2 tabular-nums text-[var(--oh-muted)]">{index + 1}</td>
              <th scope="row" className="max-w-64 py-2 pr-4 font-medium text-[var(--oh-text)]">{product.name}</th>
              <td className="py-2 pr-4 text-right tabular-nums text-[var(--oh-text-secondary)]">
                {reportNumber(product.unitsSold)}
              </td>
              <td className="py-2 pr-4 text-right tabular-nums text-[var(--oh-text-secondary)]">
                {reportMoney(product.netRevenueExGst)}
              </td>
              <td className="py-2 pr-4 text-right tabular-nums text-[var(--oh-text-secondary)]">
                {reportMoney(product.recordedCogs)}
              </td>
              <td className="py-2 pr-4 text-right font-semibold tabular-nums text-[var(--oh-text)]">
                {reportMoney(product.grossProfit)}
              </td>
              <td className="py-2 pr-4 text-right tabular-nums text-[var(--oh-text)]">
                {product.grossMarginPct == null ? "—" : `${product.grossMarginPct.toFixed(2)}%`}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
      <p className="px-4 pb-3 pt-1 text-xs text-[var(--oh-muted)]">{title}</p>
    </div>
  );
}

/**
 * Native, server-ordered tables for the governed product rankings. The
 * server chooses the winners and supplies every margin value; no client-side
 * re-ranking or profit calculation takes place. If coverage is incomplete,
 * even an eligible subset is withheld rather than presented as a winner.
 */
export function ProductProfitTables({
  topByProfit,
  topByMargin,
  quality,
  loading = false,
}: {
  topByProfit: AnalyticsProductPerformance[];
  topByMargin: AnalyticsProductPerformance[];
  quality: AnalyticsProductRankingQuality | null;
  loading?: boolean;
}) {
  const withheld = quality != null && !quality.complete;
  const profitRows = withheld ? [] : topByProfit;
  const marginRows = withheld ? [] : topByMargin;
  const profitEmpty = withheld
    ? "Rankings are withheld because cost or GST coverage is incomplete for this period."
    : "No inventory-tracked products with eligible recorded sales in this period.";
  const marginEmpty = withheld
    ? "Margin leaders are withheld until cost and GST coverage are complete."
    : profitRows.length > 0
      ? "No product reached the 5-unit minimum for margin ranking in this period."
      : profitEmpty;

  return (
    <section aria-label="Product profitability rankings" className="grid gap-4 xl:grid-cols-2">
      <div className="min-w-0 overflow-hidden rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)]">
        <div className="border-b border-[var(--oh-border)] px-4 py-4">
          <h2 className="text-base font-semibold text-[var(--oh-text)]">Top products by gross profit</h2>
          <p className="mt-1 text-xs text-[var(--oh-muted)]">
            Ranked by recorded merchandise gross profit, ex GST. Up to 10 cost-eligible products.
          </p>
        </div>
        {loading ? (
          <LoadingRows />
        ) : profitRows.length === 0 ? (
          <EmptyRanking>{profitEmpty}</EmptyRanking>
        ) : (
          <RankingTable
            title="Gross profit = net sales ex GST minus recorded item cost."
            caption="Top products by gross profit"
            rows={profitRows}
          />
        )}
      </div>

      <div className="min-w-0 overflow-hidden rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)]">
        <div className="border-b border-[var(--oh-border)] px-4 py-4">
          <h2 className="text-base font-semibold text-[var(--oh-text)]">Margin leaders</h2>
          <p className="mt-1 text-xs text-[var(--oh-muted)]">
            Ranked by gross margin; at least 5 units sold and positive net sales.
          </p>
        </div>
        {loading ? (
          <LoadingRows />
        ) : marginRows.length === 0 ? (
          <EmptyRanking>{marginEmpty}</EmptyRanking>
        ) : (
          <RankingTable
            title="Margin = gross profit / net sales ex GST. Minimum 5 units sold."
            caption="Margin leaders by gross margin"
            rows={marginRows}
          />
        )}
      </div>
    </section>
  );
}
