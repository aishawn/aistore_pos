import { api } from "./api";

/**
 * V2 AI replenishment handoff contract. The POS backend resolves platform SKU
 * and supplier ids to native POS ids; the browser only ever echoes the
 * server-computed preview digest and the fixed quantities back to the same
 * approval endpoint as V1 draft RFQs.
 */
export type HandoffState =
  | "READY"
  | "DISABLED"
  | "UNAVAILABLE"
  | "APPROVAL_REQUIRED"
  | "NOT_EXECUTABLE"
  | "NO_DRAFTABLE_LINES"
  | "NOT_FOUND";

export type HandoffLine = {
  skuId: string;
  name: string | null;
  posProductId: number | null;
  supplierId: string | null;
  posSupplierId: number | null;
  supplierName: string | null;
  suggestedUnits: number | null;
  unitCostExGst: string | null;
  orderValueExGst: string | null;
  purchaseUnit: string | null;
  unitsPerPurchaseUnit: number | null;
  leadTimeDays: number | null;
  leadTimeSource: string | null;
  leadTimeConfirmed: boolean | null;
  forecastModel: string | null;
  dataQuality: string | null;
  risk: string | null;
  policyVersion: string | null;
  issues: string[] | null;
  resolved: boolean;
};

export type HandoffPreview = {
  enabled: boolean;
  state: HandoffState | string;
  message: string | null;
  tenantId: string | null;
  storeId: string | null;
  recommendationId: string | null;
  asOf: string | null;
  readinessMode: string | null;
  executionOwner: string | null;
  requiresPosApproval: boolean | null;
  transmitted: boolean | null;
  lineCount: number | null;
  lines: HandoffLine[] | null;
  warnings: string[] | null;
  previewSha256: string | null;
};

export type HandoffSupplierGroup = {
  supplierId: number;
  supplierName: string;
  lines: HandoffLine[];
  totalUnits: number;
  totalValueExGst: number | null;
};

export type HandoffLineRequest = {
  productId: number;
  name: string;
  sku: string;
  quantity: number;
  suggestedQuantity: number;
  unitCost: number | null;
  reason: string | null;
};

export type HandoffApprovalBody = {
  supplierId: number;
  coverageDays: number;
  lines: HandoffLineRequest[];
  acknowledgeMissingLeadTime: boolean;
  origin: "AI_V2";
  recommendationId: string;
  previewSha256: string;
};

export type HandoffCreateResponse = {
  id: number;
  approvalId: number;
  purchaseOrderId: number;
  name: string | null;
  invoiceNumber: string | null;
  supplier: string | null;
  url: string | null;
  auditSaved: boolean;
  readbackVerified: boolean;
  replayed: boolean;
  warning: string | null;
  origin: string | null;
  recommendationId: string | null;
};

export const HANDOFF_WARNING_POS_MAPPING = "POS_MAPPING_UNAVAILABLE";
export const HANDOFF_WARNING_UNMAPPED_PRODUCTS = "UNMAPPED_PRODUCT_LINES";
export const HANDOFF_WARNING_UNMAPPED_SUPPLIERS = "UNMAPPED_SUPPLIER_LINES";

const MAPPING_WARNINGS = new Set([
  HANDOFF_WARNING_POS_MAPPING,
  HANDOFF_WARNING_UNMAPPED_PRODUCTS,
  HANDOFF_WARNING_UNMAPPED_SUPPLIERS,
]);

export function handoffStateLabel(state: string | null | undefined): string {
  switch (state) {
    case "READY": return "Ready to review";
    case "DISABLED": return "AI replenishment is off";
    case "UNAVAILABLE": return "AI service unavailable";
    case "APPROVAL_REQUIRED": return "Needs recommendation approval";
    case "NOT_EXECUTABLE": return "Not executable yet";
    case "NO_DRAFTABLE_LINES": return "No draftable lines";
    case "NOT_FOUND": return "Recommendation not found";
    default: return "Unknown state";
  }
}

export function handoffWarningLabel(code: string): string {
  switch (code) {
    case HANDOFF_WARNING_POS_MAPPING:
      return "Product and supplier mappings from the AI platform are unavailable. Drafting is disabled.";
    case HANDOFF_WARNING_UNMAPPED_PRODUCTS:
      return "Some recommended products are not mapped to POS products. Resolve the mappings before drafting.";
    case HANDOFF_WARNING_UNMAPPED_SUPPLIERS:
      return "Some recommended suppliers are not mapped to POS suppliers. Resolve the mappings before drafting.";
    default:
      return code;
  }
}

