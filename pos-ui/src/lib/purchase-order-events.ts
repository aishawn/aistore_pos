export function canRecordPurchaseOrderSent(type: string, status: string): boolean {
  return type === "ORDER" && status === "OPEN";
}

/**
 * Receiving follows the order status, like Shopfront: any open, sent or partially
 * received purchase order can be received against, even when Shopfront-imported
 * lines already show the source's "received" quantities.
 */
export function canReceivePurchaseOrder(status?: string | null): boolean {
  return ["OPEN", "SENT", "PARTIALLY_RECEIVED"].includes((status ?? "").toUpperCase());
}

/** The POS API serializes the database's UTC LocalDateTime without an offset. */
export function formatPurchaseOrderSentAt(value?: string | null): string {
  if (!value) return "—";
  const normalized = value.trim().replace(" ", "T");
  if (!normalized) return "—";
  const hasTimezone = /(?:Z|[+-]\d{2}:?\d{2})$/i.test(normalized);
  const instant = new Date(hasTimezone ? normalized : `${normalized}Z`);
  if (!Number.isFinite(instant.getTime())) return value;
  return new Intl.DateTimeFormat("en-AU", {
    day: "2-digit",
    month: "2-digit",
    year: "numeric",
    hour: "2-digit",
    minute: "2-digit",
    hour12: false,
    timeZone: "Australia/Melbourne",
    timeZoneName: "short",
  }).format(instant);
}
