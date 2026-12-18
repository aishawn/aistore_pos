import type { SyncHealth } from "@/lib/api";
import type {
  ShopfrontActiveJob,
  ShopfrontArea,
  ShopfrontAreaKey,
  ShopfrontAreaState,
  ShopfrontConnectionState,
  ShopfrontMetric,
  ShopfrontSchedule,
  ShopfrontSyncState,
} from "@/lib/shopfront-overview";

export type PosIntegrationCounts = {
  health: SyncHealth | null;
  taxRates: number | null;
  paymentMethods: number | null;
  registers: number | null;
};

const JOB_LABELS: Record<string, string> = {
  daily_sync: "Store data",
  settings_import: "Settings & registers",
  customers: "Customers",
  extended_data: "Promotions & payments",
  supply_chain: "Suppliers & purchase orders",
  catalog_audit: "Catalogue audit",
};

export const CONNECTION_LABELS: Record<ShopfrontConnectionState, string> = {
  "not-mapped": "Not linked",
  "needs-credentials": "Sign-in needed",
  "sign-in-failed": "Sign-in failed",
  untested: "Test needed",
  connected: "Connected",
  "authorization-needed": "Authorisation needed",
  unknown: "Status unavailable",
};

export const AUTH_MODE_LABELS: Record<string, string> = {
  web_session: "Shopfront sign-in",
  oauth: "Shopfront authorisation",
  unknown: "Shopfront connection",
};

export const AREA_STATE_LABELS: Record<ShopfrontAreaState, string> = {
  "up-to-date": "Up to date",
  warnings: "Synced with warnings",
  syncing: "Syncing",
  queued: "Queued",
  attention: "Needs attention",
  "not-synced": "Not synced yet",
};

export const SYNC_STATE_LABELS: Record<ShopfrontSyncState, string> = {
  ...AREA_STATE_LABELS,
  unavailable: "Status unavailable",
};

export type StatusTone = "success" | "warning" | "danger" | "info" | "neutral";

export function connectionTone(state: ShopfrontConnectionState): StatusTone {
  if (state === "connected") return "success";
  if (state === "sign-in-failed" || state === "authorization-needed") {
    return "danger";
  }
  if (state === "needs-credentials" || state === "not-mapped") return "warning";
  return "neutral";
}

export function syncTone(state: ShopfrontSyncState): StatusTone {
  if (state === "up-to-date") return "success";
  if (state === "warnings") return "warning";
  if (state === "syncing" || state === "queued") return "info";
  if (state === "attention") return "danger";
  return "neutral";
}

export function areaTone(state: ShopfrontAreaState): StatusTone {
  return syncTone(state);
}

const STATUS_TONES: Record<StatusTone, string> = {
  success: "border-emerald-200 bg-emerald-50 text-emerald-800",
  warning: "border-amber-200 bg-amber-50 text-amber-800",
  danger: "border-rose-200 bg-rose-50 text-rose-800",
  info: "border-sky-200 bg-sky-50 text-sky-800",
  neutral: "border-[var(--oh-border)] bg-[var(--oh-surface)] text-[var(--oh-text-secondary)]",
};

export function statusToneClass(tone: StatusTone): string {
  return STATUS_TONES[tone];
}

export function statusDotClass(tone: StatusTone): string {
  switch (tone) {
    case "success":
      return "bg-emerald-500";
    case "warning":
      return "bg-amber-500";
    case "danger":
      return "bg-rose-500";
    case "info":
      return "bg-sky-500";
    default:
      return "bg-[var(--oh-muted)]";
  }
}

export function jobTypeLabel(type: string): string {
  return JOB_LABELS[type] ?? "Shopfront data";
}

export function activeJobTitle(active: ShopfrontActiveJob): string {
  const subject = jobTypeLabel(active.type);
  return active.status === "queued" ? `Waiting to sync ${subject.toLowerCase()}` : `Syncing ${subject.toLowerCase()}`;
}

function humanPhase(phase: string | null): string | null {
  if (!phase) return null;
  const productFetch = phase.match(/^products:fetched:(\d+)/);
  if (productFetch) {
    return `Fetching products (${Number(productFetch[1]).toLocaleString("en-AU")} so far)`;
  }
  if (phase.startsWith("pos_sales:")) {
    const [, progress] = phase.split(":", 2);
    return progress ? `Importing sales (${progress})` : "Importing sales";
  }
  if (phase.includes("pos_import")) return "Importing to Orithos";
  if (phase.includes("sales")) return "Fetching sales";
  if (phase.includes("inventory")) return "Updating stock";
  if (phase.includes("product")) return "Fetching products";
  if (phase.includes("promote") || phase.includes("settings")) return "Applying settings";
  if (phase.includes("customer")) return "Updating customers";
  if (phase.includes("supply")) return "Updating suppliers and purchase orders";
  return null;
}

export function activeJobDetail(active: ShopfrontActiveJob): string {
  if (active.status === "queued") return "A sync is queued and will start automatically.";
  return humanPhase(active.phase) ?? "Working on the latest data.";
}

function formatNumber(value: number): string {
  return new Intl.NumberFormat("en-AU").format(value);
}

function plural(count: number, singular: string, pluralName = `${singular}s`): string {
  return `${formatNumber(count)} ${count === 1 ? singular : pluralName}`;
}

