export type ShopfrontAuthMode = "web_session" | "oauth" | "unknown";

export type ShopfrontConnectionState =
  | "not-mapped"
  | "needs-credentials"
  | "sign-in-failed"
  | "untested"
  | "connected"
  | "authorization-needed"
  | "unknown";

export type ShopfrontSyncState =
  | "up-to-date"
  | "warnings"
  | "syncing"
  | "queued"
  | "attention"
  | "not-synced"
  | "unavailable";

export type ShopfrontAreaState = Exclude<ShopfrontSyncState, "unavailable">;

export type ShopfrontAreaKey = "sales" | "customers" | "settings" | "extras" | "supply";

export type ShopfrontWarningSeverity = "review" | "limitation";

export type ShopfrontMetric = {
  label: string;
  value: string;
  hint?: string;
};

export type ShopfrontWarning = {
  code: string;
  severity: ShopfrontWarningSeverity;
  message: string;
  area: ShopfrontAreaKey;
};

export type ShopfrontAreaTechnical = {
  jobId: number | null;
  jobType: string;
  status: string | null;
  phase: string | null;
  startedAt: string | null;
  finishedAt: string | null;
  lastSuccessJobId: number | null;
};

export type ShopfrontArea = {
  key: ShopfrontAreaKey;
  label: string;
  description: string;
  state: ShopfrontAreaState;
  metrics: ShopfrontMetric[];
  lastSuccessAt: string | null;
  latestRunAt: string | null;
  technical: ShopfrontAreaTechnical | null;
};

export type ShopfrontActiveJob = {
  id: number | null;
  type: string;
  status: "queued" | "running" | "unknown";
  phase: string | null;
  startedAt: string | null;
};

export type ShopfrontConnection = {
  state: ShopfrontConnectionState;
  authMode: ShopfrontAuthMode;
  configured: boolean;
  lastVerifiedAt: string | null;
  canEditCredentials: boolean;
  canTest: boolean;
};

export type ShopfrontSchedule = {
  schedulerEnabled: boolean;
  intervalMinutes: number | null;
  dailyTimes: string[];
  fullInventoryTimes: string[];
  timezone: string;
  nextRunAt: string | null;
};

export type ShopfrontSync = {
  state: ShopfrontSyncState;
  active: ShopfrontActiveJob | null;
  lastSuccessAt: string | null;
  latestRunAt: string | null;
  areas: ShopfrontArea[];
  warnings: ShopfrontWarning[];
};

export type ShopfrontOverview = {
  generatedAt: string;
  sourceKey: string | null;
  targetKey: string;
  sourceLabel: string;
  targetLabel: string;
  timezone: string;
  connection: ShopfrontConnection;
  schedule: ShopfrontSchedule | null;
  sync: ShopfrontSync;
  runtimeSha: string | null;
  diagnostics: {
    scheduleAvailable: boolean;
    storesAvailable: boolean;
    statusAvailable: boolean;
  };
};

export type ShopfrontOverviewInput = {
  generatedAt: string;
  sourceKey: string | null;
  targetKey: string;
  schedule: unknown;
  stores: unknown;
  status: unknown;
};

type UnknownRecord = Record<string, unknown>;

type AreaDefinition = {
  key: ShopfrontAreaKey;
  label: string;
  description: string;
  jobType: string;
};

const AREA_DEFINITIONS: AreaDefinition[] = [
  {
    key: "sales",
    label: "Sales, products & stock",
    description: "Sales, products and on-hand stock",
    jobType: "daily_sync",
  },
  {
    key: "customers",
    label: "Customers",
    description: "Customer records and balances",
    jobType: "customers",
  },
  {
    key: "settings",
    label: "Settings & registers",
    description: "Tax rates, payment methods and registers",
    jobType: "settings_import",
  },
  {
    key: "extras",
    label: "Promotions & payments",
    description: "Promotions, price lists and customer payments",
    jobType: "extended_data",
  },
  {
    key: "supply",
    label: "Suppliers & purchase orders",
    description: "Suppliers and purchase orders",
    jobType: "supply_chain",
  },
];

const DEFAULT_TIMEZONE = "Australia/Melbourne";
function asRecord(value: unknown): UnknownRecord {
  return value && typeof value === "object" && !Array.isArray(value)
    ? value as UnknownRecord
    : {};
}

