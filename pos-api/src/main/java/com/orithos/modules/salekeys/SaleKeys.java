package com.orithos.modules.salekeys;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class SaleKeys {
    private Long id;
    private Long outletId;
    private String name;
    @io.swagger.v3.oas.annotations.media.Schema(description = "Sale key configuration.")
    private String saleKeys;
    private LocalDateTime createdAt;
}
