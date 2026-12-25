"use client";

import { useEffect, useRef, useState } from "react";
import { useRouter } from "next/navigation";
import { Barcode, Camera, Search } from "lucide-react";
import { useAuth } from "@/lib/auth";
import {
  apiFailureMessage,
  browseProducts,
  fetchAiClientConfig,
  sommelierIdentifyImage,
  type ProductBrowseItem,
  type SommelierWine,
} from "@/lib/api";

/**
 * One lookup surface for the sell floor: any product by name or barcode, plus a
 * wine-label photo for bottles whose barcode is missing, and for the customer
 * who brings in a bottle the shop does not stock.
 */

type ResultRow = {
  key: string;
  name: string;
  price: number;
  meta: string;
  wineProductId?: number;
};

type LabelVision = "checking" | "ready" | "off" | "unavailable" | "error";

export function ProductIdentifyPage() {
  const router = useRouter();
  const { ready, hasPermission } = useAuth();
  const barcodeRef = useRef<HTMLInputElement>(null);
  const labelRef = useRef<HTMLInputElement>(null);

  const [query, setQuery] = useState("");
  const [lastQuery, setLastQuery] = useState("");
  const [rows, setRows] = useState<ResultRow[]>([]);
  const [loading, setLoading] = useState(false);
  const [busyLabel, setBusyLabel] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [note, setNote] = useState<string | null>(null);
  const [extracted, setExtracted] = useState<string | null>(null);
  const [labelVision, setLabelVision] = useState<LabelVision>("checking");

  useEffect(() => {
    let cancelled = false;
    void fetchAiClientConfig()
      .then((config) => {
        if (cancelled) return;
        if (config.enabled === false) {
          setLabelVision("off");
          return;
        }
        const available = config.labelVisionAvailable ?? config.enabled;
        setLabelVision(available === false ? "unavailable" : "ready");
      })
      .catch(() => {
        if (!cancelled) setLabelVision("error");
      });
    return () => {
      cancelled = true;
    };
  }, []);

  /** The wine label needs the sommelier permission the rest of the wine tools use. */
  const canReadLabel = ready && hasPermission("ai.sommelier");

  async function search(value = query) {
    const term = value.trim();
    if (!term) return;
    setLastQuery(term);
    setLoading(true);
    setError(null);
    setNote(null);
    setExtracted(null);
    try {
      const result = await browseProducts(undefined, term);
      const next = (result.items ?? []).map(productRow);
      setRows(next);
      if (!next.length) setError("No matching product in this store.");
    } catch {
      setRows([]);
      setError("Could not search the store catalogue. Please try again.");
    } finally {
      setLoading(false);
    }
  }

  async function onLabelPhoto(file: File) {
    setLastQuery("");
    setLoading(true);
    setBusyLabel("Reading the label…");
    setError(null);
    setNote(null);
    setExtracted(null);
    try {
      const prepared = await compressLabelPhoto(file);
      const response = await sommelierIdentifyImage(prepared, prepared.name || "label.jpg");
      const label = response.extractedName?.trim() || null;
      const next = (response.items ?? []).map(wineRow);
      setExtracted(label);
      setRows(next);
      if (label) setQuery(label);
      if (response.note) setNote(response.note);
      else if (!next.length) setError("No matching product in this store.");
    } catch (failure) {
      const barcode = await tryLocalBarcode(file);
      if (barcode) {
        setQuery(barcode);
        await search(barcode);
        setNote("Could not read the label. Searched the barcode instead.");
        return;
      }
      setError(
        apiFailureMessage(
          failure,
          "Could not read that photo. Try a closer shot of the label.",
          "Please sign in again.",
        ),
      );
    } finally {
      setLoading(false);
      setBusyLabel(null);
    }
  }

  async function scanBarcode() {
    const Detector = barcodeDetector();
    if (!Detector) {
      setError("Barcode scanning is not supported on this device. Search by name instead.");
      return;
    }
    barcodeRef.current?.click();
  }

  async function readBarcodePhoto(file: File) {
    const Detector = barcodeDetector();
    if (!Detector) return;
    try {
      const bitmap = await createImageBitmap(file);
      const detector = new Detector({
        formats: ["ean_13", "ean_8", "upc_a", "upc_e", "code_128"],
      });
      const code = (await detector.detect(bitmap))[0]?.rawValue?.trim();
      if (!code) {
        setError("No barcode found. Try a closer photo or search by name.");
        return;
      }
      setQuery(code);
      await search(code);
    } catch {
      setError("Could not read that barcode. Search by name instead.");
    }
  }

  return (
    <main className="h-full min-h-0 overflow-x-hidden overflow-y-auto bg-[var(--oh-surface)] px-4 py-5 text-[var(--oh-text)] sm:px-6 sm:py-7">
      <div className="mx-auto w-full max-w-3xl">
        <header>
          <p className="text-[13px] font-semibold uppercase tracking-[.12em] text-[var(--oh-primary)]">
            Orithos AI
          </p>
          <h1 className="oh-type-title mt-2">Identify a product</h1>
          <p className="mt-2 text-[15px] leading-6 text-[var(--oh-muted)]">
            Search any product by name or barcode. Wine bottles can be read from
            the label when the barcode is missing.
          </p>
        </header>

        <form
          className="mt-6 flex gap-2"
          onSubmit={(event) => {
            event.preventDefault();
            void search();
          }}
        >
          <input
            value={query}
            onChange={(event) => setQuery(event.target.value)}
            placeholder="Product name or barcode"
            className="min-h-11 min-w-0 flex-1 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 py-2.5 text-[15px] outline-none placeholder:text-[var(--oh-placeholder)] focus:border-[var(--oh-primary)] focus:ring-2 focus:ring-blue-100"
            autoFocus
          />
          <button
            type="submit"
            disabled={loading || !query.trim()}
            className="inline-flex min-h-11 items-center gap-1.5 rounded-lg bg-[var(--oh-primary)] px-3 text-[14px] font-semibold text-white disabled:cursor-not-allowed disabled:opacity-60 sm:px-4"
          >
            <Search size={16} aria-hidden="true" />
            Search
          </button>
        </form>

        <input
          ref={barcodeRef}
          type="file"
          accept="image/*"
          capture="environment"
          className="hidden"
          onChange={(event) => {
            const file = event.target.files?.[0];
            if (file) void readBarcodePhoto(file);
            event.target.value = "";
          }}
        />
        <input
          ref={labelRef}
          type="file"
          accept="image/*"
          capture="environment"
          className="hidden"
          onChange={(event) => {
            const file = event.target.files?.[0];
            if (file) void onLabelPhoto(file);
            event.target.value = "";
          }}
        />

        <div className="mt-3 flex flex-wrap items-start gap-2">
          <button
            type="button"
            onClick={() => void scanBarcode()}
            className="inline-flex min-h-11 items-center gap-2 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 py-2 text-[14px] font-medium hover:bg-slate-50"
          >
            <Barcode size={16} aria-hidden="true" />
            Scan barcode
          </button>
          {canReadLabel ? (
            <button
              type="button"
              onClick={() => labelRef.current?.click()}
              disabled={loading || labelVision !== "ready"}
              className="inline-flex min-h-11 items-center gap-2 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 py-2 text-[14px] font-medium hover:bg-slate-50 disabled:cursor-not-allowed disabled:opacity-60"
            >
              <Camera size={16} aria-hidden="true" />
              Photograph wine label
            </button>
          ) : null}
        </div>

        {canReadLabel && labelVision !== "ready" ? (
          <p
            role={labelVision === "error" ? "alert" : "status"}
            className="mt-2 text-[13px] leading-5 text-[var(--oh-muted)]"
          >
            {labelVision === "checking"
              ? "Checking label photo availability…"
              : labelVision === "off"
                ? "Label photos need AI turned on. Name and barcode search still work."
                : labelVision === "unavailable"
                  ? "Label photo recognition is unavailable for this store. Name and barcode search still work."
                  : "Could not check label photo availability. Refresh and try again; name and barcode search still work."}
          </p>
        ) : null}

        {extracted ? (
          <p className="mt-3 rounded-lg bg-blue-50 px-3 py-2 text-[13px] text-blue-800">
            Label read as <span className="font-semibold">{extracted}</span>
          </p>
        ) : null}
        {note ? (
          <p className="mt-3 rounded-lg bg-amber-50 px-3 py-2 text-[13px] text-amber-800">{note}</p>
        ) : null}

        {loading || busyLabel ? (
          <p role="status" className="mt-4 text-[14px] text-[var(--oh-muted)]">
            {busyLabel ?? "Searching this store…"}
          </p>
        ) : null}
        {error ? (
          <div
            role="alert"
            className="mt-4 flex flex-wrap items-center gap-2 rounded-lg bg-rose-50 px-3 py-2 text-[13px] text-rose-700"
          >
            <span className="min-w-0 flex-1">{error}</span>
            {lastQuery && !loading ? (
              <button
                type="button"
                onClick={() => void search(lastQuery)}
                className="shrink-0 font-semibold underline underline-offset-2"
              >
                Retry search
              </button>
            ) : null}
          </div>
        ) : null}

        <ul className="mt-5 space-y-2">
          {rows.map((row) => {
            const body = (
              <>
                <div className="flex items-baseline justify-between gap-3">
                  <p className="min-w-0 text-[15px] font-semibold">{row.name}</p>
                  <p className="shrink-0 text-[15px] font-semibold text-[var(--oh-primary)]">
                    {formatAud(row.price)}
                  </p>
                </div>
                <p className="mt-1 text-[13px] text-[var(--oh-muted)]">{row.meta}</p>
              </>
            );
            return row.wineProductId ? (
              <li key={row.key}>
                <button
                  type="button"
                  onClick={() => router.push(`/sommelier/wine/${row.wineProductId}`)}
                  className="w-full rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-4 py-3 text-left shadow-[var(--oh-shadow-card)] transition hover:border-[var(--oh-primary)]"
                >
                  {body}
                </button>
              </li>
            ) : (
              <li
                key={row.key}
                className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-4 py-3 shadow-[var(--oh-shadow-card)]"
              >
                {body}
              </li>
            );
          })}
        </ul>
      </div>
    </main>
  );
}