function firstRecord(...values: unknown[]): UnknownRecord {
  for (const value of values) {
    if (value && typeof value === "object" && !Array.isArray(value)) {
      return value as UnknownRecord;
    }
  }
  return {};
}

function asArray(value: unknown): unknown[] {
  return Array.isArray(value) ? value : [];
}

function asText(value: unknown): string | null {
  return typeof value === "string" && value.trim() ? value : null;
}

function asNumber(value: unknown): number | null {
  if (typeof value === "number" && Number.isFinite(value)) return value;
  if (typeof value === "string" && value.trim() !== "") {
    const parsed = Number(value);
    return Number.isFinite(parsed) ? parsed : null;
  }
  return null;
}

function asStringList(value: unknown): string[] | null {
  if (!Array.isArray(value)) return null;
  return value
    .map((item) => typeof item === "string" ? item.trim() : "")
    .filter(Boolean);
}

function formatNumber(value: number): string {
  return new Intl.NumberFormat("en-AU").format(value);
}

function countLabel(count: number, singular: string, plural = `${singular}s`): string {
  return `${formatNumber(count)} ${count === 1 ? singular : plural}`;
}

function asStoreList(value: unknown): unknown[] | null {
  if (Array.isArray(value)) return value;
  const envelope = asRecord(value);
  if (Array.isArray(envelope.data)) return envelope.data;
  return null;
}

function storeForSource(stores: unknown, sourceKey: string): UnknownRecord | null {
  const list = asStoreList(stores);
  if (!list) return null;
  for (const item of list) {
    const store = asRecord(item);
    if (asText(store.store_key) === sourceKey) return store;
  }
  return null;
}

function latestOf(values: Array<string | null>): string | null {
  let latest: string | null = null;
  let latestTime = -Infinity;
  for (const value of values) {
    if (!value) continue;
    const time = Date.parse(value);
    if (Number.isFinite(time) && time > latestTime) {
      latest = value;
      latestTime = time;
    }
  }
  return latest;
}

function buildSchedule(
  scheduleValue: unknown,
  sourceKey: string,
  fallbackTimezone: string,
): ShopfrontSchedule | null {
  const schedule = asRecord(scheduleValue);
  if (Object.keys(schedule).length === 0) return null;

  const storeSchedules = asRecord(schedule.store_schedules);
  const storeSchedule = asRecord(storeSchedules[sourceKey]);
  const dailyTimes = asStringList(storeSchedule.daily_times)
    ?? asStringList(schedule.daily_times)
    ?? [];
  const fullInventoryTimes = asStringList(storeSchedule.full_inventory_times)
    ?? asStringList(schedule.full_inventory_times)
    ?? [];
  const storeInterval = asNumber(storeSchedule.interval_minutes);
  const globalInterval = asNumber(schedule.interval_minutes);
  const intervalMinutes = storeInterval ?? globalInterval;
  const schedulerEnabled = schedule.sync_scheduler_enabled === true;
  const timezone = asText(schedule.timezone) ?? fallbackTimezone;

  const nextRunById = new Map<string, string>();
  for (const item of asArray(schedule.jobs)) {
    const job = asRecord(item);
    const id = asText(job.id);
    const nextRun = asText(job.next_run_time);
    if (id && nextRun) nextRunById.set(id, nextRun);
  }

  const candidates: string[] = [];
  if (schedulerEnabled) {
    if (intervalMinutes !== null && intervalMinutes > 0) {
      const jobId = storeSchedule.interval_minutes !== undefined
        ? `shopfront-sync-interval-${sourceKey}`
        : "shopfront-sync-interval";
      const next = nextRunById.get(jobId);
      if (next) candidates.push(next);
    }
    for (const time of dailyTimes) {
      const compact = time.replace(":", "").padStart(4, "0");
      const next = nextRunById.get(`shopfront-sync-${compact}`);
      if (next) candidates.push(next);
    }
  }

  let nextRunAt: string | null = null;
  let nextRunTime = Infinity;
  for (const candidate of candidates) {
    const time = Date.parse(candidate);
    if (Number.isFinite(time) && time < nextRunTime) {
      nextRunAt = candidate;
      nextRunTime = time;
    }
  }

  return {
    schedulerEnabled,
    intervalMinutes: intervalMinutes !== null && intervalMinutes > 0 ? intervalMinutes : null,
    dailyTimes: Array.from(new Set(dailyTimes)),
    fullInventoryTimes: Array.from(new Set(fullInventoryTimes)),
    timezone,
    nextRunAt,
  };
}

