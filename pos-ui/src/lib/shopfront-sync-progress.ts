export type ShopfrontSyncProgress = {
  stage?: string | null;
  processed?: number | null;
  total?: number | null;
  stageStartedAt?: string | null;
  updatedAt?: string | null;
};

export type SyncProgressDisplay = {
  stage: string;
  label: string;
  detail: string | null;
  /** Real completed share; only shown when the crawler supplies both sides. */
  percent: number | null;
  etaText: string | null;
  elapsedText: string | null;
  needsAttention: boolean;
};

export type PendingSyncScope = {
  title: string;
  summary: string;
  next: string | null;
};

const MONTHS = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];
const NUMBER = new Intl.NumberFormat("en-AU");

function count(value: number | null | undefined): number | null {
  return typeof value === "number" && Number.isFinite(value) && value >= 0 ? Math.floor(value) : null;
}

function businessDate(value?: string | null): string | null {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value ?? "");
  if (!match) return null;
  const month = Number(match[2]);
  if (month < 1 || month > 12) return null;
  return `${Number(match[3])} ${MONTHS[month - 1]} ${match[1]}`;
}

function dateRange(from?: string | null, to?: string | null): string | null {
  const first = businessDate(from);
  const last = businessDate(to);
  if (first && last) return first === last ? first : `${first} – ${last}`;
  return first ?? last;
}

function duration(seconds: number): string {
  if (seconds < 60) return `${seconds}s`;
  const minutes = Math.floor(seconds / 60);
  if (minutes < 60) return `${minutes}m ${seconds % 60}s`;
  return `${Math.floor(minutes / 60)}h ${minutes % 60}m`;
}

function estimate(seconds: number): string {
  if (seconds < 60) {
    return `Estimated: about ${Math.max(5, Math.ceil(seconds / 5) * 5)} seconds remaining`;
  }
  if (seconds < 3600) return `Estimated: about ${Math.ceil(seconds / 60)} min remaining`;
  const minutes = Math.round((seconds % 3600) / 60);
  return `Estimated: about ${Math.floor(seconds / 3600)} hr${minutes ? ` ${minutes} min` : ""} remaining`;
}

/** Scope copy reflects the job actually queued by the connector. */
export function pendingSyncScope(
  kind?: string | null,
  from?: string | null,
  to?: string | null,
): PendingSyncScope {
  const range = dateRange(from, to);
  switch (kind) {
    case "INITIAL_SNAPSHOT":
      return {
        title: "Building your first AI snapshot",
        summary: `Loading the full product catalogue, current stock and sales for the last completed business day${range ? ` (${range})` : ""}.`,
        next: "The latest 90 days of sales history load in a second step after this snapshot.",
      };
    case "INITIAL_SALES":
      return {
        title: "Backfilling sales history",
        summary: `Loading the latest 90 days of sales${range ? ` (${range})` : ""}. The products and current stock from the first snapshot stay available while this runs.`,
        next: "When this finishes, sales history is available and routine syncs continue on the schedule.",
      };
    case "FULL_SNAPSHOT":
      return {
        title: "Refreshing the full store snapshot",
        summary: `Rechecking the product catalogue, current stock and recent sales${range ? ` for ${range}` : ""}.`,
        next: null,
      };
    case "INCREMENTAL":
      return {
        title: "Syncing recent sales",
        summary: `Checking recent sales and product updates${range ? ` for ${range}` : ""}. The last stock snapshot stays in place.`,
        next: null,
      };
    default:
      return {
        title: "Syncing Shopfront data",
        summary: "Orithos is reading updates from the connected Shopfront store.",
        next: null,
      };
  }
}

/**
 * Show a real percentage only when the crawler has supplied both the completed
 * count and a source-derived total. Before that, keep the bar indeterminate.
 * ETA is a rough remaining-time estimate from the average rate of this stage.
 */
export function syncProgressDisplay(
  progress?: ShopfrontSyncProgress | null,
  nowMs?: number | null,
): SyncProgressDisplay {
  const stage = progress?.stage || "starting";
  const processed = count(progress?.processed);
  const total = count(progress?.total);
  const startedMs = progress?.stageStartedAt ? Date.parse(progress.stageStartedAt) : Number.NaN;
  const elapsedSeconds = typeof nowMs === "number" && Number.isFinite(startedMs)
    ? Math.max(0, Math.floor((nowMs - startedMs) / 1000))
    : null;

  const labels: Record<string, string> = {
    queued: "Waiting for a sync worker",
    starting: "Starting the read-only sync",
    sales: "Fetching sales from Shopfront",
    sales_processing: "Preparing sales data",
    catalog: "Fetching the product catalogue",
    products: "Fetching the product catalogue",
    catalog_details: "Completing product details",
    inventory: "Refreshing stock from Shopfront",
    pos_import: "Saving the snapshot into Orithos",
    failed: "The sync stopped before completing",
    working: "Syncing Shopfront data",
  };
  const label = labels[stage] ?? "Syncing Shopfront data";
  let detail: string | null = null;
  let percent: number | null = null;
  let etaText: string | null = null;

  if (stage === "inventory" && processed !== null) {
    detail = total !== null
      ? `${NUMBER.format(Math.min(processed, total))} of ${NUMBER.format(total)} stock records checked`
      : `${NUMBER.format(processed)} stock records checked`;
  } else if (stage === "sales") {
    detail = processed !== null
      ? total !== null
        ? `${NUMBER.format(Math.min(processed, total))} of ${NUMBER.format(total)} sales fetched`
        : processed > 0 ? `${NUMBER.format(processed)} sales fetched so far` : null
      : null;
  } else if (stage === "sales_processing") {
    detail = processed !== null
      ? total !== null
        ? `${NUMBER.format(Math.min(processed, total))} of ${NUMBER.format(total)} sales prepared`
        : processed > 0 ? `${NUMBER.format(processed)} unique sales ready to process` : null
      : null;
  } else if (stage === "products" || stage === "catalog") {
    detail = processed !== null
      ? total !== null
        ? `${NUMBER.format(Math.min(processed, total))} of ${NUMBER.format(total)} products fetched`
        : processed > 0 ? `${NUMBER.format(processed)} products fetched so far` : null
      : null;
  } else if (stage === "catalog_details") {
    detail = processed !== null
      ? total !== null
        ? `${NUMBER.format(Math.min(processed, total))} of ${NUMBER.format(total)} product details checked`
        : processed > 0 ? `${NUMBER.format(processed)} products found; completing details` : null
      : null;
  } else if (stage === "pos_import") {
    detail = "Shopfront read complete. Records are being saved and promoted in Orithos.";
  } else if (stage === "queued") {
    detail = "A sync worker will pick up this job next.";
  } else if (stage === "failed") {
    detail = "Check the last error below before trying again.";
  }

  if (
    processed !== null
    && total !== null
    && total > 0
    && (stage === "inventory" || stage === "sales" || stage === "sales_processing"
      || stage === "catalog" || stage === "products" || stage === "catalog_details")
  ) {
    percent = processed >= total ? 99 : Math.max(0, Math.min(99, Math.floor((processed / total) * 100)));
    if (processed > 0 && processed < total && elapsedSeconds !== null && elapsedSeconds >= 3) {
      etaText = estimate(Math.ceil(((total - processed) * elapsedSeconds) / processed));
    }
  }

  return {
    stage,
    label,
    detail,
    percent,
    etaText,
    elapsedText: elapsedSeconds !== null ? `${duration(elapsedSeconds)} elapsed` : null,
    needsAttention: stage === "failed",
  };
}