/** Explanation shown instead of action controls when the handoff is not READY. */
export function handoffBlockedReason(preview: Pick<HandoffPreview, "state" | "message" | "readinessMode">): string {
  const message = (preview.message ?? "").trim();
  switch (preview.state) {
    case "APPROVAL_REQUIRED":
      return "This AI recommendation has not been approved yet. Approving it only changes the recommendation status in the AI platform. It does not create, send or place a purchase order.";
    case "NOT_EXECUTABLE": {
      const base = message || "Replenishment is not in executable mode for this store.";
      const mode = preview.readinessMode ? ` Current readiness mode: ${preview.readinessMode}.` : "";
      return `${base}${mode} The recommendation stays read-only until the data gates pass.`;
    }
    case "NO_DRAFTABLE_LINES":
      return message || "This recommendation has no lines that are eligible for a draft purchase order.";
    case "NOT_FOUND":
      return message || "This recommendation is not available for the current store.";
    case "UNAVAILABLE":
      return message || "The AI replenishment preview is temporarily unavailable. No draft purchase order was created.";
    case "DISABLED":
      return message || "AI replenishment is disabled for this store.";
    default:
      return message;
  }
}

function isWholePositiveUnits(value: number | null | undefined): value is number {
  return typeof value === "number" && Number.isFinite(value) && Number.isInteger(value) && value > 0;
}

function parseMoney(value: string | null | undefined): number | null {
  if (value == null) return null;
  const parsed = Number(value);
  return Number.isFinite(parsed) ? parsed : null;
}

/** Lines that can actually become native POS purchase order lines. */
export function handoffDraftableLines(preview: Pick<HandoffPreview, "lines">): HandoffLine[] {
  return (preview.lines ?? []).filter((line) => line.resolved
    && line.posProductId != null
    && line.posSupplierId != null
    && isWholePositiveUnits(line.suggestedUnits));
}

export function handoffUnmappedLineCount(preview: Pick<HandoffPreview, "lines">): number {
  return (preview.lines ?? []).length - handoffDraftableLines(preview).length;
}

export function handoffHasMappingBlocker(preview: Pick<HandoffPreview, "warnings" | "lines">): boolean {
  const warnings = preview.warnings ?? [];
  return warnings.some((code) => MAPPING_WARNINGS.has(code)) || handoffUnmappedLineCount(preview) > 0;
}

/**
 * The server is the final gate; this is the client-side pre-flight so the UI
 * never offers a draft action that would be rejected because of stale data.
 */
export function handoffCanDraft(preview: HandoffPreview): boolean {
  if (preview.state !== "READY" || !preview.enabled) return false;
  if (preview.executionOwner !== "pos-api" || preview.requiresPosApproval !== true || preview.transmitted === true) return false;
  if (!preview.previewSha256 || !preview.recommendationId) return false;
  if (handoffHasMappingBlocker(preview)) return false;
  const lines = handoffDraftableLines(preview);
  if (lines.length === 0) return false;
  return lines.every((line) => line.suggestedUnits != null && Number.isInteger(line.suggestedUnits) && line.suggestedUnits > 0);
}

/** Groups mapped, draftable lines by native POS supplier. */
export function handoffSupplierGroups(preview: Pick<HandoffPreview, "lines">): HandoffSupplierGroup[] {
  const grouped = new Map<number, HandoffLine[]>();
  for (const line of handoffDraftableLines(preview)) {
    const supplierId = line.posSupplierId as number;
    const current = grouped.get(supplierId);
    if (current) current.push(line);
    else grouped.set(supplierId, [line]);
  }
  return [...grouped.entries()]
    .map(([supplierId, lines]) => {
      const values = lines.map((line) => parseMoney(line.orderValueExGst));
      const totalUnits = lines.reduce((sum, line) => sum + (line.suggestedUnits ?? 0), 0);
      const hasValue = values.some((value) => value != null);
      return {
        supplierId,
        supplierName: lines.find((line) => line.supplierName)?.supplierName ?? `Supplier ${supplierId}`,
        lines: [...lines].sort((a, b) => (b.orderValueExGst ? Number(b.orderValueExGst) : 0) - (a.orderValueExGst ? Number(a.orderValueExGst) : 0)),
        totalUnits,
        totalValueExGst: hasValue ? values.reduce<number>((sum, value) => sum + (value ?? 0), 0) : null,
      };
    })
    .sort((a, b) => a.supplierName.localeCompare(b.supplierName));
}

