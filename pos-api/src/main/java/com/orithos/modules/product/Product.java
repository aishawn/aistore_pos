package com.orithos.modules.product;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Data
public class Product {
    @Schema(description = "Primary product identifier.", example = "1001")
    private Long id;
    @Schema(description = "Outlet that owns the product.", accessMode = Schema.AccessMode.READ_ONLY)
    private Long outletId;
    @Schema(description = "Product display name.", example = "Example Gin 700mL")
    private String name;
    @Schema(description = "Product type label.", example = "STANDARD")
    private String type;
    @Schema(description = "Lifecycle status.", example = "ACTIVE",
            allowableValues = {"ACTIVE", "NOT_SELLING", "NOT_PURCHASING", "NOT_ACTIVE", "INACTIVE"})
    private String status;
    @Schema(description = "Optional long-form product description.")
    private String description;
    @Schema(description = "Category identifier.")
    private Long categoryId;
    @Schema(description = "Brand identifier.")
    private Long brandId;
    @Schema(description = "Product family identifier.")
    private Long familyId;
    @Schema(description = "Tax rate identifier applied to sales.")
    private Long taxRateId;
    @Schema(description = "Purchase cost tax rate identifier.")
    private Long costTaxRateId;
    @Schema(description = "Unit cost excluding tax.", example = "10.00")
    private BigDecimal cost;
    @Schema(description = "Cost for one case.")
    private BigDecimal caseCost;
    @Schema(description = "Units contained in one case.", example = "6")
    private BigDecimal caseQuantity;
    @Schema(description = "Whether cost is expressed as a percentage.")
    private Boolean costPercentage;
    @Schema(description = "Whether the catalogue link has been confirmed against Shopfront.")
    private Boolean shopfrontCatalogConfirmed;
    @Schema(description = "Source timestamp of the latest Shopfront catalogue update.")
    private String shopfrontSourceUpdatedAt;
    @Schema(description = "Whether manual discounts are disabled for this product.")
    private Boolean preventManualDiscounts;
    @Schema(description = "Whether the product allows a requested price.")
    private Boolean requestPrice;
    @Schema(description = "Whether the product allows a requested quantity.")
    private Boolean requestQuantity;
    @Schema(description = "Whether inventory is tracked for this product.")
    private Boolean trackInventory;
    @Schema(description = "Whether this product appears as a sell-screen shortcut key. Defaults to false.")
    private Boolean showShortcuts;
    @Schema(description = "Alcohol by volume percent; required for liquor products.", example = "40.00")
    private BigDecimal abv;
    @Schema(description = "Container size in millilitres.", example = "700")
    private Integer volumeMl;
    @Schema(description = "Wine region or place of origin.")
    private String region;
    @Schema(description = "Vintage year, or NV for non-vintage.")
    private String vintage;
    @Schema(description = "Image URL or storage reference.")
    private String image;
    @Schema(description = "Creation timestamp.", accessMode = Schema.AccessMode.READ_ONLY)
    private LocalDateTime createdAt;
    // joined / computed for list display
    @Schema(description = "Category name for list display.", accessMode = Schema.AccessMode.READ_ONLY)
    private String categoryName;
    @Schema(description = "Brand name for list display.", accessMode = Schema.AccessMode.READ_ONLY)
    private String brandName;
    @Schema(description = "Family name for detail display.", accessMode = Schema.AccessMode.READ_ONLY)
    private String familyName;
    @Schema(description = "Tax rate name for detail display.", accessMode = Schema.AccessMode.READ_ONLY)
    private String taxRateName;
    @Schema(description = "Core supplier identifier for detail display.", accessMode = Schema.AccessMode.READ_ONLY)
    private Long coreSupplierId;
    @Schema(description = "Core supplier name for detail display.", accessMode = Schema.AccessMode.READ_ONLY)
    private String coreSupplierName;
    @Schema(description = "Default selling price for list display.", accessMode = Schema.AccessMode.READ_ONLY)
    private BigDecimal price;
    @Schema(description = "Tag identifiers; populated on read and accepted on update to replace associations.")
    private List<Long> tagIds;
    @Schema(description = "Supplier identifiers; populated on read and accepted on update to replace associations.")
    private List<Long> supplierIds;
    @Schema(description = "Barcodes for this product; populated on read.", accessMode = Schema.AccessMode.READ_ONLY)
    private List<ProductBarcode> barcodes;
    @Schema(description = "On-hand quantity for the product's outlet.", example = "5",
            accessMode = Schema.AccessMode.READ_ONLY)
    private BigDecimal stockQuantity;
    @Schema(description = "Price rows for this product; populated on read.", accessMode = Schema.AccessMode.READ_ONLY)
    private List<ProductPrice> prices;
    @Schema(description = "Other products in the same family, excluding this product.",
            accessMode = Schema.AccessMode.READ_ONLY)
    private List<String> familyMemberNames;
    @Schema(description = "Units sold per day for the last 30 store business days.",
            accessMode = Schema.AccessMode.READ_ONLY)
    private List<BigDecimal> performance30d;
    @Schema(description = "Weekly revenue (AUD, GST-inclusive) over the last 6 months, oldest ISO week first and ending with the current week; same metric and window as the Shopfront product performance report.",
            accessMode = Schema.AccessMode.READ_ONLY)
    private List<BigDecimal> weeklyRevenue6m;
}