function activeJob(value: unknown): ShopfrontActiveJob | null {
  const job = asRecord(value);
  const status = asText(job.status)?.toLowerCase();
  if (status !== "queued" && status !== "running") return null;
  return {
    id: asNumber(job.id),
    type: asText(job.type) ?? asText(job.job_type) ?? "sync",
    status,
    phase: asText(job.phase),
    startedAt: asText(job.started_at) ?? asText(job.created_at),
  };
}

function connectionFor(
  sourceKey: string | null,
  store: UnknownRecord | null,
  storesAvailable: boolean,
): ShopfrontConnection {
  if (!sourceKey) {
    return {
      state: "not-mapped",
      authMode: "unknown",
      configured: false,
      lastVerifiedAt: null,
      canEditCredentials: false,
      canTest: false,
    };
  }
  if (!storesAvailable || !store) {
    return {
      state: "unknown",
      authMode: "unknown",
      configured: false,
      lastVerifiedAt: null,
      canEditCredentials: false,
      canTest: false,
    };
  }

  const authModeRaw = asText(store.auth_mode)?.toLowerCase();
  const authMode: ShopfrontAuthMode =
    authModeRaw === "web_session" || authModeRaw === "oauth" ? authModeRaw : "unknown";
  const webSession = asRecord(store.web_session);
  const configured = authMode === "web_session"
    ? webSession.configured === true
    : authMode === "oauth" && asText(store.token_status) === "active";
  const lastLoginAt = asText(webSession.last_login_at);

  let state: ShopfrontConnectionState;
  if (authMode === "web_session") {
    if (!configured) state = "needs-credentials";
    else if (asText(webSession.last_login_error)) state = "sign-in-failed";
    else if (lastLoginAt) state = "connected";
    else state = "untested";
  } else if (authMode === "oauth") {
    state = configured ? "connected" : "authorization-needed";
  } else {
    state = "unknown";
  }

  return {
    state,
    authMode,
    configured,
    lastVerifiedAt: authMode === "web_session" ? lastLoginAt : null,
    canEditCredentials: authMode === "web_session",
    canTest: true,
  };
}

function areaStateFor(freshness: string | null, active: ShopfrontActiveJob | null): ShopfrontAreaState {
  if (active?.status === "running") return "syncing";
  if (active?.status === "queued") return "queued";
  switch ((freshness ?? "").toLowerCase()) {
    case "fresh":
    case "completed":
    case "complete":
    case "success":
    case "succeeded":
      return "up-to-date";
    case "partial":
      return "warnings";
    case "failed":
    case "stale":
      return "attention";
    case "running":
      return "syncing";
    case "queued":
      return "queued";
    default:
      return "not-synced";
  }
}

function latestJobId(summary: UnknownRecord): number | null {
  const terminal = asRecord(summary.latest_terminal);
  const success = asRecord(summary.latest_success);
  const active = asRecord(summary.active);
  return asNumber(terminal.id) ?? asNumber(success.id) ?? asNumber(active.id);
}

function jobRecordFor(
  dataJobs: UnknownRecord[],
  summary: UnknownRecord,
): UnknownRecord | null {
  const terminal = asRecord(summary.latest_terminal);
  const terminalId = asNumber(terminal.id);
  if (terminalId !== null) {
    const job = dataJobs.find((item) => asNumber(item.id) === terminalId);
    if (job) return job;
  }
  return null;
}

type ExtractResult = {
  metrics: ShopfrontMetric[];
  warnings: ShopfrontWarning[];
};

