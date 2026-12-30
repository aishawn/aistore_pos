"use client";

import { useEffect, useState } from "react";
import { Download, ExternalLink } from "lucide-react";
import { Modal } from "@/components/admin/Modal";
import { refreshAccessToken } from "@/lib/api";

async function fetchOrderPdf(orderId: number | string, disposition: "inline" | "attachment"): Promise<Blob> {
  const path = `/api/orders/${orderId}/pdf?disposition=${disposition}`;
  const load = () => fetch(path, { cache: "no-store", credentials: "same-origin" });
  let response = await load();
  if (response.status === 401) {
    const refreshed = await refreshAccessToken();
    if (refreshed === "ok") response = await load();
  }
  if (!response.ok) {
    let message = `Download failed (${response.status})`;
    if (response.status === 401) message = "Your session has expired. Sign in again to view this PDF.";
    else if (response.status >= 500) message = "The PDF service is temporarily unavailable. Try again shortly.";
    else {
      try {
        const json = (await response.json()) as { message?: string };
        if (json?.message) message = json.message;
      } catch {
        // Keep the status fallback for non-JSON responses.
      }
    }
    throw new Error(message);
  }
  const blob = await response.blob();
  if (blob.size === 0) throw new Error("The PDF file was empty.");
  return blob;
}

/** Inline PDF preview of a purchase order with a real download action. */
export function OrderPdfPreviewModal({
  orderId,
  title,
  onClose,
}: {
  orderId: number | string;
  title: string;
  onClose: () => void;
}) {
  const [blobUrl, setBlobUrl] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [retryToken, setRetryToken] = useState(0);
  const [downloadBusy, setDownloadBusy] = useState(false);
  const [downloadError, setDownloadError] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    let url: string | null = null;
    fetchOrderPdf(orderId, "inline")
      .then((blob) => {
        if (cancelled) return;
        url = URL.createObjectURL(blob);
        setBlobUrl(url);
        setLoading(false);
      })
      .catch((cause: unknown) => {
        if (cancelled) return;
        setError(cause instanceof Error ? cause.message : "Unable to load the PDF preview.");
        setLoading(false);
      });
    return () => {
      cancelled = true;
      if (url) URL.revokeObjectURL(url);
    };
  }, [orderId, retryToken]);

  function retryPreview() {
    setLoading(true);
    setError(null);
    setBlobUrl(null);
    setRetryToken((value) => value + 1);
  }

  async function downloadPdf() {
    setDownloadBusy(true);
    setDownloadError(null);
    let url: string | null = null;
    try {
      const blob = await fetchOrderPdf(orderId, "attachment");
      url = URL.createObjectURL(blob);
      const anchor = document.createElement("a");
      anchor.href = url;
      anchor.download = `order-${orderId}.pdf`;
      document.body.appendChild(anchor);
      anchor.click();
      anchor.remove();
    } catch (cause) {
      setDownloadError(cause instanceof Error ? cause.message : "Download failed.");
    } finally {
      if (url) URL.revokeObjectURL(url);
      setDownloadBusy(false);
    }
  }

  return (
    <Modal
      title={title}
      onClose={onClose}
      maxWidthClassName="max-w-[1100px]"
      footer={
        <>
          <button
            type="button"
            onClick={onClose}
            className="min-h-11 rounded-md border border-[var(--oh-border)] px-4 text-sm font-semibold text-[var(--oh-text)] hover:bg-[var(--oh-surface)] focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
          >
            Close
          </button>
          {blobUrl && (
            <a
              href={blobUrl}
              target="_blank"
              rel="noreferrer"
              className="inline-flex min-h-11 items-center justify-center gap-2 rounded-md border border-[var(--oh-border)] px-4 text-sm font-semibold text-[var(--oh-text)] hover:bg-[var(--oh-surface)] focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
            >
              <ExternalLink size={16} aria-hidden />
              Open in new tab
            </a>
          )}
          <button
            type="button"
            disabled={downloadBusy}
            onClick={() => void downloadPdf()}
            className="inline-flex min-h-11 items-center justify-center gap-2 rounded-md bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white hover:bg-[var(--oh-primary-hover)] focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-50"
          >
            <Download size={16} aria-hidden />
            {downloadBusy ? "Downloading…" : "Download PDF"}
          </button>
        </>
      }
    >
      {loading && (
        <div role="status" className="grid h-[60vh] min-h-[320px] place-items-center text-sm text-[var(--oh-muted)]">
          Preparing PDF preview…
        </div>
      )}
      {!loading && error && (
        <div role="alert" className="grid h-[60vh] min-h-[320px] place-items-center px-4 text-center">
          <div>
            <p className="text-sm font-semibold text-rose-800">{error}</p>
            <p className="mt-1 text-xs text-[var(--oh-muted)]">The purchase order PDF could not be previewed.</p>
            <button
              type="button"
              onClick={retryPreview}
              className="mt-4 min-h-11 rounded-md border border-[var(--oh-border)] px-4 text-sm font-semibold text-[var(--oh-text)] hover:bg-[var(--oh-surface)]"
            >
              Try again
            </button>
          </div>
        </div>
      )}
      {!loading && !error && blobUrl && (
        <iframe
          title={`PDF preview: ${title}`}
          src={`${blobUrl}#view=FitH`}
          className="h-[68vh] min-h-[380px] w-full rounded-md border border-[var(--oh-border)] bg-white"
        />
      )}
      {downloadError && (
        <p role="alert" className="mt-3 rounded-md border border-rose-200 bg-rose-50 px-3 py-2 text-sm text-rose-800">
          {downloadError}
        </p>
      )}
    </Modal>
  );
}
