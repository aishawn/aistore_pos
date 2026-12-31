import { api, type Page } from "./api";
import type { ProductCatalogueFilters } from "./odoo-api";
import { buildStoreProductsCsv, type StoreProductExportRow } from "./product-export-csv";

export { buildStoreProductsCsv } from "./product-export-csv";

// Keep the export query in step with the Products list query built in
// `searchOdooRecords`. `options === undefined` keeps the legacy stock-list
// behaviour (every ACTIVE product, no filters).
export type StoreProductsCsvOptions = {
  query?: string;
  catalogueOnly?: boolean;
  productFilters?: ProductCatalogueFilters;
  sortDirection?: "asc" | "desc";
};

export async function exportStoreProductsCsv(options?: StoreProductsCsvOptions): Promise<void> {
  const rows: StoreProductExportRow[] = [];
  const filters = options?.productFilters ?? {};
  const pageSize = 200;
  let pageNumber = 1;
  for (;;) {
    const params: Record<string, string | number | boolean | undefined> = { page: pageNumber, size: pageSize };
    if (options) {
      if (options.query?.trim()) params.name = options.query.trim();
      if (options.catalogueOnly) params.catalogueOnly = true;
      params.sortBy = "name";
      params.sortDirection = options.sortDirection === "desc" ? "desc" : "asc";
      if (filters.statuses) params.statuses = filters.statuses;
      if (filters.brandIds) params.brandIds = filters.brandIds;
      else if (filters.brandId != null) params.brandId = filters.brandId;
      if (filters.categoryIds) params.categoryIds = filters.categoryIds;
      if (filters.familyIds) params.familyIds = filters.familyIds;
      else if (filters.familyId != null) params.familyId = filters.familyId;
      if (filters.tagIds) params.tagIds = filters.tagIds;
      else if (filters.tagId != null) params.tagId = filters.tagId;
      if (filters.supplierIds) params.supplierIds = filters.supplierIds;
      else if (filters.supplierId != null) params.supplierId = filters.supplierId;
      if (filters.types) params.types = filters.types;
      else if (filters.type) params.type = filters.type;
      if (filters.taxRateIds) params.taxRateIds = filters.taxRateIds;
      else if (filters.taxRateId != null) params.taxRateId = filters.taxRateId;
      if (filters.costTaxRateIds) params.costTaxRateIds = filters.costTaxRateIds;
      else if (filters.costTaxRateId != null) params.costTaxRateId = filters.costTaxRateId;
      if (filters.viiGiftCard != null) params.viiGiftCard = filters.viiGiftCard;
    } else {
      params.status = "ACTIVE";
    }
    const page = await api.get<Page<StoreProductExportRow>>("/api/products", params);
    rows.push(...page.items);
    if (!page.items.length || pageNumber * pageSize >= page.total) break;
    pageNumber += 1;
    if (pageNumber > 100) break;
  }

  const blob = new Blob([buildStoreProductsCsv(rows)], { type: "text/csv;charset=utf-8" });
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement("a");
  anchor.href = url;
  anchor.download = "orithos-products.csv";
  anchor.click();
  URL.revokeObjectURL(url);
}