function extractSales(
  payload: UnknownRecord,
  sourceKey: string,
  targetKey: string,
): ExtractResult {
  const auditMap = asRecord(payload.sales_import_audit);
  const targetAuditKey = targetKey === sourceKey ? "primary" : `primary:${targetKey}`;
  const audit = firstRecord(
    auditMap[targetAuditKey],
    auditMap.primary,
    auditMap[targetKey],
  );
  const expected = asNumber(audit.expected) ?? asNumber(payload.sale_total);
  const imported = asNumber(audit.imported) ?? asNumber(payload.sales_offset);
  const rejected = asNumber(audit.rejected) ?? 0;
  const skipped = asNumber(audit.skipped) ?? 0;
  const unmatched = asNumber(audit.unmatched_lines) ?? 0;

  const hints: string[] = [];
  if (rejected > 0) hints.push(`${formatNumber(rejected)} rejected`);
  if (skipped > 0) hints.push(`${formatNumber(skipped)} skipped`);
  if (unmatched > 0) hints.push(`${formatNumber(unmatched)} unmatched sales lines`);

  const metrics: ShopfrontMetric[] = [];
  if (imported !== null && expected !== null) {
    metrics.push({
      label: "Imported",
      value: `${formatNumber(imported)} of ${formatNumber(expected)} sales`,
      ...(hints.length ? { hint: hints.join(" · ") } : {}),
    });
  } else if (imported !== null) {
    metrics.push({
      label: "Imported",
      value: countLabel(imported, "sale"),
      ...(hints.length ? { hint: hints.join(" · ") } : {}),
    });
  }

  const warnings: ShopfrontWarning[] = [];
  if (rejected > 0) {
    warnings.push({
      code: "sales-rejected",
      severity: "review",
      area: "sales",
      message: `${formatNumber(rejected)} ${rejected === 1 ? "sale was" : "sales were"} rejected by Orithos.`,
    });
  }
  if (unmatched > 0) {
    warnings.push({
      code: "sales-unmatched-lines",
      severity: "review",
      area: "sales",
      message: `${formatNumber(unmatched)} ${unmatched === 1 ? "sale line could" : "sale lines could"} not be matched to products.`,
    });
  }
  return { metrics, warnings };
}

function extractCustomers(
  payload: UnknownRecord,
  targetKey: string,
): ExtractResult {
  const stagedByStore = asRecord(payload.pos_staged_by_store);
  const staged = asRecord(stagedByStore[targetKey]);
  const source = asNumber(staged.customers) ?? asNumber(payload.customers);
  const imported = asNumber(staged.imported);
  const rejected = asNumber(staged.errors) ?? 0;
  const skipped = asNumber(staged.skipped) ?? 0;

  const metrics: ShopfrontMetric[] = [];
  if (imported !== null && source !== null) {
    metrics.push({
      label: "Imported",
      value: `${formatNumber(imported)} of ${countLabel(source, "customer")}`,
      ...(rejected > 0 ? { hint: `${countLabel(rejected, "record")} rejected` } : {}),
    });
  } else if (imported !== null) {
    metrics.push({ label: "Imported", value: countLabel(imported, "customer") });
  }

  const warnings: ShopfrontWarning[] = [];
  if (rejected > 0) {
    warnings.push({
      code: "customers-rejected",
      severity: "review",
      area: "customers",
      message: `${countLabel(rejected, "customer")} ${rejected === 1 ? "was" : "were"} rejected by Orithos.`,
    });
  } else if (skipped > 0) {
    warnings.push({
      code: "customers-skipped",
      severity: "review",
      area: "customers",
      message: `${countLabel(skipped, "customer")} ${skipped === 1 ? "was" : "were"} skipped during import.`,
    });
  }
  return { metrics, warnings };
}

