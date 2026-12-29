package com.orithos.modules.integration;

import com.orithos.common.ApiResult;
import com.orithos.modules.product.ProductFilterOptions;
import com.orithos.modules.product.mapper.ProductMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Read-only catalogue facet readback for the crawler's post-sync parity audit.
 * Uses the same outlet-scoped ProductMapper queries and confirmed-catalogue
 * restriction as the Products page, so a mismatch is meaningful to the UI.
 */
@RestController
@RequestMapping("/api/integrations/shopfront")
public class ShopfrontCatalogFilterOptionsController {
    private static final Pattern STORE_KEY = Pattern.compile("[a-z][a-z0-9_-]{0,63}");

    private final JdbcTemplate jdbc;
    private final ProductMapper productMapper;
    private final String token;
    private final boolean enabled;

    @Autowired
    public ShopfrontCatalogFilterOptionsController(
            JdbcTemplate jdbc,
            ProductMapper productMapper,
            @Value("${app.shopfront.integration-token:}") String token,
            @Value("${app.shopfront.integration-enabled:false}") boolean enabled) {
        this.jdbc = jdbc;
        this.productMapper = productMapper;
        this.token = token;
        this.enabled = enabled;
    }

    @GetMapping("/catalog-filter-options")
    public ApiResult<ProductFilterOptions> catalogFilterOptions(
            @RequestHeader("X-Shopfront-Integration-Token") String supplied,
            @RequestParam String storeKey) {
        authorize(supplied);
        if (storeKey == null || !STORE_KEY.matcher(storeKey).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Valid storeKey is required");
        }
        ensureMappingTable();
        List<Map<String, Object>> mappings = jdbc.queryForList(
                "SELECT outlet_id, enabled FROM shopfront_store_mapping WHERE store_key = ?", storeKey);
        Map<String, Object> mapping = mappings.stream()
                .filter(row -> enabledValue(row.get("enabled")))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "No enabled POS outlet mapping for store_key=" + storeKey));
        long outletId = longValue(mapping.get("outlet_id"));
        if (outletId <= 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "POS outlet mapping has no numeric outlet_id");
        }
        List<Map<String, Object>> outlets = jdbc.queryForList(
                "SELECT vendor_id FROM outlet WHERE id = ? AND deleted_at IS NULL", outletId);
        if (outlets.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Mapped POS outlet was not found");
        }
        long vendorId = longValue(outlets.get(0).get("vendor_id"));
        if (vendorId <= 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Mapped POS outlet has no vendor_id");
        }

        boolean restrictToConfirmed = productMapper.outletHasConfirmedCatalogue(vendorId, outletId);
        ProductFilterOptions options = new ProductFilterOptions();
        options.setBrands(productMapper.listBrandFilterOptions(vendorId, outletId, restrictToConfirmed));
        options.setCategories(productMapper.listCategoryFilterOptions(vendorId, outletId, restrictToConfirmed));
        options.setFamilies(productMapper.listFamilyFilterOptions(vendorId, outletId, restrictToConfirmed));
        options.setTags(productMapper.listTagFilterOptions(vendorId, outletId, restrictToConfirmed));
        options.setSuppliers(productMapper.listSupplierFilterOptions(vendorId, outletId, restrictToConfirmed));
        options.setTypes(productMapper.listTypeFilterOptions(vendorId, outletId, restrictToConfirmed));
        options.setTaxRates(productMapper.listTaxRateFilterOptions(vendorId, outletId, restrictToConfirmed));
        options.setCostTaxRates(productMapper.listCostTaxRateFilterOptions(vendorId, outletId, restrictToConfirmed));
        return ApiResult.ok(options);
    }

    private void ensureMappingTable() {
        jdbc.update("CREATE TABLE IF NOT EXISTS shopfront_store_mapping (store_key VARCHAR(64) NOT NULL PRIMARY KEY, shopfront_outlet VARCHAR(255), company_id VARCHAR(128) NOT NULL, outlet_id VARCHAR(128) NOT NULL, enabled BOOLEAN NOT NULL DEFAULT TRUE)");
    }

    private void authorize(String supplied) {
        if (!enabled || token.isBlank() || supplied == null
                || !MessageDigest.isEqual(token.getBytes(StandardCharsets.UTF_8), supplied.getBytes(StandardCharsets.UTF_8))) {
            throw new AccessDeniedException("Shopfront integration is disabled or unauthorized");
        }
    }

    private static boolean enabledValue(Object value) {
        if (value instanceof Boolean b) return b;
        if (value instanceof Number n) return n.intValue() != 0;
        return value != null && ("true".equalsIgnoreCase(value.toString()) || "1".equals(value.toString()));
    }

    private static long longValue(Object value) {
        if (value instanceof Number n) return n.longValue();
        if (value == null) return 0L;
        try {
            return Long.parseLong(value.toString().trim());
        } catch (NumberFormatException ignored) {
            return 0L;
        }
    }
}
