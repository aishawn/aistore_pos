package com.orithos.modules.sell.dto;

import lombok.Data;
import java.math.BigDecimal;
import java.util.List;

@Data
public class SellSearchResponse {
    @io.swagger.v3.oas.annotations.media.Schema(description = "Product search hits.")
    private List<ProductHit> products;
    @io.swagger.v3.oas.annotations.media.Schema(description = "Customer search hits.")
    private List<CustomerHit> customers;

    @Data
    public static class ProductHit {
        private Long id;
        private String name;
        private BigDecimal price;
        @io.swagger.v3.oas.annotations.media.Schema(description = "Units per case for the case quantity action.", example = "6")
        private BigDecimal caseQuantity;
    }

    @Data
    public static class CustomerHit {
        private Long id;
        private String name;
        @io.swagger.v3.oas.annotations.media.Schema(description = "Customer group display name.")
        private String groupName;
        @io.swagger.v3.oas.annotations.media.Schema(description = "Customer loyalty points.", example = "120")
        private BigDecimal loyaltyPoints;
    }
}