function extractSettings(
  payload: UnknownRecord,
  sourceKey: string,
  targetKey: string,
): ExtractResult {
  const staged = asRecord(payload.staged);
  const stagedCounts = asRecord(staged.counts);
  const errors = asRecord(staged.errors);
  const unavailable = asRecord(staged.unavailable);
  const promote = asRecord(payload.promote);
  const byStore = asRecord(promote.by_store);
  const targetPromote = firstRecord(
    byStore[targetKey],
    byStore[sourceKey],
    promote,
  );
  const promoteCounts = asRecord(targetPromote.counts);

  const taxRates = asNumber(stagedCounts.tax_rates);
  const paymentMethods = asNumber(stagedCounts.payment_methods);
  const registers = asNumber(stagedCounts.registers);
  const parts: string[] = [];
  if (taxRates !== null) parts.push(countLabel(taxRates, "tax rate"));
  if (paymentMethods !== null) parts.push(countLabel(paymentMethods, "payment method"));
  if (registers !== null) parts.push(countLabel(registers, "register"));

  const updated: string[] = [];
  const updatedTaxRates = asNumber(promoteCounts.tax_rates_updated) ?? 0;
  const updatedPaymentMethods = asNumber(promoteCounts.payment_methods_updated) ?? 0;
  if (updatedTaxRates > 0) updated.push(`${countLabel(updatedTaxRates, "tax rate")} updated`);
  if (updatedPaymentMethods > 0) {
    updated.push(`${countLabel(updatedPaymentMethods, "payment method")} updated`);
  }

  const metrics: ShopfrontMetric[] = [];
  if (parts.length) {
    metrics.push({
      label: "Shopfront source",
      value: parts.join(" · "),
      ...(updated.length ? { hint: `${updated.join(" · ")} in the latest sync` } : {}),
    });
  } else if (updated.length) {
    metrics.push({ label: "Latest settings sync", value: updated.join(" · ") });
  }

  const warnings: ShopfrontWarning[] = [];
  if (errors.price_sets) {
    warnings.push({
      code: "shopfront-price-sets",
      severity: "limitation",
      area: "settings",
      message: "Shopfront price sets aren't available through its read API.",
    });
  }
  if (Object.keys(errors).some((key) => key !== "price_sets")) {
    warnings.push({
      code: "settings-source-errors",
      severity: "review",
      area: "settings",
      message: "Some Shopfront settings couldn't be read in the latest sync.",
    });
  }
  if (Object.keys(unavailable).length > 0) {
    warnings.push({
      code: "shopfront-read-limits",
      severity: "limitation",
      area: "settings",
      message: "Some optional Shopfront data isn't available through its read API.",
    });
  }

  const invalidTaxRates =
    (asNumber(promoteCounts.tax_rates_skipped_invalid_amount) ?? 0)
    + (asNumber(promoteCounts.tax_rates_skipped_missing_amount) ?? 0);
  if (invalidTaxRates > 0) {
    warnings.push({
      code: "tax-rates-invalid-amount",
      severity: "review",
      area: "settings",
      message: `${countLabel(invalidTaxRates, "tax rate")} ${invalidTaxRates === 1 ? "was" : "were"} skipped because the source amount is missing or invalid.`,
    });
  }
  return { metrics, warnings };
}

function extractExtras(
  payload: UnknownRecord,
  targetKey: string,
): ExtractResult {
  const counts = asRecord(payload.counts);
  const paymentsByStore = asRecord(payload.native_customer_payments_by_store);
  const paymentsImported = asNumber(paymentsByStore[targetKey]);
  const paymentsSource = asNumber(counts.customer_payments);
  const promotions = asNumber(counts.promotions);
  const errors = asRecord(payload.errors);
  const unavailable = asRecord(payload.unavailable);

  const metrics: ShopfrontMetric[] = [];
  if (paymentsImported !== null && paymentsSource !== null) {
    const rejected = Math.max(0, paymentsSource - paymentsImported);
    metrics.push({
      label: "Imported",
      value: `${formatNumber(paymentsImported)} of ${countLabel(paymentsSource, "customer payment")}`,
      ...(rejected > 0 ? { hint: `${countLabel(rejected, "record")} rejected` } : {}),
    });
  } else if (paymentsImported !== null) {
    metrics.push({ label: "Imported", value: countLabel(paymentsImported, "customer payment") });
  }
  if (promotions !== null) {
    metrics.push({ label: "Shopfront source", value: countLabel(promotions, "promotion") });
  }

  const warnings: ShopfrontWarning[] = [];
  if (errors.price_sets) {
    warnings.push({
      code: "shopfront-price-sets",
      severity: "limitation",
      area: "extras",
      message: "Shopfront price sets aren't available through its read API.",
    });
  }
  if (errors.customer_payments) {
    const rejected = paymentsImported !== null && paymentsSource !== null
      ? Math.max(0, paymentsSource - paymentsImported)
      : null;
    warnings.push({
      code: "customer-payments-rejected",
      severity: "review",
      area: "extras",
      message: rejected !== null && rejected > 0
        ? `${countLabel(rejected, "customer payment")} ${rejected === 1 ? "was" : "were"} rejected by Orithos.`
        : "A customer payment record was rejected by Orithos.",
    });
  }
  if (Object.keys(errors).some((key) => key !== "price_sets" && key !== "customer_payments")) {
    warnings.push({
      code: "extras-source-errors",
      severity: "review",
      area: "extras",
      message: "The latest promotions and payments sync reported a problem.",
    });
  }
  if (Object.keys(unavailable).length > 0) {
    warnings.push({
      code: "shopfront-read-limits",
      severity: "limitation",
      area: "extras",
      message: "Some optional Shopfront data isn't available through its read API.",
    });
  }
  return { metrics, warnings };
}

