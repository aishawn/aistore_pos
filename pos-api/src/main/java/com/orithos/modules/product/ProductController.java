package com.orithos.modules.product;

import com.orithos.common.ApiResult;
import com.orithos.common.AustraliaTime;
import com.orithos.common.BusinessException;
import com.orithos.common.PageResult;
import com.orithos.common.PriceQuantityUtils;
import com.orithos.modules.ai.pricing.PriceSuggestionService;
import com.orithos.modules.ai.pricing.PriceSuggestionPolicy;
import com.orithos.modules.ai.pricing.PriceSuggestionView;
import com.orithos.modules.product.mapper.ProductCompetitionPriceMapper;
import com.orithos.modules.product.mapper.ProductMapper;
import com.orithos.posapi.PosApiWebhookService;
import com.orithos.security.CurrentUser;
import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springdoc.core.annotations.ParameterObject;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/products")
public class ProductController {

    private final ProductMapper mapper;
    private final ProductService productService;
    private final ProductCompetitionPriceMapper competitionPriceMapper;
    private final ProductImportService importService;
    private final ProductActivityService activityService;
    private final ProductCostLedger costLedger;
    private final PosApiWebhookService webhooks;
    private final PriceSuggestionService priceSuggestions;

    public ProductController(ProductMapper mapper,
                             ProductService productService,
                             ProductCompetitionPriceMapper competitionPriceMapper,
                             ProductImportService importService,
                             ProductActivityService activityService,
                             ProductCostLedger costLedger,
                             PosApiWebhookService webhooks,
                             PriceSuggestionService priceSuggestions) {
        this.mapper = mapper;
        this.productService = productService;
        this.competitionPriceMapper = competitionPriceMapper;
        this.importService = importService;
        this.activityService = activityService;
        this.costLedger = costLedger;
        this.webhooks = webhooks;
        this.priceSuggestions = priceSuggestions;
    }

    @GetMapping
    public ApiResult<PageResult<Product>> list(@ParameterObject ProductQuery q) {
        Long vendorId = CurrentUser.vendorId();
        Long outletId = CurrentUser.outletId();
        if (vendorId == null || outletId == null) {
            throw new BusinessException(40100, "Authenticated vendor and outlet are required.");
        }
        q.setVendorId(vendorId);
        q.setOutletId(outletId);
        q.normalize();
        q.setCatalogueConfirmedOnly(Boolean.TRUE.equals(q.getCatalogueOnly())
                && mapper.outletHasConfirmedCatalogue(vendorId, outletId));
        var items = mapper.page(q);
        attachPrices(items, outletId);
        attachWeeklyRevenue(items, outletId);
        return ApiResult.ok(PageResult.of(items, mapper.count(q), q.getPage(), q.getSize()));
    }

    /** Price tiers for the whole page so the catalogue can show Shopfront-style multi-buy prices. */
    private void attachPrices(List<Product> items, Long outletId) {
        if (items == null || items.isEmpty()) {
            return;
        }
        List<Long> productIds = items.stream()
                .map(Product::getId)
                .filter(id -> id != null)
                .toList();
        if (productIds.isEmpty()) {
            return;
        }
        Map<Long, List<ProductPrice>> pricesByProduct = mapper.findPricesForOutletIds(productIds, outletId)
                .stream()
                .collect(Collectors.groupingBy(ProductPrice::getProductId));
        for (Product item : items) {
            if (item.getId() != null) {
                item.setPrices(pricesByProduct.getOrDefault(item.getId(), List.of()));
            }
        }
    }

    private void attachWeeklyRevenue(List<Product> items, Long outletId) {
        if (items == null || items.isEmpty()) {
            return;
        }
        List<Long> productIds = items.stream()
                .map(Product::getId)
                .filter(id -> id != null)
                .toList();
        if (productIds.isEmpty()) {
            return;
        }
        Map<Long, List<BigDecimal>> seriesByProduct = activityService.weeklyRevenue6m(productIds, outletId);
        for (Product item : items) {
            if (item.getId() == null) {
                continue;
            }
            List<BigDecimal> series = seriesByProduct.get(item.getId());
            if (series != null) {
                item.setWeeklyRevenue6m(series);
            }
        }
    }

