import { api } from "./api";

/**
 * Read-only V2 lead-time backlog exposed through the POS backend. It lists
 * supplier product terms that have no operator-confirmed lead time, so staff
 * can fill them in on the existing supplier edit page.
 */
export type LeadTimeBacklogSummary = {
  supplierCount: number;
  unresolvedSupplierCount: number;
  supplierStatusCounts: Record<string, number>;
  productTerms: number;
  confirmedProductTerms: number;
  unconfirmedProductTerms: number;
  missingLeadTimeProductTerms: number;
  recentlySoldProductTerms: number;
  recentlySoldUnresolvedProductTerms: number;
};

export type LeadTimeBacklogSupplier = {
  supplierId: string;
  supplierName: string | null;
  posSupplierId: number | null;
  mapped: boolean;
  status: string;
  productTerms: number;
  confirmedProductTerms: number;
  unconfirmedProductTerms: number;
  missingLeadTimeProductTerms: number;
  unresolvedProductTerms: number;
  recentlySoldProductTerms: number;
  recentlySoldUnresolvedProductTerms: number;
  leadTimeSources: Record<string, number>;
  rawLeadTimeDays: number[];
  sampleUnresolvedSkus: string[];
};

export type LeadTimeBacklog = {
  enabled: boolean;
  state: string;
  message: string | null;
  tenantId: string | null;
  storeId: string | null;
  generatedAt: string | null;
  summary: LeadTimeBacklogSummary | null;
  suppliers: LeadTimeBacklogSupplier[] | null;
  limit: number | null;
  suppliersTruncated: boolean;
  warnings: string[] | null;
};

export function fetchLeadTimeBacklog(limit = 50): Promise<LeadTimeBacklog> {
  return api.get<LeadTimeBacklog>("/api/replenishment/lead-time-backlog", { limit });
}

export function backlogNeedsAction(backlog: LeadTimeBacklog): boolean {
  return backlog.state === "READY"
    && (backlog.summary?.unresolvedSupplierCount ?? 0) > 0;
}

export function unresolvedLeadTimeSuppliers(backlog: LeadTimeBacklog): LeadTimeBacklogSupplier[] {
  return (backlog.suppliers ?? []).filter((supplier) => supplier.unresolvedProductTerms > 0);
}

export function leadTimeSupplierEditHref(supplier: LeadTimeBacklogSupplier): string | null {
  if (!supplier.mapped || supplier.posSupplierId == null || supplier.posSupplierId <= 0) return null;
  return `/suppliers/${supplier.posSupplierId}/edit`;
}