function extractSupply(
  payload: UnknownRecord,
  targetKey: string,
): ExtractResult {
  const sourceSuppliers = asNumber(payload.suppliers);
  const sourcePurchaseOrders = asNumber(payload.purchase_orders);
  const byStore = asRecord(payload.pos_native_by_store);
  const imported = asRecord(byStore[targetKey]);
  const importedSuppliers = asNumber(imported.suppliers);
  const importedPurchaseOrders = asNumber(imported.purchase_orders);
  const errors = asArray(payload.errors);
  const errorKeys = Object.keys(asRecord(payload.errors));

  const metrics: ShopfrontMetric[] = [];
  const importedParts: string[] = [];
  if (importedSuppliers !== null) importedParts.push(countLabel(importedSuppliers, "supplier"));
  if (importedPurchaseOrders !== null) {
    importedParts.push(countLabel(importedPurchaseOrders, "purchase order"));
  }
  if (importedParts.length) {
    metrics.push({ label: "Imported", value: importedParts.join(" · ") });
  } else if (sourceSuppliers !== null || sourcePurchaseOrders !== null) {
    const sourceParts: string[] = [];
    if (sourceSuppliers !== null) sourceParts.push(countLabel(sourceSuppliers, "supplier"));
    if (sourcePurchaseOrders !== null) {
      sourceParts.push(countLabel(sourcePurchaseOrders, "purchase order"));
    }
    metrics.push({ label: "Shopfront source", value: sourceParts.join(" · ") });
  }

  const warnings: ShopfrontWarning[] = errors.length > 0 || errorKeys.length > 0 ? [{
    code: "supply-chain-errors",
    severity: "review",
    area: "supply",
    message: "The latest supplier and purchase-order sync reported a problem.",
  }] : [];
  return { metrics, warnings };
}

function extractForArea(
  areaKey: ShopfrontAreaKey,
  payload: UnknownRecord,
  sourceKey: string,
  targetKey: string,
): ExtractResult {
  switch (areaKey) {
    case "sales":
      return extractSales(payload, sourceKey, targetKey);
    case "customers":
      return extractCustomers(payload, targetKey);
    case "settings":
      return extractSettings(payload, sourceKey, targetKey);
    case "extras":
      return extractExtras(payload, targetKey);
    case "supply":
      return extractSupply(payload, targetKey);
  }
}

function warningFallback(
  definition: AreaDefinition,
  state: ShopfrontAreaState,
  hasWarnings: boolean,
): ShopfrontWarning | null {
  if (hasWarnings || (state !== "warnings" && state !== "attention")) return null;
  return {
    code: `${definition.key}-sync-${state}`,
    severity: "review",
    area: definition.key,
    message: state === "attention"
      ? `The latest ${definition.label.toLowerCase()} sync didn't complete or is out of date.`
      : `The latest ${definition.label.toLowerCase()} sync completed with warnings.`,
  };
}

