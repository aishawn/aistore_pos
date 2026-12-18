package com.orithos.modules.supplychain;

import com.orithos.common.ApiResult;
import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;

@RestController
@RequestMapping("/api/supply-chain")
public class SupplyChainController {

    private final SupplyChainService service;

    public SupplyChainController(SupplyChainService service) {
        this.service = service;
    }

    @GetMapping("/plan")
    public ApiResult<SupplyPlanView> plan() {
        return ApiResult.ok(service.currentPlan());
    }

    @PostMapping("/plan/generate")
    public ApiResult<SupplyPlanView> generate() {
        return ApiResult.ok(service.regenerate());
    }

    @PostMapping("/lines/{id}/decision")
    public ApiResult<SupplyPlanView> decision(@PathVariable Long id, @RequestBody DecisionBody body) {
        return ApiResult.ok(service.decide(id, body == null ? null : body.status()));
    }

    @PostMapping("/suppliers/{supplierId}/cart")
    public ApiResult<SupplyChainService.CartResult> cart(@PathVariable Long supplierId) {
        return ApiResult.ok(service.createCart(supplierId));
    }

    @PostMapping("/drafts/{id}/review")
    public ApiResult<SupplyPlanView> reviewDraft(@PathVariable Long id) {
        return ApiResult.ok(service.reviewDraft(id));
    }

    @GetMapping("/settings")
    public ApiResult<SupplySettingsView> settings() {
        return ApiResult.ok(service.settings());
    }

    @PutMapping("/preferences")
    public ApiResult<SupplySettingsView> savePreference(@RequestBody PreferenceBody body) {
        return ApiResult.ok(service.savePreference(body.supplierId(), body.priority(), body.switchThreshold(), body.channel()));
    }

    @DeleteMapping("/preferences/{id}")
    public ApiResult<SupplySettingsView> deletePreference(@PathVariable Long id) {
        return ApiResult.ok(service.deletePreference(id));
    }

    @PostMapping("/prices")
    public ApiResult<SupplySettingsView> addPrice(@RequestBody PriceBody body) {
        return ApiResult.ok(service.addPrice(body.productId(), body.supplierId(), body.supplierSku(), body.basePrice(),
                body.caseSize(), body.effectiveFrom(), body.effectiveTo()));
    }

    @DeleteMapping("/prices/{id}")
    public ApiResult<SupplySettingsView> deletePrice(@PathVariable Long id) {
        return ApiResult.ok(service.deletePrice(id));
    }

    @PostMapping("/deals")
    public ApiResult<SupplySettingsView> addDeal(@RequestBody DealBody body) {
        return ApiResult.ok(service.addDeal(body.supplierId(), body.name(), body.dealType(), body.buyQuantity(),
                body.freeQuantity(), body.discountPercent(), body.discountAmount(), body.eligibleProducts(),
                body.requiresRep(), body.mixMatch(), body.validFrom(), body.validTo()));
    }

    @DeleteMapping("/deals/{id}")
    public ApiResult<SupplySettingsView> deleteDeal(@PathVariable Long id) {
        return ApiResult.ok(service.deleteDeal(id));
    }

    @PutMapping("/rules")
    public ApiResult<SupplySettingsView> saveRule(@RequestBody RuleBody body) {
        return ApiResult.ok(service.saveRule(body.productId(), body.supplierMode(), body.supplierId()));
    }

    @DeleteMapping("/rules/{id}")
    public ApiResult<SupplySettingsView> deleteRule(@PathVariable Long id) {
        return ApiResult.ok(service.deleteRule(id));
    }

    @PostMapping("/events")
    public ApiResult<SupplySettingsView> addEvent(@RequestBody EventBody body) {
        return ApiResult.ok(service.addEvent(body.eventDate(), body.name(), body.adjustmentPercent()));
    }

    @DeleteMapping("/events/{id}")
    public ApiResult<SupplySettingsView> deleteEvent(@PathVariable Long id) {
        return ApiResult.ok(service.deleteEvent(id));
    }

    public record DecisionBody(String status) {
    }

    public record PreferenceBody(
            @Schema(description = "Supplier identifier.", example = "9")
            Long supplierId,
            @Schema(description = "Supplier preference priority.", example = "1")
            Integer priority,
            @Schema(description = "Price difference threshold for switching suppliers.", example = "0.05")
            BigDecimal switchThreshold,
            @Schema(description = "Preferred order channel: API, EMAIL or OTHER.", example = "EMAIL")
            String channel) {
    }

    public record PriceBody(
            @Schema(description = "Product identifier.", example = "42")
            Long productId,
            @Schema(description = "Supplier identifier.", example = "9")
            Long supplierId,
            @Schema(description = "Supplier SKU for the product.", example = "SUP-001")
            String supplierSku,
            @Schema(description = "Base cost per case.", example = "75.00")
            BigDecimal basePrice,
            @Schema(description = "Units per case.", example = "6")
            BigDecimal caseSize,
            @Schema(description = "Price effective start date.", example = "2026-12-01")
            LocalDate effectiveFrom,
            @Schema(description = "Price effective end date.", example = "2026-12-31")
            LocalDate effectiveTo) {
    }

    public record DealBody(
            @Schema(description = "Supplier offering the deal.", example = "9")
            Long supplierId,
            @Schema(description = "Deal display name.")
            String name,
            @Schema(description = "Deal type: BUY_X_GET_Y, PERCENT or AMOUNT_OFF.", example = "BUY_X_GET_Y")
            String dealType,
            @Schema(description = "Quantity that must be bought for BUY_X_GET_Y deals.", example = "3")
            Integer buyQuantity,
            @Schema(description = "Free quantity received for BUY_X_GET_Y deals.", example = "1")
            Integer freeQuantity,
            @Schema(description = "Percentage discount for PERCENT deals.", example = "5.00")
            BigDecimal discountPercent,
            @Schema(description = "Fixed amount off per case for AMOUNT_OFF deals.", example = "2.50")
            BigDecimal discountAmount,
            @Schema(description = "Eligible product identifiers or description.")
            String eligibleProducts,
            @Schema(description = "Whether the deal requires a sales representative.", example = "false")
            Boolean requiresRep,
            @Schema(description = "Whether the deal applies across mixed products.", example = "false")
            Boolean mixMatch,
            @Schema(description = "Deal start date.", example = "2026-12-01")
            LocalDate validFrom,
            @Schema(description = "Deal end date.", example = "2026-12-31")
            LocalDate validTo) {
    }

    public record RuleBody(
            @Schema(description = "Product identifier.", example = "42")
            Long productId,
            @Schema(description = "Supplier mode: LOCKED or OPTIMIZE.", example = "LOCKED")
            String supplierMode,
            @Schema(description = "Locked supplier identifier.", example = "9")
            Long supplierId) {
    }

    public record EventBody(
            @Schema(description = "Event date.", example = "2026-12-25")
            LocalDate eventDate,
            @Schema(description = "Event display name.")
            String name,
            @Schema(description = "Demand adjustment percent points.", example = "15")
            BigDecimal adjustmentPercent) {
    }
}
