import { reportMoney, reportNumber } from "@/components/reports/report-format";
import type {
  AnalyticsDataQualityLine,
  AnalyticsProductDataGap,
} from "@/lib/analytics-data-quality-contract";
import {
  DATA_QUALITY_ISSUE_LABELS,
  dataQualityDateRange,
} from "@/lib/analytics-data-quality-presentation";
import { cn } from "@/lib/utils";

const HEADER_CELL = "px-3 py-2 text-xs font-semibold uppercase tracking-wide text-[var(--oh-muted)]";
const NUMBER_CELL = "whitespace-nowrap px-3 py-2.5 text-right tabular-nums text-[var(--oh-text-secondary)]";

export function DataQualityProductsTable({
  products,
  selectedProductId,
  onSelectProduct,
}: {
  products: AnalyticsProductDataGap[];
  selectedProductId: number | null;
  onSelectProduct: (productId: number) => void;
}) {
  if (products.length === 0) {
    return (
      <p className="rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] p-4 text-sm text-[var(--oh-muted)]">
        No product-level gaps match this filter for this period.
      </p>
    );
  }

  return (
    <div className="max-h-96 overflow-auto rounded-lg border border-[var(--oh-border)]">
      <table className="w-full min-w-[1040px] border-collapse text-left text-sm">
        <caption className="sr-only">Products with recorded cost or GST gaps in the selected period</caption>
        <thead className="sticky top-0 z-10 bg-[var(--oh-surface)]">
          <tr className="border-b border-[var(--oh-border)]">
            <th scope="col" className={HEADER_CELL}>Product</th>
            <th scope="col" className={`${HEADER_CELL} text-right`}>Missing cost lines</th>
            <th scope="col" className={`${HEADER_CELL} text-right`}>Missing GST lines</th>
            <th scope="col" className={`${HEADER_CELL} text-right`}>Affected lines</th>
            <th scope="col" className={`${HEADER_CELL} text-right`}>Affected units</th>
            <th scope="col" className={`${HEADER_CELL} text-right`}>Known net sales (ex GST)</th>
            <th scope="col" className={`${HEADER_CELL} text-right`}>Known GST</th>
            <th scope="col" className={HEADER_CELL}>Business dates</th>
          </tr>
        </thead>
        <tbody className="divide-y divide-[var(--oh-border)] bg-[var(--oh-surface-elevated)]">
          {products.map((product) => {
            const selected = selectedProductId === product.productId;
            return (
              <tr
                key={product.productId}
                className={cn(
                  "transition-colors hover:bg-[var(--oh-surface)]",
                  selected && "bg-[var(--oh-orange-light)] hover:bg-[var(--oh-orange-light)]",
                )}
              >
                <th scope="row" className="min-w-56 px-3 py-2.5 text-left align-top font-medium">
                  <button
                    type="button"
                    aria-pressed={selected}
                    title={`Filter affected sale lines for ${product.name}`}
                    onClick={() => onSelectProduct(product.productId)}
                    className="text-left font-semibold text-[var(--oh-primary)] hover:underline focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
                  >
                    {product.name}
                  </button>
                  <span className="mt-0.5 block text-[11px] font-normal text-[var(--oh-muted)]">
                    Product #{product.productId}
                  </span>
                </th>
                <td className={NUMBER_CELL}>{reportNumber(product.missingCostLines)}</td>
                <td className={NUMBER_CELL}>{reportNumber(product.missingTaxLines)}</td>
                <td className={NUMBER_CELL}>{reportNumber(product.affectedLines)}</td>
                <td className={NUMBER_CELL}>{reportNumber(product.affectedUnits)}</td>
                <td className={NUMBER_CELL}>{reportMoney(product.knownAffectedNetSalesExGst)}</td>
                <td className={NUMBER_CELL}>{reportMoney(product.knownAffectedTax)}</td>
                <td className="whitespace-nowrap px-3 py-2.5 align-top text-xs text-[var(--oh-text-secondary)]">
                  {dataQualityDateRange(product.firstBusinessDate, product.lastBusinessDate)}
                </td>
              </tr>
            );
          })}
        </tbody>
      </table>
    </div>
  );
}