function buildSync(
  statusValue: unknown,
  sourceKey: string | null,
  targetKey: string,
): ShopfrontSync {
  const unavailable: ShopfrontSync = {
    state: "unavailable",
    active: null,
    lastSuccessAt: null,
    latestRunAt: null,
    areas: [],
    warnings: [],
  };
  if (!sourceKey || !statusValue || typeof statusValue !== "object" || Array.isArray(statusValue)) {
    return unavailable;
  }
  const status = asRecord(statusValue);
  const healthByStore = asRecord(status.sync_health);
  const health = asRecord(healthByStore[sourceKey]);
  const byType = asRecord(health.by_type);
  if (Object.keys(health).length === 0) return unavailable;

  const dataJobs = asArray(status.data).map(asRecord);
  const healthActive = activeJob(health.active);
  const jobsActive = dataJobs
    .filter((job) => ["queued", "running"].includes(String(job.status ?? "").toLowerCase()))
    .map(activeJob)
    .filter((job): job is ShopfrontActiveJob => job !== null);
  const active = [healthActive, ...jobsActive]
    .filter((job): job is ShopfrontActiveJob => job !== null)
    .sort((left, right) => {
      const statusRank = (job: ShopfrontActiveJob) => job.status === "running" ? 1 : 0;
      return statusRank(right) - statusRank(left) || (right.id ?? 0) - (left.id ?? 0);
    })[0] ?? null;

  const warningMap = new Map<string, ShopfrontWarning>();
  const addWarning = (warning: ShopfrontWarning) => {
    if (!warningMap.has(warning.code)) warningMap.set(warning.code, warning);
  };

  const areas: ShopfrontArea[] = AREA_DEFINITIONS.map((definition) => {
    const summary = asRecord(byType[definition.jobType]);
    const summaryActive = activeJob(summary.active);
    const state = areaStateFor(asText(summary.freshness), summaryActive);
    const terminal = asRecord(summary.latest_terminal);
    const success = asRecord(summary.latest_success);
    const job = jobRecordFor(dataJobs, summary);
    const payload = asRecord(job?.payload);
    const extracted = job ? extractForArea(definition.key, payload, sourceKey, targetKey) : {
      metrics: [],
      warnings: [],
    };
    extracted.warnings.forEach(addWarning);
    const fallback = warningFallback(definition, state, extracted.warnings.length > 0);
    if (fallback) addWarning(fallback);

    return {
      key: definition.key,
      label: definition.label,
      description: definition.description,
      state,
      metrics: extracted.metrics,
      lastSuccessAt: asText(success.finished_at),
      latestRunAt: asText(terminal.finished_at)
        ?? asText(terminal.started_at)
        ?? summaryActive?.startedAt
        ?? null,
      technical: Object.keys(terminal).length || Object.keys(success).length || Object.keys(summary).length
        ? {
          jobId: latestJobId(summary),
          jobType: definition.jobType,
          status: asText(terminal.status),
          phase: asText(terminal.phase),
          startedAt: asText(terminal.started_at),
          finishedAt: asText(terminal.finished_at),
          lastSuccessJobId: asNumber(success.id),
        }
        : null,
    };
  });

  const areaStates = areas.map((area) => area.state);
  const lastSuccessAt = latestOf(areas.map((area) => area.lastSuccessAt));
  const latestRunAt = latestOf(areas.map((area) => area.latestRunAt)) ?? active?.startedAt ?? null;

  let state: ShopfrontSyncState;
  if (active) {
    state = active.status === "queued" ? "queued" : "syncing";
  } else if (!lastSuccessAt) {
    state = "not-synced";
  } else if (areaStates.some((value) => value === "attention")) {
    state = "attention";
  } else if (areaStates.some((value) => value === "warnings" || value === "not-synced")) {
    state = "warnings";
  } else {
    state = "up-to-date";
  }

  return {
    state,
    active,
    lastSuccessAt,
    latestRunAt,
    areas,
    warnings: Array.from(warningMap.values()),
  };
}

/**
 * Build the only Shopfront payload that is allowed to leave the server for the
 * Integrations page. Raw job payloads, upstream errors, IDs and settings are
 * deliberately not forwarded.
 */
export function buildShopfrontOverview(input: ShopfrontOverviewInput): ShopfrontOverview {
  const scheduleRecord = asRecord(input.schedule);
  const schedule = input.sourceKey
    ? buildSchedule(scheduleRecord, input.sourceKey, DEFAULT_TIMEZONE)
    : null;
  const storesAvailable = asStoreList(input.stores) !== null;
  const statusAvailable = Boolean(input.status)
    && typeof input.status === "object"
    && !Array.isArray(input.status);
  const store = input.sourceKey ? storeForSource(input.stores, input.sourceKey) : null;
  const timezone = schedule?.timezone
    ?? (store ? asText(store.timezone) : null)
    ?? asText(scheduleRecord.timezone)
    ?? DEFAULT_TIMEZONE;

  const runtime = asRecord(asRecord(input.status).runtime);
  const runtimeSha = asText(runtime.runtime_sha)
    ?? asText(runtime.git_sha);

  return {
    generatedAt: input.generatedAt,
    sourceKey: input.sourceKey,
    targetKey: input.targetKey,
    sourceLabel: input.sourceKey
      ? (store ? asText(store.vendor) : null) ?? input.sourceKey
      : "",
    targetLabel: input.targetKey,
    timezone,
    connection: connectionFor(input.sourceKey, store, storesAvailable),
    schedule,
    sync: buildSync(input.status, input.sourceKey, input.targetKey),
    runtimeSha,
    diagnostics: {
      scheduleAvailable: Object.keys(scheduleRecord).length > 0,
      storesAvailable,
      statusAvailable,
    },
  };
}