export function formatDateTime(value: string | null, timeZone: string): string {
  if (!value) return "Never";
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return "Unknown";
  return new Intl.DateTimeFormat("en-AU", {
    dateStyle: "medium",
    timeStyle: "short",
    timeZone,
  }).format(date);
}

export function formatRelative(value: string | null): string {
  if (!value) return "";
  const date = new Date(value);
  const time = date.getTime();
  if (!Number.isFinite(time)) return "";
  const seconds = Math.max(0, Math.floor((Date.now() - time) / 1000));
  if (seconds < 60) return "just now";
  const minutes = Math.floor(seconds / 60);
  if (minutes < 60) return `${minutes} min ago`;
  const hours = Math.floor(minutes / 60);
  if (hours < 24) return `${hours} ${hours === 1 ? "hour" : "hours"} ago`;
  const days = Math.floor(hours / 24);
  if (days < 7) return `${days} ${days === 1 ? "day" : "days"} ago`;
  return "";
}

/** "02:30" → "2:30 am", without depending on a locale's date formatter. */
export function formatClockTime(value: string): string {
  const match = value.match(/^(\d{1,2}):(\d{2})$/);
  if (!match) return value;
  const hour = Number(match[1]);
  const minute = match[2];
  const suffix = hour >= 12 ? "pm" : "am";
  const displayHour = hour % 12 === 0 ? 12 : hour % 12;
  return `${displayHour}:${minute} ${suffix}`;
}

function formatTimes(times: string[]): string {
  const formatted = times.map(formatClockTime);
  if (formatted.length <= 1) return formatted[0] ?? "";
  if (formatted.length === 2) return `${formatted[0]} and ${formatted[1]}`;
  return `${formatted.slice(0, -1).join(", ")} and ${formatted[formatted.length - 1]}`;
}

export function scheduleSummary(schedule: ShopfrontSchedule | null): string {
  if (!schedule) return "Schedule unavailable";
  if (!schedule.schedulerEnabled) return "Automatic sync is turned off";
  const parts: string[] = [];
  if (schedule.intervalMinutes) parts.push(`every ${plural(schedule.intervalMinutes, "minute")}`);
  if (schedule.fullInventoryTimes.length) {
    parts.push(`full sync at ${formatTimes(schedule.fullInventoryTimes)}`);
  } else if (schedule.dailyTimes.length) {
    parts.push(`scheduled sync at ${formatTimes(schedule.dailyTimes)}`);
  }
  return parts.length ? parts.join(" · ") : "No automatic schedule configured";
}

function hasMetric(area: ShopfrontArea, label: string): boolean {
  return area.metrics.some((metric) => metric.label === label);
}

function entityCount(health: SyncHealth | null, key: string): number | null {
  if (!health) return null;
  return health.entities.find((entity) => entity.key === key)?.posCount ?? null;
}

function countParts(entries: Array<[number | null, string]>): string[] {
  return entries
    .filter((entry): entry is [number, string] => entry[0] !== null)
    .map(([count, singular]) => plural(count, singular));
}

/**
 * Add the cumulative "what is in Orithos" numbers from the POS read models.
 * These are kept visually separate from the latest crawl result so a stale run
 * count is never presented as a current total.
 */
export function addPosMetrics(
  area: ShopfrontArea,
  counts: PosIntegrationCounts,
): ShopfrontMetric[] {
  const metrics = [...area.metrics];
  const add = (metric: ShopfrontMetric) => {
    if (!metrics.some((existing) => existing.label === metric.label && existing.value === metric.value)) {
      metrics.push(metric);
    }
  };

  if (area.key === "sales" && counts.health) {
    const products = counts.health.products;
    const coverage = counts.health.inventory.coverage;
    if (products > 0) {
      add({
        label: "In Orithos",
        value: plural(products, "product"),
        ...(coverage !== null ? { hint: `${Math.round(coverage * 100)}% stock coverage` } : {}),
      });
    }
  }

  if (area.key === "settings") {
    const parts = countParts([
      [counts.taxRates, "tax rate"],
      [counts.paymentMethods, "payment method"],
      [counts.registers, "register"],
    ]);
    if (parts.length) {
      add({
        label: "In Orithos",
        value: parts.join(" · "),
        hint: "Includes records created locally in Orithos.",
      });
    }
  }

  if (area.key === "customers" && counts.health && !hasMetric(area, "Imported")) {
    const customers = entityCount(counts.health, "customers");
    if (customers !== null) add({ label: "In Orithos", value: plural(customers, "customer") });
  }

  if (area.key === "supply" && counts.health) {
    const purchases = entityCount(counts.health, "purchases");
    if (purchases !== null && !hasMetric(area, "Imported")) {
      add({ label: "In Orithos", value: plural(purchases, "purchase order") });
    }
  }

  if (area.key === "extras" && counts.health && !hasMetric(area, "Shopfront source")) {
    const promotions = entityCount(counts.health, "promotions");
    if (promotions !== null) add({ label: "In Orithos", value: plural(promotions, "promotion") });
  }

  return metrics;
}

export function areaHasWarning(
  warnings: Array<{ area?: ShopfrontAreaKey; severity: string }>,
  key: ShopfrontAreaKey,
): boolean {
  return warnings.some((warning) => warning.area === key);
}