/**
 * Builds the server payload for a manually reviewed V2 handoff. Quantities are
 * fixed to the handoff's suggested units; the operator can only include or
 * exclude whole lines. This does not trust any operator-edited quantity.
 */
export function buildHandoffApprovalBody(
  preview: HandoffPreview,
  supplierId: number,
  selectedProductIds: number[],
  requestId: string,
): HandoffApprovalBody {
  if (!requestId.trim()) throw new Error("A request id is required to create a draft RFQ.");
  if (preview.state !== "READY") throw new Error("Only a READY AI handoff can be drafted.");
  if (preview.executionOwner !== "pos-api" || preview.requiresPosApproval !== true || preview.transmitted === true) {
    throw new Error("This AI handoff cannot be drafted in POS.");
  }
  if (!preview.recommendationId) throw new Error("The AI recommendation id is missing.");
  if (!preview.previewSha256) throw new Error("Refresh the AI preview before creating a draft RFQ.");
  if (handoffHasMappingBlocker(preview)) {
    throw new Error("Some recommended products or suppliers are not mapped to this store. Resolve the mappings before creating a draft RFQ.");
  }
  const groups = handoffSupplierGroups(preview);
  const group = groups.find((candidate) => candidate.supplierId === supplierId);
  if (!group) throw new Error("Choose a supplier from the AI recommendation.");
  const requested = new Set(selectedProductIds);
  const known = new Set(group.lines.map((line) => line.posProductId as number));
  if ([...requested].some((id) => !known.has(id))) {
    throw new Error("Every selected line in a draft RFQ must belong to the chosen supplier.");
  }
  const selected = group.lines.filter((line) => requested.has(line.posProductId as number));
  if (selected.length === 0) throw new Error("Select at least one line for this draft RFQ.");
  const lines: HandoffLineRequest[] = selected.map((line) => {
    if (!isWholePositiveUnits(line.suggestedUnits)) {
      throw new Error(`Suggested units for ${line.name ?? line.skuId} must be a positive whole number.`);
    }
    return {
      productId: line.posProductId as number,
      name: (line.name ?? line.skuId).slice(0, 100),
      sku: line.skuId,
      quantity: line.suggestedUnits,
      suggestedQuantity: line.suggestedUnits,
      unitCost: parseMoney(line.unitCostExGst),
      reason: null,
    };
  });
  return {
    supplierId,
    coverageDays: 21,
    lines,
    acknowledgeMissingLeadTime: false,
    origin: "AI_V2",
    recommendationId: preview.recommendationId,
    previewSha256: preview.previewSha256,
  };
}

export function newHandoffRequestId(): string {
  const cryptoApi = globalThis.crypto as Crypto | undefined;
  if (cryptoApi && typeof cryptoApi.randomUUID === "function") return cryptoApi.randomUUID();
  return `ai-v2-draft-${Date.now()}-${Math.random().toString(36).slice(2, 12)}`;
}

export function formatHandoffMoney(value: string | number | null | undefined): string {
  const amount = typeof value === "number" ? value : parseMoney(value);
  if (amount == null) return "—";
  return new Intl.NumberFormat("en-AU", { style: "currency", currency: "AUD" }).format(amount);
}

export function formatHandoffDate(value: string | null | undefined): string {
  if (!value) return "—";
  const date = new Date(value);
  if (!Number.isFinite(date.getTime())) return value;
  return new Intl.DateTimeFormat("en-AU", { dateStyle: "medium", timeStyle: "short" }).format(date);
}

/** Read-only POS preview. The backend resolves native ids and never writes stock. */
export function fetchReplenishmentHandoff(recommendationId: string): Promise<HandoffPreview> {
  return api.get<HandoffPreview>(`/api/ai/retail/replenishment/handoff/${encodeURIComponent(recommendationId)}`);
}

/**
 * Explicit operator approval of the pending platform recommendation. This only
 * changes the recommendation status and returns the fresh handoff preview; it
 * never creates a purchase order.
 */
export function approveReplenishmentRecommendation(recommendationId: string): Promise<HandoffPreview> {
  return api.post<HandoffPreview>(`/api/ai/retail/replenishment/handoff/${encodeURIComponent(recommendationId)}/approve`);
}

/** Creates a native OPEN draft RFQ from a READY handoff. Never sends it. */
export function createReplenishmentHandoffDraft(input: {
  body: HandoffApprovalBody;
  requestId: string;
}): Promise<HandoffCreateResponse> {
  return api.post<HandoffCreateResponse>("/api/replenishment/approvals", input.body, {
    headers: { "Idempotency-Key": input.requestId },
  });
}
