package com.orithos.modules.product;

import com.orithos.common.BarcodeUtils;
import com.orithos.common.BusinessException;
import com.orithos.common.CaseQuantityUtils;
import com.orithos.common.LiquorProducts;
import com.orithos.common.PriceQuantityUtils;
import com.orithos.common.QuantityUtils;
import com.orithos.common.SqlConstraintUtils;
import com.orithos.modules.product.mapper.ProductMapper;
import com.orithos.security.CurrentUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class ProductService {

    public static final int DUPLICATE_NAME_CODE = 40902;
    public static final int DUPLICATE_BARCODE_CODE = 40903;

    private final ProductMapper mapper;
    private final ProductRevisionService revisionService;

    public ProductService(ProductMapper mapper, ProductRevisionService revisionService) {
        this.mapper = mapper;
        this.revisionService = revisionService;
    }

    private void normalizeLiquorFields(Product p) {
        if (p.getVolumeMl() == null) {
            p.setVolumeMl(LiquorProducts.volumeMlFromName(p.getName()));
        }
        LiquorProducts.requireVolumeMl(p.getVolumeMl());
        p.setRegion(LiquorProducts.normalizeRegion(p.getRegion()));
        p.setVintage(LiquorProducts.normalizeVintage(p.getVintage()));
    }

    private void requireLiquorAbv(Product p) {
        String category = p.getCategoryName();
        if ((category == null || category.isBlank()) && p.getCategoryId() != null) {
            category = mapper.findCategoryName(p.getCategoryId());
        }
        if (LiquorProducts.isLiquor(p.getName(), category)) {
            LiquorProducts.requireAbv(p.getAbv());
        } else if (p.getAbv() != null) {
            LiquorProducts.requireAbv(p.getAbv());
        }
    }

    public void ensureUniqueActiveName(String name, Long excludeId) {
        if (name == null || name.isBlank()) {
            throw new BusinessException("Product name is required.");
        }
        Long outletId = requireOutlet();
        String trimmed = name.trim();
        long count = excludeId == null
                ? mapper.countActiveByNameForOutlet(trimmed, outletId)
                : mapper.countActiveByNameForOutletExcluding(trimmed, outletId, excludeId);
        if (count > 0) {
            throw new BusinessException(DUPLICATE_NAME_CODE, "A product with this name already exists.");
        }
    }

    public Product create(Product p) {
        requireVendor();
        p.setOutletId(requireOutlet());
        ensureUniqueActiveName(p.getName(), null);
        ensureCategoryBelongsToOutlet(p.getCategoryId(), p.getOutletId());
        CaseQuantityUtils.validate(p.getCaseQuantity());
        QuantityUtils.validateNonNegative(p.getCost(), "Cost");
        PriceQuantityUtils.validatePrice(p.getPrice());
        if (p.getType() == null) p.setType("STANDARD");
        if (p.getStatus() == null) p.setStatus("ACTIVE");
        if (p.getTrackInventory() == null) p.setTrackInventory(true);
        if (p.getCostPercentage() == null) p.setCostPercentage(false);
        if (p.getPreventManualDiscounts() == null) p.setPreventManualDiscounts(false);
        if (p.getRequestPrice() == null) p.setRequestPrice(false);
        if (p.getRequestQuantity() == null) p.setRequestQuantity(false);
        if (p.getShowShortcuts() == null) p.setShowShortcuts(false);
        normalizeLiquorFields(p);
        requireLiquorAbv(p);
        try {
            mapper.insert(p);
        } catch (RuntimeException e) {
            throw constraintOrRethrow(e);
        }
        revisionService.logCreated(p.getId());
        return p;
    }

    public Product update(Product p) {
        Long vendorId = requireVendor();
        Long outletId = requireOutlet();
        Product before = mapper.findByIdAndOutlet(p.getId(), vendorId, outletId);
        if (before == null) {
            throw new BusinessException(40400, "Product not found.");
        }
        if (p.getName() != null) {
            ensureUniqueActiveName(p.getName(), p.getId());
        }
        ensureCategoryBelongsToOutlet(p.getCategoryId(), outletId);
        CaseQuantityUtils.validate(p.getCaseQuantity());
        QuantityUtils.validateNonNegative(p.getCost(), "Cost");
        PriceQuantityUtils.validatePrice(p.getPrice());
        normalizeLiquorFields(p);
        requireLiquorAbv(p);
        try {
            mapper.update(p);
        } catch (RuntimeException e) {
            throw constraintOrRethrow(e);
        }
        if (p.getPrice() != null) {
            Long priceId = mapper.findDefaultPriceIdForOutlet(p.getId(), outletId);
            if (priceId != null) {
                mapper.updatePriceByIdForOutlet(priceId, outletId, p.getPrice());
            } else {
                mapper.insertDefaultPriceForOutlet(p.getId(), outletId, p.getPrice());
            }
        }
        Product after = mapper.findByIdAndOutlet(p.getId(), vendorId, outletId);
        revisionService.logUpdated(before, after);
        return after;
    }

    /**
     * Two-step delete: non-inactive products are deactivated first; inactive products are soft-deleted.
     */
    public void delete(Long id) {
        Long vendorId = requireVendor();
        Long outletId = requireOutlet();
        Product product = mapper.findByIdAndOutlet(id, vendorId, outletId);
        if (product == null) {
            throw new BusinessException(40400, "Product not found.");
        }
        if ("INACTIVE".equalsIgnoreCase(product.getStatus())) {
            mapper.softDelete(id);
            revisionService.logDeleted(id);
        } else {
            mapper.updateStatus(id, "INACTIVE");
            revisionService.logDeactivated(id);
        }
    }

    @Transactional
    public void bulkDelete(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        for (Long id : ids) {
            if (id != null) {
                delete(id);
            }
        }
    }

    public List<ProductRevision> getRevisions(Long id, int page, int size) {
        if (mapper.findById(id) == null) {
            throw new BusinessException("Product not found.");
        }
        return revisionService.list(id, page, size);
    }

    public long getRevisionCount(Long id) {
        return revisionService.count(id);
    }

    private static Long requireVendor() {
        Long vendorId = CurrentUser.vendorId();
        if (vendorId == null) {
            throw new BusinessException(40100, "Authenticated store is required.");
        }
        return vendorId;
    }

    private static Long requireOutlet() {
        Long outletId = CurrentUser.outletId();
        if (outletId == null) {
            throw new BusinessException(40100, "Authenticated outlet is required.");
        }
        return outletId;
    }

    private void ensureCategoryBelongsToOutlet(Long categoryId, Long outletId) {
        if (categoryId == null) return;
        Long categoryOutletId = mapper.findCategoryOutletId(categoryId);
        if (categoryOutletId == null || !categoryOutletId.equals(outletId)) {
            throw new BusinessException(40000, "Category does not belong to this outlet.");
        }
    }

    public void associateBarcode(Long productId, String barcode) {
        String code = BarcodeUtils.normalize(barcode);
        BarcodeUtils.validateFormat(code);
        ensureBarcodeAvailable(code, productId);
        try {
            mapper.insertBarcode(productId, code);
        } catch (RuntimeException e) {
            throw duplicateBarcodeOrRethrow(e);
        }
    }

    public record BarcodeAvailability(
            @io.swagger.v3.oas.annotations.media.Schema(description = "Whether the barcode is available.", example = "true")
            boolean available,
            @io.swagger.v3.oas.annotations.media.Schema(description = "Product using the barcode, when unavailable.")
            String productName) {}

    /** Returns whether {@code barcode} can be assigned, optionally ignoring an existing link on {@code excludeProductId}. */
    public BarcodeAvailability checkBarcodeAvailability(String barcode, Long excludeProductId) {
        String code = BarcodeUtils.normalize(barcode);
        if (code.isEmpty()) {
            return new BarcodeAvailability(true, null);
        }
        Long outletId = requireOutlet();
        Long vendorId = requireVendor();
        Long ownerId = mapper.findProductIdByBarcodeForOutlet(code, outletId);
        if (ownerId == null) {
            return new BarcodeAvailability(true, null);
        }
        if (excludeProductId != null && excludeProductId.equals(ownerId)) {
            return new BarcodeAvailability(true, null);
        }
        Product owner = mapper.findByIdAndOutlet(ownerId, vendorId, outletId);
        return new BarcodeAvailability(false, owner != null ? owner.getName() : null);
    }

    private void ensureBarcodeAvailable(String code, Long excludeProductId) {
        BarcodeAvailability availability = checkBarcodeAvailability(code, excludeProductId);
        if (!availability.available()) {
            String message = availability.productName() != null && !availability.productName().isBlank()
                    ? "This barcode is already assigned to \"" + availability.productName() + "\"."
                    : "This barcode is already assigned to another product.";
            throw new BusinessException(DUPLICATE_BARCODE_CODE, message);
        }
    }

    private RuntimeException constraintOrRethrow(RuntimeException e) {
        if (SqlConstraintUtils.isDuplicateProductName(e)) {
            return new BusinessException(DUPLICATE_NAME_CODE, "A product with this name already exists.");
        }
        if (SqlConstraintUtils.isInvalidCaseQuantity(e)) {
            return new BusinessException("Case quantity must be greater than zero.");
        }
        if (SqlConstraintUtils.isInvalidPriceQuantity(e)) {
            return new BusinessException("Price quantity must be greater than zero.");
        }
        return e;
    }

    private RuntimeException duplicateBarcodeOrRethrow(RuntimeException e) {
        if (SqlConstraintUtils.isDuplicateBarcode(e)) {
            return new BusinessException(DUPLICATE_BARCODE_CODE, "This barcode is already assigned to another product.");
        }
        return e;
    }
}
