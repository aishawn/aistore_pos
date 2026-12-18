package com.orithos.modules.supplychain;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class SupplySettingsView {
    @Schema(description = "Supplier list.")
    private List<SupplyChainRows.SupplierRow> suppliers = new ArrayList<>();
    @Schema(description = "Supplier preferences.")
    private List<SupplyChainRows.PrefRow> preferences = new ArrayList<>();
    @Schema(description = "Supplier prices.")
    private List<SupplyChainRows.PriceRow> prices = new ArrayList<>();
    @Schema(description = "Supplier deals.")
    private List<SupplyChainRows.DealRow> deals = new ArrayList<>();
    @Schema(description = "Product supplier rules.")
    private List<SupplyChainRows.RuleRow> rules = new ArrayList<>();
    @Schema(description = "Demand events.")
    private List<SupplyChainRows.EventRow> events = new ArrayList<>();
}
