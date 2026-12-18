package com.orithos.modules.register;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.config.NativePosGate;
import com.orithos.modules.config.CompanySettingsService;
import com.orithos.security.CurrentUser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.orithos.modules.config.CompanySettingsKeys;
import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@RestController
@RequestMapping("/api/retail/registers")
public class RetailRegisterController {
    private final RegisterSessionService service;
    private final NativePosGate nativePosGate;
    private final CompanySettingsService companySettings;
    private final ObjectMapper objectMapper;
    public RetailRegisterController(RegisterSessionService service, NativePosGate nativePosGate,
                                    CompanySettingsService companySettings, ObjectMapper objectMapper) {
        this.service = service;
        this.nativePosGate = nativePosGate;
        this.companySettings = companySettings;
        this.objectMapper = objectMapper;
    }

    @GetMapping("/cash-reason-options")
    public ApiResult<CashReasonOptions> cashReasonOptions() {
        Long vendorId = CurrentUser.vendorId();
        if (vendorId == null) throw new BusinessException(40100, "Authenticated tenant is required.");
        return ApiResult.ok(new CashReasonOptions(
                parseOptions(companySettings.getString("company.sell.cash_in_reasons", vendorId, "[]")),
                parseOptions(companySettings.getString("company.sell.cash_out_reasons", vendorId, "[]"))));
    }

    @GetMapping("/store-date-time-options")
    public ApiResult<StoreDateTimeOptions> storeDateTimeOptions() {
        Long vendorId = CurrentUser.vendorId();
        if (vendorId == null) throw new BusinessException(40100, "Authenticated tenant is required.");
        return ApiResult.ok(new StoreDateTimeOptions(
                companySettings.getString(CompanySettingsKeys.TIMEZONE, vendorId, "Australia/Melbourne"),
                companySettings.getString(CompanySettingsKeys.DATE_FORMAT, vendorId, "DD/MM/YYYY"),
                companySettings.getString(CompanySettingsKeys.TIME_FORMAT, vendorId, "HH:mm"),
                companySettings.getString("company.name", vendorId, "Orithos"),
                companySettings.getString(CompanySettingsKeys.ROUND_TO, vendorId, "0.05")));
    }

    @GetMapping("/sale-policy")
    public ApiResult<SalePolicy> salePolicy() {
        if (CurrentUser.vendorId() == null) throw new BusinessException(40100, "Authenticated tenant is required.");
        return ApiResult.ok(new SalePolicy(
                companySettings.getBoolean(CompanySettingsKeys.DISCOUNTS_REQUIRE_REASON, false),
                companySettings.getBoolean(CompanySettingsKeys.REFUNDS_REQUIRE_REASON, true),
                companySettings.getBoolean(CompanySettingsKeys.CASH_OUT_WITHOUT_SALE, true),
                companySettings.getBoolean(CompanySettingsKeys.REQUIRE_NOTE_ON_PARKED_SALE, false),
                companySettings.getString(CompanySettingsKeys.SALE_KEYS_POSITION, CurrentUser.vendorId(), "RIGHT")));
    }

    private List<String> parseOptions(String raw) {
        try {
            JsonNode parsed = objectMapper.readTree(raw);
            if (parsed == null || !parsed.isArray()) return List.of();
            Map<String, String> unique = new LinkedHashMap<>();
            for (JsonNode item : parsed) {
                if (!item.isTextual()) continue;
                String value = item.asText().trim();
                if (!value.isEmpty()) unique.putIfAbsent(value.toLowerCase(Locale.ROOT), value);
            }
            return new ArrayList<>(unique.values());
        } catch (JsonProcessingException ignored) {
            return List.of();
        }
    }

    @GetMapping
    public ApiResult<List<Register>> list() { return ApiResult.ok(service.list()); }

    @GetMapping("/{registerId}/sessions/current")
    public ApiResult<RegisterSession> current(@PathVariable Long registerId) {
        return ApiResult.ok(service.current(registerId));
    }

    @GetMapping("/{registerId}/sessions/current/summary")
    public ApiResult<RegisterSessionSummary> summary(@PathVariable Long registerId) {
        return ApiResult.ok(service.summary(registerId));
    }

    @PostMapping("/{registerId}/sessions")
    public ApiResult<RegisterSession> open(@PathVariable Long registerId,
                                           @RequestHeader("Idempotency-Key") String key,
                                           @RequestBody OpenRequest body) {
        nativePosGate.requireEnabled();
        return ApiResult.ok(service.open(registerId, key, body.openingFloat()));
    }

    @PostMapping("/sessions/{sessionId}/cash-movements")
    public ApiResult<RegisterCashMovement> move(@PathVariable Long sessionId,
                                                @RequestHeader("Idempotency-Key") String key,
                                                @RequestBody CashMovementRequest body) {
        nativePosGate.requireEnabled();
        return ApiResult.ok(service.moveCash(sessionId, key, body.type(), body.amount(), body.reason()));
    }

    @PostMapping("/{registerId}/sessions/close")
    public ApiResult<RegisterClosure> close(@PathVariable Long registerId,
                                            @RequestHeader("Idempotency-Key") String key,
                                            @RequestBody CloseRequest body) {
        nativePosGate.requireEnabled();
        return ApiResult.ok(service.close(registerId, key, body.countedCash(), body.countedTenders(), body.note()));
    }

    public record OpenRequest(
            @Schema(description = "Opening cash float.", example = "200.00")
            BigDecimal openingFloat) {}
    public record CashMovementRequest(
            @Schema(description = "Movement type: CASH_IN or CASH_OUT.", example = "CASH_IN")
            String type,
            @Schema(description = "Movement amount.", example = "50.00")
            BigDecimal amount,
            @Schema(description = "Reason for the cash movement.")
            String reason) {}
    public record CloseRequest(
            @Schema(description = "Counted cash amount.", example = "945.00")
            BigDecimal countedCash,
            @Schema(description = "Counted amounts keyed by payment method identifier.")
            Map<Long, BigDecimal> countedTenders,
            @Schema(description = "Closure note.")
            String note) {}
    public record CashReasonOptions(
            @Schema(description = "Cash-in reason options.")
            List<String> cashInReasons,
            @Schema(description = "Cash-out reason options.")
            List<String> cashOutReasons) {}
    public record StoreDateTimeOptions(
            @Schema(description = "Business timezone.", example = "Australia/Melbourne")
            String timezone,
            @Schema(description = "Date display format.", example = "dd/MM/yyyy")
            String dateFormat,
            @Schema(description = "Time display format.", example = "HH:mm")
            String timeFormat,
            @Schema(description = "Company display name.")
            String companyName,
            @Schema(description = "Cash rounding rule.", example = "NONE")
            String cashRounding) {}
    public record SalePolicy(
            @Schema(description = "Whether discounts require a reason.", example = "true")
            boolean discountsRequireReason,
            @Schema(description = "Whether refunds require a reason.", example = "true")
            boolean refundsRequireReason,
            @Schema(description = "Whether cash out is allowed without a sale.", example = "false")
            boolean allowCashOutWithoutSale,
            @Schema(description = "Whether parked sales require a note.", example = "false")
            boolean requireNoteOnParkedSale,
            @Schema(description = "Sale keys panel position.", example = "BOTTOM")
            String saleKeysPosition) {}
}