function AmountCell({ value }: { value: number | null }) {
  if (value == null) {
    return (
      <td className={`${NUMBER_CELL} font-semibold text-[var(--oh-warning)]`}>
        Not recorded
      </td>
    );
  }
  return <td className={NUMBER_CELL}>{reportMoney(value)}</td>;
}

export function DataQualityLinesTable({ lines }: { lines: AnalyticsDataQualityLine[] }) {
  if (lines.length === 0) {
    return (
      <p className="rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] p-4 text-sm text-[var(--oh-muted)]">
        No affected sale lines match these filters.
      </p>
    );
  }

  return (
    <div className="overflow-x-auto rounded-lg border border-[var(--oh-border)]">
      <table className="w-full min-w-[1180px] border-collapse text-left text-sm">
        <caption className="sr-only">Reportable sale lines with recorded cost or GST gaps</caption>
        <thead className="bg-[var(--oh-surface)]">
          <tr className="border-b border-[var(--oh-border)]">
            <th scope="col" className={HEADER_CELL}>Business date</th>
            <th scope="col" className={HEADER_CELL}>Product</th>
            <th scope="col" className={HEADER_CELL}>Sale line</th>
            <th scope="col" className={`${HEADER_CELL} text-right`}>Quantity</th>
            <th scope="col" className={`${HEADER_CELL} text-right`}>Line total</th>
            <th scope="col" className={`${HEADER_CELL} text-right`}>Recorded unit cost</th>
            <th scope="col" className={`${HEADER_CELL} text-right`}>Recorded GST</th>
            <th scope="col" className={HEADER_CELL}>Gap</th>
            <th scope="col" className={HEADER_CELL}>Source trace</th>
          </tr>
        </thead>
        <tbody className="divide-y divide-[var(--oh-border)] bg-[var(--oh-surface-elevated)]">
          {lines.map((line) => (
            <tr key={line.saleItemId} className="align-top hover:bg-[var(--oh-surface)]">
              <td className="whitespace-nowrap px-3 py-2.5 align-top text-[var(--oh-text-secondary)]">
                <time dateTime={line.businessDate}>{line.businessDate}</time>
              </td>
              <th scope="row" className="min-w-44 px-3 py-2.5 text-left align-top font-medium">
                <span className="text-[var(--oh-text)]">{line.productName}</span>
                <span className="mt-0.5 block text-[11px] font-normal text-[var(--oh-muted)]">
                  Product #{line.productId}
                </span>
              </th>
              <td className="whitespace-nowrap px-3 py-2.5 align-top text-xs text-[var(--oh-text-secondary)]">
                <span className="block font-medium text-[var(--oh-text)]">Sale #{line.saleId}</span>
                <span className="block">Line #{line.saleItemId}</span>
              </td>
              <td className={NUMBER_CELL}>{reportNumber(line.quantity)}</td>
              <td className={NUMBER_CELL}>{reportMoney(line.lineTotal)}</td>
              <AmountCell value={line.recordedUnitCost} />
              <AmountCell value={line.recordedTax} />
              <td className="px-3 py-2.5 align-top">
                <div className="flex flex-wrap gap-1">
                  {line.issues.map((issue) => (
                    <span
                      key={issue}
                      className="inline-flex whitespace-nowrap rounded-full border border-[var(--oh-warning)] px-2 py-0.5 text-[11px] font-semibold text-[var(--oh-warning)]"
                    >
                      {DATA_QUALITY_ISSUE_LABELS[issue]}
                    </span>
                  ))}
                </div>
              </td>
              <td className="min-w-40 max-w-64 px-3 py-2.5 align-top text-xs text-[var(--oh-text-secondary)]">
                {line.sourceSystem || line.saleStatus || line.invoiceId || line.sourceReference ? (
                  <div className="space-y-0.5">
                    {line.sourceSystem || line.saleStatus ? (
                      <p className="font-medium text-[var(--oh-text)]">
                        {[line.sourceSystem, line.saleStatus].filter(Boolean).join(" · ")}
                      </p>
                    ) : null}
                    {line.invoiceId ? <p className="break-all">Invoice: {line.invoiceId}</p> : null}
                    {line.sourceReference ? <p className="break-all">Ref: {line.sourceReference}</p> : null}
                  </div>
                ) : (
                  <span className="text-[var(--oh-muted)]">Not recorded</span>
                )}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
