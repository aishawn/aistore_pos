import Link from "next/link";
import { ArrowRight, Cable, FileUp, PackageSearch } from "lucide-react";

/**
 * Landing point for a tenant that selected "Import my POS data" during signup.
 * The store was created without sample rows; this page routes the owner into the
 * existing native import surfaces instead of inventing or copying any data.
 */
export default function ImportPosDataPage() {
  return (
    <main className="mx-auto h-full min-h-0 w-full max-w-5xl overflow-y-auto px-4 py-8 sm:px-6 lg:py-12">
      <p className="text-xs font-semibold uppercase tracking-[0.18em] text-[var(--oh-primary)]">Getting started</p>
      <h1 className="mt-2 text-2xl font-semibold text-[var(--oh-text)] sm:text-3xl">Bring in your POS data</h1>
      <p className="mt-3 max-w-3xl text-sm leading-6 text-[var(--oh-text-secondary)]">
        You chose to import your own data, so this store starts empty: no sample products, stock or sales are mixed in.
        Bring your catalogue across first, then add opening stock or connect your current POS.
      </p>

      <div className="mt-8 grid gap-4 md:grid-cols-2">
        <section className="flex flex-col rounded-xl border border-[var(--oh-border)] bg-white p-5 shadow-[var(--oh-shadow-card)]">
          <span className="inline-flex h-10 w-10 items-center justify-center rounded-lg bg-[var(--oh-orange-light)] text-[var(--oh-primary)]">
            <FileUp size={20} />
          </span>
          <h2 className="mt-4 text-base font-semibold text-[var(--oh-text)]">1. Import your product catalogue</h2>
          <p className="mt-2 flex-1 text-sm leading-6 text-[var(--oh-text-secondary)]">
            Upload a CSV or Excel export with your product names, prices, costs, categories, SKUs and barcodes.
            Orithos previews the file and shows any row errors before adding products. Product images and tax settings
            can be completed afterwards.
          </p>
          <div className="mt-4 flex flex-wrap items-center gap-3">
            <Link
              href="/products?import=1"
              className="inline-flex min-h-11 items-center gap-2 rounded-md bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white hover:bg-[var(--oh-primary-hover)]"
            >
              Import products <ArrowRight size={16} />
            </Link>
            <a
              href="/product-import-template.csv"
              download
              className="text-sm font-semibold text-[var(--oh-primary)] underline underline-offset-2"
            >
              Download CSV template
            </a>
          </div>
        </section>

        <section className="flex flex-col rounded-xl border border-[var(--oh-border)] bg-white p-5 shadow-[var(--oh-shadow-card)]">
          <span className="inline-flex h-10 w-10 items-center justify-center rounded-lg bg-[var(--oh-orange-light)] text-[var(--oh-primary)]">
            <PackageSearch size={20} />
          </span>
          <h2 className="mt-4 text-base font-semibold text-[var(--oh-text)]">2. Load opening stock</h2>
          <p className="mt-2 flex-1 text-sm leading-6 text-[var(--oh-text-secondary)]">
            After your products exist, record what is on hand at the opening date with a stocktake or stock adjustment.
            Nothing is invented for you: if you leave stock empty it will stay at zero until you enter or receive it.
          </p>
          <div className="mt-4">
            <Link
              href="/stock/stocktake"
              className="inline-flex min-h-11 items-center gap-2 rounded-md border border-[var(--oh-border)] bg-white px-4 text-sm font-semibold text-[var(--oh-text)] hover:bg-[var(--oh-surface)]"
            >
              Open stocktake <ArrowRight size={16} />
            </Link>
          </div>
        </section>

        <section className="flex flex-col rounded-xl border border-[var(--oh-border)] bg-white p-5 shadow-[var(--oh-shadow-card)] md:col-span-2">
          <span className="inline-flex h-10 w-10 items-center justify-center rounded-lg bg-[var(--oh-orange-light)] text-[var(--oh-primary)]">
            <Cable size={20} />
          </span>
          <h2 className="mt-4 text-base font-semibold text-[var(--oh-text)]">Keep data syncing from your current POS</h2>
          <p className="mt-2 text-sm leading-6 text-[var(--oh-text-secondary)]">
            If your current POS exposes a read-only web portal or API, add it as a data source. Orithos can stage
            products, stock observations and sales from a supported source, then let you review mappings before
            importing them. Source credentials are stored encrypted and importing never writes back to that POS.
          </p>
          <div className="mt-4 flex flex-wrap items-center gap-3">
            <Link
              href="/settings/integrations"
              className="inline-flex min-h-11 items-center gap-2 rounded-md border border-[var(--oh-border)] bg-white px-4 text-sm font-semibold text-[var(--oh-text)] hover:bg-[var(--oh-surface)]"
            >
              Open Integrations <ArrowRight size={16} />
            </Link>
            <span className="text-xs text-[var(--oh-muted)]">Supported sources and field mappings vary by POS provider.</span>
          </div>
        </section>
      </div>

      <div className="mt-8 flex flex-wrap items-center gap-4 border-t border-[var(--oh-border)] pt-5">
        <Link href="/dashboard" className="text-sm font-semibold text-[var(--oh-primary)] hover:underline">
          Skip for now and go to the dashboard
        </Link>
        <Link href="/settings/data" className="text-sm text-[var(--oh-text-secondary)] hover:underline">
          Review starting data status
        </Link>
      </div>
    </main>
  );
}
