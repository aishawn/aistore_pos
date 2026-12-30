import { api } from "./api";
import type { ReplenishmentAuditEntry } from "./replenishment-audit";

/** Server-side shape returned by GET /api/replenishment/approvals. */
type ApprovalLine = {
  productId: number;
  name: string;
  sku: string;
  suggestedQuantity: number;
  orderedQuantity: number;
  unitCost?: number | null;
  reason: string;
};

type ApprovalView = {
  id: number;
  purchaseOrderId: number;
  invoiceNumber: string;
  supplierId: number;
  supplierName: string | null;
  lineCount: number;
  totalUnits: number;
  approvedByName: string | null;
  createdAt: string;
  coverageDays: number;
  forecastVersion: string | null;
  method: string | null;
  planGeneratedAt: string | null;
  lines: ApprovalLine[];
  leadTimeAcknowledgment?: {
    acknowledged: boolean;
    lineCount: number;
    units: number;
    policy: string | null;
    acknowledgedAt: string | null;
  } | null;
};

/** Adapt the persisted server approval to the existing presentation shape. */
export function approvalToAuditEntry(view: ApprovalView): ReplenishmentAuditEntry {
  return {
    id: String(view.id),
    createdAt: view.createdAt,
    company: "",
    coverageDays: view.coverageDays,
    method: view.method ?? "",
    supplierId: view.supplierId,
    supplierName: view.supplierName ?? "Supplier",
    rfqName: view.invoiceNumber,
    rfqUrl: `/orders/${view.purchaseOrderId}/view`,
    leadTimeAcknowledgment: view.leadTimeAcknowledgment
      ? {
          acknowledged: Boolean(view.leadTimeAcknowledgment.acknowledged),
          lineCount: Number(view.leadTimeAcknowledgment.lineCount),
          units: Number(view.leadTimeAcknowledgment.units),
          policy: view.leadTimeAcknowledgment.policy ?? null,
          acknowledgedAt: view.leadTimeAcknowledgment.acknowledgedAt ?? null,
        }
      : null,
    lines: view.lines.map((line) => ({
      productId: line.productId,
      name: line.name,
      suggestedQuantity: Number(line.suggestedQuantity),
      orderedQuantity: Number(line.orderedQuantity),
      reason: line.reason,
    })),
  };
}

export async function fetchReplenishmentApprovals(limit = 8): Promise<ReplenishmentAuditEntry[]> {
  const rows = await api.get<ApprovalView[]>(`/api/replenishment/approvals?limit=${limit}`);
  return (rows ?? []).map(approvalToAuditEntry);
}