    private void attachPerformance(List<Product> items) {
        if (items == null || items.isEmpty()) {
            return;
        }
        List<Long> productIds = items.stream()
                .map(Product::getId)
                .filter(id -> id != null)
                .toList();
        if (productIds.isEmpty()) {
            return;
        }
        Map<Long, List<BigDecimal>> seriesByProduct = activityService.performance30d(productIds);
        for (Product item : items) {
            if (item.getId() == null) {
                continue;
            }
            List<BigDecimal> series = seriesByProduct.get(item.getId());
            if (series != null) {
                item.setPerformance30d(series);
            }
        }
    }

    /**
     * Read-only price-review candidates: active products ordered by the units sold in
     * the last 28 business dates (highest first), with the daily series and barcodes
     * attached. Suggestion maths stays in the client so this remains a list endpoint.
     */
    @GetMapping("/price-review")
    public ApiResult<PageResult<Product>> priceReview(
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "40") int limit,
            @RequestParam(required = false) String q) {
        Long vendorId = CurrentUser.vendorId();
        Long outletId = CurrentUser.outletId();
        if (vendorId == null || outletId == null) {
            throw new BusinessException(40100, "Authenticated vendor and outlet are required.");
        }
        int size = Math.max(1, Math.min(limit, 100));
        int safeOffset = Math.max(0, offset);
        ProductQuery query = new ProductQuery();
        query.setVendorId(vendorId);
        query.setOutletId(outletId);
        query.setStatus("ACTIVE");
        query.setName(q);
        query.setPage(safeOffset / size + 1);
        query.setSize(size);
        query.setOffsetOverride(safeOffset);
        query.normalize();

        // 28 business dates ending today, exclusive upper bound, matching the client's
        // slice of the 30-day performance series.
        LocalDate salesToExclusive = AustraliaTime.today().plusDays(1);
        LocalDate salesFrom = salesToExclusive.minusDays(28);

        List<Product> items = mapper.pageBySoldUnits(query, salesFrom, salesToExclusive);
        attachPerformance(items);
        attachBarcodes(items);
        return ApiResult.ok(PageResult.of(items, mapper.count(query), query.getPage(), query.getSize()));
    }

    private void attachBarcodes(List<Product> items) {
        if (items == null || items.isEmpty()) {
            return;
        }
        List<Long> productIds = items.stream()
                .map(Product::getId)
                .filter(Objects::nonNull)
                .toList();
        if (productIds.isEmpty()) {
            return;
        }
        Map<Long, List<ProductBarcode>> barcodesByProduct = new HashMap<>();
        for (ProductBarcodeRow row : mapper.findBarcodesByProductIds(productIds)) {
            ProductBarcode barcode = new ProductBarcode();
            barcode.setId(row.getId());
            barcode.setCode(row.getCode());
            barcodesByProduct.computeIfAbsent(row.getProductId(), ignored -> new ArrayList<>()).add(barcode);
        }
        for (Product item : items) {
            item.setBarcodes(barcodesByProduct.getOrDefault(item.getId(), List.of()));
        }
    }

    /** Full-catalog Inventory On Hand footer totals for the current product filters. */
    @GetMapping("/on-hand-summary")
    public ApiResult<ProductOnHandSummary> onHandSummary(@ParameterObject ProductQuery q) {
        Long vendorId = CurrentUser.vendorId();
        Long outletId = CurrentUser.outletId();
        if (vendorId == null || outletId == null) {
            throw new BusinessException(40100, "Authenticated vendor and outlet are required.");
        }
        q.setVendorId(vendorId);
        q.setOutletId(outletId);
        q.normalize();
        ProductOnHandSummary summary = mapper.onHandSummary(q);
        return ApiResult.ok(summary != null ? summary : new ProductOnHandSummary());
    }

    /**
     * Facets for Products filters: only values that appear on at least one non-deleted product
     * in the caller's outlet (so soft-deleted categories like "Beer Local" still show when
     * products reference them).
     */
    @GetMapping("/filter-options")
    public ApiResult<ProductFilterOptions> filterOptions(
            @RequestParam(required = false, defaultValue = "false") boolean catalogueOnly) {
        Long vendorId = CurrentUser.vendorId();
        Long outletId = CurrentUser.outletId();
        if (vendorId == null || outletId == null) {
            throw new BusinessException(40100, "Authenticated vendor and outlet are required.");
        }
        boolean restrictToConfirmed = mapper.outletHasConfirmedCatalogue(vendorId, outletId);
        ProductFilterOptions options = new ProductFilterOptions();
        options.setBrands(mapper.listBrandFilterOptions(vendorId, outletId, restrictToConfirmed));
        options.setCategories(mapper.listCategoryFilterOptions(vendorId, outletId, restrictToConfirmed));
        options.setFamilies(mapper.listFamilyFilterOptions(vendorId, outletId, restrictToConfirmed));
        options.setTags(mapper.listTagFilterOptions(vendorId, outletId, restrictToConfirmed));
        options.setSuppliers(mapper.listSupplierFilterOptions(vendorId, outletId, restrictToConfirmed));
        options.setTypes(mapper.listTypeFilterOptions(vendorId, outletId, restrictToConfirmed));
        options.setTaxRates(mapper.listTaxRateFilterOptions(vendorId, outletId, restrictToConfirmed));
        options.setCostTaxRates(mapper.listCostTaxRateFilterOptions(vendorId, outletId, restrictToConfirmed));
        return ApiResult.ok(options);
    }

    @GetMapping("/import-template")
    public ResponseEntity<byte[]> importTemplate() throws IOException {
        byte[] xlsx = importService.importTemplateXlsx();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"products-import-template.xlsx\"")
                .contentType(MediaType.parseMediaType(
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(xlsx);
    }

    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResult<ProductImportResult> importCsv(@RequestParam("file") MultipartFile file)
            throws IOException {
        return ApiResult.ok(importService.importCsv(file));
    }

    @GetMapping("/barcodes/check")
    public ApiResult<ProductService.BarcodeAvailability> checkBarcode(
            @RequestParam String code,
            @RequestParam(required = false) Long excludeProductId) {
        if (excludeProductId != null) {
            requireProductForOutlet(excludeProductId);
        }
        return ApiResult.ok(productService.checkBarcodeAvailability(code, excludeProductId));
    }

    /** Where the current unit cost came from: received purchase lines or the catalogue. */
    @GetMapping("/{id}/cost")
    public ApiResult<Map<String, Object>> cost(@PathVariable Long id) {
        Long vendorId = requireVendorId();
        requireProductForOutlet(id);
        Map<String, Object> provenance = costLedger.provenance(vendorId, id);
        if (provenance == null) {
            throw new BusinessException(40410, "Product not found.");
        }
        return ApiResult.ok(provenance);
    }

    @GetMapping("/{id}/activity-chart")    public ApiResult<ProductActivityService.Chart> activityChart(@PathVariable Long id) {
        requireProductForOutlet(id);
        return ApiResult.ok(activityService.chart(id));
    }

    @GetMapping("/{id}/sales")
    public ApiResult<List<ProductActivityMapper.SaleLine>> productSales(@PathVariable Long id) {
        requireProductForOutlet(id);
        return ApiResult.ok(activityService.sales(id));
    }

    @GetMapping("/{id}/purchases")
    public ApiResult<List<ProductActivityMapper.OrderLine>> productPurchases(@PathVariable Long id) {
        requireProductForOutlet(id);
        return ApiResult.ok(activityService.purchases(id));
    }

    @GetMapping("/{id}/transfers")
    public ApiResult<List<ProductActivityMapper.OrderLine>> productTransfers(@PathVariable Long id) {
        requireProductForOutlet(id);
        return ApiResult.ok(activityService.transfers(id));
    }

    @GetMapping("/{id}/inventory-log")
    public ApiResult<List<ProductActivityService.InventoryEvent>> inventoryLog(@PathVariable Long id) {
        requireProductForOutlet(id);
        return ApiResult.ok(activityService.inventoryLog(id));
    }

    @GetMapping("/{id}/revisions")
    public ApiResult<PageResult<ProductRevision>> revisions(@PathVariable Long id,
                                                            @RequestParam(defaultValue = "1") int page,
                                                            @RequestParam(defaultValue = "50") int size) {
        requireProductForOutlet(id);
        var items = productService.getRevisions(id, page, size);
        return ApiResult.ok(PageResult.of(items, productService.getRevisionCount(id), page, size));
    }

    @GetMapping("/{id}")
    public ApiResult<Product> get(@PathVariable Long id) {
        Product product = mapper.findByIdAndOutlet(id, requireVendorId(), requireOutletId());
        if (product != null) {
            enrichProduct(id, product);
        }
        return ApiResult.ok(product);
    }

    private void enrichProduct(Long id, Product product) {
        product.setTagIds(mapper.findTagIdsByProductId(id));
        product.setSupplierIds(mapper.findSupplierIdsByProductId(id));
        product.setBarcodes(mapper.findBarcodesByProductId(id));
        product.setStockQuantity(mapper.sumInventoryByProductIdForOutlet(
                id, CurrentUser.vendorId(), requireOutletId()));
        product.setPrices(mapper.findPricesForOutlet(id, requireOutletId()));
        if (product.getFamilyId() != null) {
            product.setFamilyMemberNames(mapper.findFamilyMemberNames(product.getFamilyId(), id));
        }
        // Names and core supplier are derived from the stored ids so the product
        // detail view does not have to resolve every lookup client-side.
        product.setCategoryName(mapper.findCategoryName(product.getCategoryId()));
        product.setBrandName(mapper.findBrandName(product.getBrandId()));
        product.setFamilyName(mapper.findFamilyName(product.getFamilyId()));
        product.setTaxRateName(mapper.findTaxRateName(product.getTaxRateId()));
        Long coreSupplierId = product.getSupplierIds() != null && !product.getSupplierIds().isEmpty()
                ? product.getSupplierIds().get(0) : null;
        product.setCoreSupplierId(coreSupplierId);
        product.setCoreSupplierName(coreSupplierId == null ? null : mapper.findSupplierName(coreSupplierId));
    }

    @PostMapping
    public ApiResult<Product> create(@RequestBody Product p) {
        Product created = productService.create(p);
        publishProductEvent("product.created", created);
        return ApiResult.ok(created);
    }

    @PutMapping("/{id}")
    @Transactional
    public ApiResult<Product> update(@PathVariable Long id, @RequestBody Product p) {
        p.setId(id);
        Product saved = productService.update(p);
        enrichProduct(id, saved);
        publishProductEvent("product.updated", saved);
        return ApiResult.ok(saved);
    }

    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        productService.delete(id);
        publishProductDeleted(id);
        return ApiResult.ok();
    }

    private void publishProductEvent(String event, Product product) {
        Long vendorId = CurrentUser.vendorId();
        if (vendorId == null || product == null || product.getId() == null) return;
        publishWebhook(vendorId, event, product);
    }

    private void publishProductDeleted(Long id) {
        Long vendorId = CurrentUser.vendorId();
        if (vendorId == null || id == null) return;
        Map<String, Object> payload = new HashMap<>();
        payload.put("id", id);
        webhooks.publish(vendorId, "product.deleted", payload);
    }

    private void publishWebhook(Long vendorId, String event, Product product) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("id", product.getId());
        payload.put("name", product.getName());
        payload.put("status", product.getStatus());
        webhooks.publish(vendorId, event, payload);
    }

    @PostMapping("/bulk-delete")
    @Transactional
    public ApiResult<Void> bulkDelete(@RequestBody List<Long> ids) {
        if (ids != null) {
            for (Long id : ids) {
                if (id != null) requireProductForOutlet(id);
            }
        }
        productService.bulkDelete(ids);
        return ApiResult.ok();
    }

    /**
     * Merge the given source products INTO {id}: reassign transactional history
     * (sale items, order lines, stocktake counts, barcodes, future prices/costs) to
     * the target, then soft-delete the sources. Config junction rows (inventory, cost,
     * price, tags, suppliers) stay with the soft-deleted source and are filtered out by
     * the deleted_at guards on normal reads.
     */
    @PutMapping("/{id}/merge")
    @Transactional
    public ApiResult<Void> merge(@PathVariable Long id, @RequestBody MergeRequest body) {
        requireProductForOutlet(id);
        if (body != null && body.sourceIds() != null) {
            for (Long src : body.sourceIds()) {
                if (src == null || src.equals(id)) continue;
                requireProductForOutlet(src);
                mapper.reassignSaleItem(id, src);
                mapper.reassignOrderProduct(id, src);
                mapper.reassignStocktakeProduct(id, src);
                mapper.reassignBarcode(id, src);
                mapper.reassignFuturePrice(id, src);
                mapper.reassignFutureCost(id, src);
                mapper.softDelete(src);
            }
        }
        return ApiResult.ok();
    }

    public record MergeRequest(
            @Schema(description = "Product identifiers to merge.")
            List<Long> sourceIds) {}

    // ---- inventory adjustment ----
    @PostMapping("/{id}/adjust-inventory")
    public ApiResult<Void> adjustInventory(@PathVariable Long id, @RequestBody AdjustInventoryRequest body) {
        Long vendorId = requireVendorId();
        Long outletId = requireOutletId();
        requireProductForOutlet(id);
        if (body == null || body.outletId() == null || body.quantity() == null) {
            throw new BusinessException("Outlet and inventory quantity are required.");
        }
        if (!outletId.equals(body.outletId())) {
            throw new BusinessException(40400, "Product or outlet is not available to this outlet.");
        }
        if (mapper.adjustInventoryForVendor(id, vendorId, body.outletId(), body.quantity()) == 0) {
            throw new BusinessException("Product or outlet is not available to this vendor.");
        }
        Map<String, Object> extra = new HashMap<>();
        extra.put("outletId", body.outletId());
        extra.put("delta", body.quantity());
        publishInventoryEvent(vendorId, id, "inventory.adjusted",
                mapper.findInventoryByProductIdForOutlet(id, vendorId, outletId), extra);
        return ApiResult.ok();
    }

    public record AdjustInventoryRequest(Long outletId, BigDecimal quantity) {}

    // ---- inventory ----
    @GetMapping("/{id}/inventory")
    public ApiResult<List<ProductInventory>> listInventory(@PathVariable Long id) {
        Long vendorId = requireVendorId();
        Long outletId = requireOutletId();
        requireProductForOutlet(id);
        return ApiResult.ok(mapper.findInventoryByProductIdForOutlet(id, vendorId, outletId));
    }

    @PutMapping("/{id}/inventory")
    @Transactional
    public ApiResult<List<ProductInventory>> setInventory(@PathVariable Long id,
                                                          @RequestBody SetInventoryRequest body) {
        Long vendorId = requireVendorId();
        Long outletId = requireOutletId();
        requireProductForOutlet(id);
        if (body != null && body.rows() != null) {
            for (InventoryRow row : body.rows()) {
                if (row.outletId() == null) continue;
                if (!outletId.equals(row.outletId())) {
                    throw new BusinessException(40400, "Product or outlet is not available to this outlet.");
                }
                ProductInventory inv = new ProductInventory();
                inv.setOutletId(row.outletId());
                inv.setQuantity(row.quantity() != null ? row.quantity() : BigDecimal.ZERO);
                inv.setReorderLevel(row.reorderLevel());
                inv.setReorderAmount(row.reorderAmount());
                inv.setReorderLimit(row.reorderLimit());
                inv.setMaxQuantity(row.maxQuantity());
                inv.setReorderRounding(row.reorderRounding() != null ? row.reorderRounding() : "NONE");
                if (mapper.upsertInventoryForVendor(id, vendorId, inv) == 0) {
                    throw new BusinessException("Product or outlet is not available to this vendor.");
                }
            }
        }
        List<ProductInventory> inventory = mapper.findInventoryByProductIdForOutlet(id, vendorId, outletId);
        publishInventoryEvent(vendorId, id, "inventory.replaced", inventory, null);
        return ApiResult.ok(inventory);
    }

    private void publishInventoryEvent(Long vendorId, Long productId, String event,
                                       List<ProductInventory> inventory,
                                       Map<String, Object> extra) {
        if (vendorId == null || productId == null) return;
        Map<String, Object> payload = new HashMap<>();
        payload.put("productId", productId);
        payload.put("inventory", inventory == null ? List.of() : inventory);
        if (extra != null) payload.putAll(extra);
        webhooks.publish(vendorId, event, payload);
    }

    private Long requireVendorId() {
        Long vendorId = CurrentUser.vendorId();
        if (vendorId == null) {
            throw new BusinessException(40100, "Authenticated vendor is required.");
        }
        return vendorId;
    }

    private Long requireOutletId() {
        Long outletId = CurrentUser.outletId();
        if (outletId == null) {
            throw new BusinessException(40100, "Authenticated outlet is required.");
        }
        return outletId;
    }

    private Product requireProductForOutlet(Long id) {
        Product product = mapper.findByIdAndOutlet(id, requireVendorId(), requireOutletId());
        if (product == null) {
            throw new BusinessException(40400, "Product not found.");
        }
        return product;
    }

    public record InventoryRow(
            @Schema(description = "Outlet identifier.", example = "1")
            Long outletId,
            @Schema(description = "On-hand quantity.", example = "24")
            BigDecimal quantity,
            @Schema(description = "Reorder level.", example = "6")
            BigDecimal reorderLevel,
            @Schema(description = "Reorder amount.", example = "12")
            BigDecimal reorderAmount,
            @Schema(description = "Reorder limit.", example = "48")
            BigDecimal reorderLimit,
            @Schema(description = "Maximum stock quantity.", example = "96")
            BigDecimal maxQuantity,
            @Schema(description = "Reorder rounding rule.", example = "CASE")
            String reorderRounding) {}

    public record SetInventoryRequest(
            @Schema(description = "Inventory rows to set.")
            List<InventoryRow> rows) {}

    // ---- barcodes ----
    @PostMapping("/{id}/barcodes")
    public ApiResult<Void> associateBarcode(@PathVariable Long id, @RequestBody BarcodeRequest body) {
        requireProductForOutlet(id);
        productService.associateBarcode(id, body.barcode());
        return ApiResult.ok();
    }

    @DeleteMapping("/{id}/barcodes")
    public ApiResult<Void> deleteBarcodes(@PathVariable Long id, @RequestBody List<Long> barcodeIds) {
        requireProductForOutlet(id);
        if (barcodeIds != null) {
            for (Long barcodeId : barcodeIds) {
                if (barcodeId != null) mapper.deleteBarcodeForProduct(id, barcodeId);
            }
        }
        return ApiResult.ok();
    }

    public record BarcodeRequest(
            @Schema(description = "Barcode value.")
            String barcode) {}

    // ---- tags ----
    @PostMapping("/{id}/tags")
    public ApiResult<Void> associateTag(@PathVariable Long id, @RequestBody TagRequest body) {
        requireProductForOutlet(id);
        if (body == null || mapper.insertTag(id, body.tagId()) == 0) {
            throw new BusinessException(40400, "Tag not found.");
        }
        return ApiResult.ok();
    }

    /** Replace the full set of tags associated with this product. */
    @PutMapping("/{id}/tags")
    @Transactional
    public ApiResult<Void> setTags(@PathVariable Long id, @RequestBody SetTagsRequest body) {
        requireProductForOutlet(id);
        mapper.deleteTagsByProduct(id);
        if (body != null && body.tagIds() != null) {
            for (Long tagId : body.tagIds()) {
                if (tagId != null && mapper.insertTag(id, tagId) == 0) {
                    throw new BusinessException(40400, "Tag not found.");
                }
            }
        }
        return ApiResult.ok();
    }

    public record TagRequest(
            @Schema(description = "Tag identifier.")
            Long tagId) {}

    public record SetTagsRequest(
            @Schema(description = "Tag identifiers to assign.")
            List<Long> tagIds) {}

    // ---- suppliers ----
    @PutMapping("/{id}/suppliers")
    @Transactional
    public ApiResult<Void> setSuppliers(@PathVariable Long id, @RequestBody SetSuppliersRequest body) {
        requireProductForOutlet(id);
        mapper.deleteSuppliersByProduct(id);
        if (body != null && body.supplierIds() != null) {
            for (Long supplierId : body.supplierIds()) {
                if (supplierId != null && mapper.insertSupplier(id, supplierId) == 0) {
                    throw new BusinessException(40400, "Supplier not found.");
                }
            }
        }
        return ApiResult.ok();
    }

    public record SetSuppliersRequest(
            @Schema(description = "Supplier identifiers to assign.")
            List<Long> supplierIds) {}

    // ---- prices ----
    @PutMapping("/{id}/price")
    public ApiResult<Void> setDefaultPrice(@PathVariable Long id, @RequestBody SetPriceRequest body) {
        requireProductForOutlet(id);
        if (body == null || body.price() == null) return ApiResult.ok();
        PriceQuantityUtils.validatePrice(body.price());
        Long outletId = requireOutletId();
        if (body.suggestionId() != null && !body.suggestionId().isBlank()) {
            if (body.expectedPrice() == null) {
                throw new BusinessException(40900,
                        "A suggestion-backed price edit requires the price the reviewer saw (expectedPrice). Refresh the suggestion before saving.");
            }
            Long vendorId = CurrentUser.vendorId();
            if (vendorId == null) {
                throw new BusinessException(40100, "Authenticated vendor is required.");
            }
            double margin = body.marginTarget() == null
                    ? PriceSuggestionService.DEFAULT_MARGIN
                    : body.marginTarget();
            PriceSuggestionView current = priceSuggestions.suggestionForProduct(vendorId, outletId, id, margin);
            if (current == null || !body.suggestionId().equals(current.suggestionId())) {
                throw new BusinessException(40901,
                        "This price suggestion is no longer current. Refresh the suggestion before saving.");
            }
            boolean appliable = PriceSuggestionPolicy.RAISE.equals(current.status())
                    || PriceSuggestionPolicy.LOWER.equals(current.status())
                    || PriceSuggestionPolicy.CLEARANCE.equals(current.status());
            if (!appliable || current.suggestedPrice() == null) {
                throw new BusinessException(40902,
                        "Only a verified raise, lower, or clearance suggestion can be applied. This suggestion is in review and must be handled manually.");
            }
            if (BigDecimal.valueOf(current.suggestedPrice()).compareTo(body.price()) != 0) {
                throw new BusinessException(40903,
                        "The submitted price does not match the current suggestion. Refresh the suggestion or save it as a manual price edit.");
            }
        }
        Long priceId = mapper.findDefaultPriceIdForOutlet(id, outletId);
        if (body.expectedPrice() != null) {
            // Suggestion-backed edits must not overwrite a price that changed after
            // the suggestion was generated. Nothing is written before this check.
            if (priceId == null
                    || mapper.updatePriceByIdForOutletIfExpected(priceId, outletId, body.price(), body.expectedPrice()) == 0) {
                throw new BusinessException(40900,
                        "The product price changed since this suggestion was loaded. Refresh the price before saving.");
            }
            return ApiResult.ok();
        }
        if (priceId != null) {
            mapper.updatePriceByIdForOutlet(priceId, outletId, body.price());
        } else {
            mapper.insertDefaultPriceForOutlet(id, outletId, body.price());
        }
        return ApiResult.ok();
    }

    public record SetPriceRequest(
            @Schema(description = "New GST-inclusive default shelf price.", example = "24.99")
            BigDecimal price,
            @Schema(description = "Price the reviewer saw when preparing this edit. When supplied, the save succeeds only if the current default price still equals this value.", example = "24.99")
            BigDecimal expectedPrice,
            @Schema(description = "Server suggestion id being applied. When supplied, the server re-evaluates the suggestion and accepts only a current executable raise, lower, or clearance.")
            String suggestionId,
            @Schema(description = "Margin target used when the suggestion was generated.", example = "0.30")
            Double marginTarget) {
        public SetPriceRequest(BigDecimal price) {
            this(price, null, null, null);
        }

        public SetPriceRequest(BigDecimal price, BigDecimal expectedPrice) {
            this(price, expectedPrice, null, null);
        }
    }
    @PostMapping("/{id}/prices")
    public ApiResult<Void> addPrice(@PathVariable Long id, @RequestBody PriceRequest body) {
        requireProductForOutlet(id);
        PriceQuantityUtils.validateRow(
                body != null ? body.quantity() : null,
                body != null ? body.price() : null);
        mapper.insertPriceForOutlet(id, requireOutletId(), body.quantity(), body.price());
        return ApiResult.ok();
    }

    public record PriceRequest(BigDecimal quantity, BigDecimal price) {}

    @GetMapping("/{id}/prices")
    public ApiResult<List<ProductPrice>> listPrices(@PathVariable Long id) {
        requireProductForOutlet(id);
        return ApiResult.ok(mapper.findPricesForOutlet(id, requireOutletId()));
    }

    /** Replace the full price-point table for this product. */
    @PutMapping("/{id}/prices")
    @Transactional
    public ApiResult<List<ProductPrice>> setPrices(@PathVariable Long id,
                                                   @RequestBody SetPricesRequest body) {
        requireProductForOutlet(id);
        Long outletId = requireOutletId();
        List<PriceRow> incoming = body != null && body.prices() != null ? body.prices() : List.of();
        List<ProductPrice> existing = mapper.findPricesForOutlet(id, outletId);
        List<Long> keepIds = new ArrayList<>();

        for (PriceRow row : incoming) {
            if (row.quantity() == null || row.price() == null) continue;
            PriceQuantityUtils.validateRow(row.quantity(), row.price());
            if (row.id() != null) {
                if (mapper.updatePriceRowForOutlet(row.id(), id, outletId, row.quantity(), row.price()) == 0) {
                    throw new BusinessException(40400, "Price not found.");
                }
                keepIds.add(row.id());
            } else {
                mapper.insertPriceForOutlet(id, outletId, row.quantity(), row.price());
            }
        }

        for (ProductPrice ep : existing) {
            if (ep.getId() != null && !keepIds.contains(ep.getId())) {
                mapper.deletePriceByIdForOutlet(id, ep.getId(), outletId);
            }
        }

        return ApiResult.ok(mapper.findPricesForOutlet(id, outletId));
    }

    @DeleteMapping("/{id}/prices/{priceId}")
    public ApiResult<Void> deletePrice(@PathVariable Long id, @PathVariable Long priceId) {
        requireProductForOutlet(id);
        mapper.deletePriceByIdForOutlet(id, priceId, requireOutletId());
        return ApiResult.ok();
    }

    public record PriceRow(Long id, BigDecimal quantity, BigDecimal price) {}

    public record SetPricesRequest(
            @Schema(description = "Price rows to set.")
            List<PriceRow> prices) {}

    // ---- competition prices ----
    @GetMapping("/{id}/competition-prices")
    public ApiResult<List<ProductCompetitionPrice>> listCompetitionPrices(@PathVariable Long id) {
        requireProductForOutlet(id);
        return ApiResult.ok(competitionPriceMapper.findByProduct(id));
    }

    @PostMapping("/{id}/competition-prices")
    public ApiResult<ProductCompetitionPrice> addProductCompetitionPrice(@PathVariable Long id,
                                                                         @RequestBody ProductCompetitionPrice body) {
        requireProductForOutlet(id);
        body.setProductId(id);
        if (body.getCreatedAt() == null) body.setCreatedAt(LocalDateTime.now());
        competitionPriceMapper.insert(body);
        return ApiResult.ok(body);
    }

    @DeleteMapping("/competition-prices/{priceId}")
    public ApiResult<Void> removeProductCompetitionPrice(@PathVariable Long priceId) {
        Long productId = competitionPriceMapper.findProductIdById(priceId);
        if (productId == null) {
            throw new BusinessException(40400, "Competition price not found.");
        }
        requireProductForOutlet(productId);
        competitionPriceMapper.deleteByIdForProduct(productId, priceId);
        return ApiResult.ok();
    }

    // ---- associate product (placeholder) ----
    @PostMapping("/{id}/associate")
    public ApiResult<Void> associateProduct(@PathVariable Long id, @RequestBody AssociateRequest body) {
        requireProductForOutlet(id);
        // TODO: needs product_association model
        return ApiResult.ok();
    }

    public record AssociateRequest(
            @Schema(description = "Associated product identifier.")
            String associatedProductId) {}
}