function productRow(item: ProductBrowseItem): ResultRow {
  return {
    key: `product-${item.id}`,
    name: item.name,
    price: item.price,
    meta: item.categoryName || "Product",
  };
}

function wineRow(item: SommelierWine): ResultRow {
  const taste = [item.varietal, item.drynessLabel, item.bodyLabel].filter(Boolean).join(" · ");
  const stock = item.stockQuantity != null ? `Stock ${item.stockQuantity}` : "";
  return {
    key: `wine-${item.productId}`,
    name: item.name,
    price: item.sellPrice,
    meta: [taste, stock].filter(Boolean).join(" · ") || "Wine",
    wineProductId: item.productId,
  };
}

async function compressLabelPhoto(file: File): Promise<File> {
  if (file.size < 800_000 && (file.type === "image/jpeg" || file.type === "image/jpg")) {
    return file;
  }
  try {
    const bitmap = await createImageBitmap(file);
    const max = 1600;
    const scale = Math.min(1, max / Math.max(bitmap.width, bitmap.height));
    const w = Math.max(1, Math.round(bitmap.width * scale));
    const h = Math.max(1, Math.round(bitmap.height * scale));
    const canvas = document.createElement("canvas");
    canvas.width = w;
    canvas.height = h;
    const ctx = canvas.getContext("2d");
    if (!ctx) return file;
    ctx.drawImage(bitmap, 0, 0, w, h);
    const blob = await new Promise<Blob | null>((resolve) => canvas.toBlob(resolve, "image/jpeg", 0.82));
    if (!blob) return file;
    return new File([blob], "label.jpg", { type: "image/jpeg" });
  } catch {
    return file;
  }
}

async function tryLocalBarcode(file: File): Promise<string | null> {
  try {
    const Detector = barcodeDetector();
    if (!Detector) return null;
    const detector = new Detector({ formats: ["ean_13", "ean_8", "upc_a", "upc_e", "code_128"] });
    const bitmap = await createImageBitmap(file);
    const codes = await detector.detect(bitmap);
    const value = codes[0]?.rawValue?.trim();
    return value || null;
  } catch {
    return null;
  }
}

function barcodeDetector() {
  return (
    window as Window & {
      BarcodeDetector?: new (options: { formats: string[] }) => {
        detect: (source: ImageBitmap) => Promise<{ rawValue: string }[]>;
      };
    }
  ).BarcodeDetector;
}

function formatAud(value: number) {
  return new Intl.NumberFormat("en-AU", {
    style: "currency",
    currency: "AUD",
  }).format(value || 0);
}
