package com.orithos.modules.ai.replenishment;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.common.BusinessException;
import com.orithos.common.BusinessTimezoneService;
import com.orithos.config.NativePosGate;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.ai.retail.ReplenishmentHandoffHash;
import com.orithos.modules.ai.retail.RetailReplenishmentHandoffDtos;
import com.orithos.modules.ai.retail.RetailShadowService;
import com.orithos.modules.order.CreateOrderRequest;
import com.orithos.modules.order.Order;
import com.orithos.modules.order.OrderService;
import com.orithos.modules.order.ReceiveLineRequest;
import com.orithos.security.AuthUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Human-approved bridge from an approved AI retail-platform replenishment
 * recommendation to a native POS draft RFQ. The operator approves a specific
 * previewed handoff (checksum bound); POS validates the recommendation, the
 * POS SKU/supplier mappings and the previewed quantities again, then creates
 * one OPEN draft purchase order. Nothing is sent to a supplier and no stock is
 * received here. The order ledger stays the single source of truth.
 */
@Service
public class ReplenishmentHandoffApprovalService {
    private static final Logger log = LoggerFactory.getLogger(ReplenishmentHandoffApprovalService.class);
    private static final String ORIGIN = "AI_V2";
    private static final String POS_ORIGIN = "POS_V1";
    private static final int COVERAGE_DAYS = 0;
    private static final int MAX_LINES = 100;
    private static final BigDecimal MAX_QUANTITY = new BigDecimal("100000");
    private static final int MAX_REASON = 1000;
    private static final DateTimeFormatter INVOICE_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
            .withZone(ZoneId.of("Australia/Melbourne"));

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final OrderService orderService;
    private final RetailShadowService retailShadow;
    private final NativePosGate nativePosGate;
    private final BusinessTimezoneService businessTimezone;
    private final boolean enabled;

    @Autowired
    public ReplenishmentHandoffApprovalService(
            JdbcTemplate jdbc,
            ObjectMapper objectMapper,
            OrderService orderService,
            RetailShadowService retailShadow,
            NativePosGate nativePosGate,
            BusinessTimezoneService businessTimezone,
            @Value("${app.ai.retail.handoff-approval-enabled:false}") boolean enabled) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.orderService = orderService;
        this.retailShadow = retailShadow;
        this.nativePosGate = nativePosGate;
        this.businessTimezone = businessTimezone;
        this.enabled = enabled;
    }

    public ReplenishmentHandoffApprovalService(
            JdbcTemplate jdbc,
            ObjectMapper objectMapper,
            OrderService orderService,
            RetailShadowService retailShadow,
            NativePosGate nativePosGate,
            BusinessTimezoneService businessTimezone) {
        this(jdbc, objectMapper, orderService, retailShadow, nativePosGate, businessTimezone, true);
    }

    @Transactional
    public ReplenishmentApprovalDtos.CreateResponse create(
            TenantContext tenant, AuthUser actor, String rawRequestId, String host,
            ReplenishmentApprovalDtos.CreateRequest request) {
        if (!enabled) {
            throw new BusinessException(40900, "AI replenishment draft approval is not enabled for this store.");
        }
        long vendorId = tenant.vendorId();
        long outletId = tenant.requireOutletId();
        if (actor == null || actor.id() == null) throw new BusinessException(40100, "Unauthorized");
        String requestId = trimToNull(rawRequestId);
        if (requestId == null || requestId.length() > 200) {
            throw new BusinessException(40010, "A valid request id is required.");
        }
        if (request == null || request.supplierId() == null || request.supplierId() <= 0) {
            throw new BusinessException(40010, "Choose a supplier for this draft RFQ.");
        }
        String origin = trimToNull(request.origin());
        if (!ORIGIN.equals(origin)) {
            throw new BusinessException(40010, "This approval flow only accepts approved AI replenishment handoffs.");
        }
        String recommendationId = trimToNull(request.recommendationId());
        if (recommendationId == null || recommendationId.length() > 128) {
            throw new BusinessException(40010, "An AI recommendation identifier is required.");
        }
        String previewSha = trimToNull(request.previewSha256());
        if (previewSha != null && !previewSha.matches("[0-9a-f]{64}")) {
            throw new BusinessException(40010, "The preview checksum is not valid.");
        }
        if (request.lines() == null || request.lines().isEmpty()) {
            throw new BusinessException(40010, "Keep at least one product with a quantity above zero.");
        }
        if (request.lines().size() > MAX_LINES) {
            throw new BusinessException(40010, "A draft RFQ can contain at most " + MAX_LINES + " lines.");
        }
        int coverageDays = request.coverageDays() == null ? 21 : Math.min(Math.max(request.coverageDays(), 1), 180);
        String requestHash = requestHash(vendorId, outletId, origin, recommendationId, previewSha,
                request.supplierId(), coverageDays, request.lines());
        ApprovalRow existing = findExisting(vendorId, requestId);
        if (existing != null) {
            if (!existing.requestHash().equals(requestHash)) {
                throw new BusinessException(40900,
                        "This request id was already used for a different draft RFQ. Refresh before approving again.");
            }
            return replay(existing, requestId, null);
        }

        nativePosGate.requireEnabled();
        RetailReplenishmentHandoffDtos.Preview preview =
                retailShadow.handoffPreview(vendorId, outletId, recommendationId);
        if (RetailReplenishmentHandoffDtos.STATE_APPROVAL_REQUIRED.equals(preview.state())) {
            RetailShadowService.ApproveOutcome outcome =
                    retailShadow.approveRecommendation(vendorId, recommendationId);
            if (!outcome.ok()) {
                throw new BusinessException(approveErrorCode(outcome.status()),
                        outcome.message() == null || outcome.message().isBlank()
                                ? "AI replenishment approval is temporarily unavailable."
                                : outcome.message());
            }
            preview = retailShadow.handoffPreview(vendorId, outletId, recommendationId);
        }
        if (preview == null || !RetailReplenishmentHandoffDtos.STATE_READY.equals(preview.state())) {
            throw stateError(preview);
        }
        if (!preview.enabled()
                || !"pos-api".equals(preview.executionOwner())
                || !Boolean.TRUE.equals(preview.requiresPosApproval())
                || Boolean.TRUE.equals(preview.transmitted())
                || !Objects.equals(recommendationId, preview.recommendationId())) {
            throw new BusinessException(50210, "AI replenishment handoff is not a draftable POS preview.");
        }
        List<RetailReplenishmentHandoffDtos.Line> handoffLines =
                preview.lines() == null ? List.of() : preview.lines();
        if (handoffLines.isEmpty()) {
            throw new BusinessException(40900, "This recommendation has no draft-eligible lines.");
        }
        if (hasMappingGap(preview, handoffLines)) {
            throw new BusinessException(40900,
                    "Some recommended products or suppliers are not mapped to this store. Resolve the mappings before creating a draft RFQ.");
        }
        String computedHash = ReplenishmentHandoffHash.of(preview);
        if (preview.previewSha256() != null && !preview.previewSha256().equals(computedHash)) {
            throw new BusinessException(50210, "The AI replenishment preview could not be verified.");
        }
        if (previewSha == null || !previewSha.equals(computedHash)) {
            throw new BusinessException(40900,
                    "The AI replenishment preview changed. Review the latest preview and approve it again before creating a draft RFQ.");
        }

        Map<Long, RetailReplenishmentHandoffDtos.Line> handoffByProduct = new HashMap<>();
        for (RetailReplenishmentHandoffDtos.Line line : handoffLines) {
            if (handoffByProduct.put(line.posProductId(), line) != null) {
                throw new BusinessException(50210, "The AI recommendation contains the same POS product twice.");
            }
        }
        boolean supplierHasLine = handoffLines.stream()
                .anyMatch(line -> Objects.equals(line.posSupplierId(), request.supplierId()));
        if (!supplierHasLine) {
            throw new BusinessException(40010, "Choose a supplier from the AI recommendation.");
        }
        Map<Long, ReplenishmentApprovalDtos.LineRequest> requestedByProduct = new LinkedHashMap<>();
        for (ReplenishmentApprovalDtos.LineRequest raw : request.lines()) {
            if (raw == null || raw.productId() == null) {
                throw new BusinessException(40010, "A draft RFQ line is missing its product.");
            }
            if (requestedByProduct.put(raw.productId(), raw) != null) {
                throw new BusinessException(40010, "A draft RFQ cannot contain the same product twice.");
            }
        }
        List<ReplenishmentApprovalDtos.LineView> lines = new ArrayList<>();
        BigDecimal totalUnits = BigDecimal.ZERO;
        String forecastVersion = null;
        String supplierName = null;
        String firstLineName = null;
        for (var entry : requestedByProduct.entrySet()) {
            ReplenishmentApprovalDtos.LineRequest raw = entry.getValue();
            RetailReplenishmentHandoffDtos.Line line = handoffByProduct.get(raw.productId());
            if (line == null) {
                throw new BusinessException(40010, "A draft RFQ line is not in the current AI recommendation.");
            }
            if (!Objects.equals(line.posSupplierId(), request.supplierId())) {
                throw new BusinessException(40010, "Every line in a draft RFQ must belong to the selected supplier.");
            }
            if (raw.quantity() == null || raw.quantity().signum() <= 0
                    || raw.quantity().compareTo(MAX_QUANTITY) > 0) {
                throw new BusinessException(40010, "Enter quantities above zero and no more than 100,000.");
            }
            BigDecimal suggested = wholeUnits(line);
            if (raw.quantity().compareTo(suggested) != 0) {
                throw new BusinessException(40010,
                        "AI recommendation quantities cannot be changed. Deselect the line instead.");
            }
            BigDecimal unitCost = parseUnitCost(line);
            String reason = trimToNull(raw.reason());
            if (reason == null) {
                reason = defaultReason(recommendationId, line, suggested);
            }
            if (reason.length() > MAX_REASON) reason = reason.substring(0, MAX_REASON);
            if (forecastVersion == null) forecastVersion = limit(trimToNull(line.forecastModel()), 64);
            if (supplierName == null) supplierName = limit(trimToNull(line.supplierName()), 200);
            if (firstLineName == null) firstLineName = limit(trimToNull(line.name()), 100);
            lines.add(new ReplenishmentApprovalDtos.LineView(
                    line.posProductId(), line.name(), line.skuId(),
                    suggested.stripTrailingZeros(), raw.quantity().stripTrailingZeros(), unitCost, reason));
            totalUnits = totalUnits.add(raw.quantity());
        }
        if (supplierName == null) supplierName = "Supplier " + request.supplierId();
        if (firstLineName == null) firstLineName = "AI replenishment";

        // Serialise concurrent approvals for the same recommendation/supplier/checksum,
        // then re-check so a second request can only replay the created draft RFQ.
        String lockKey = "ai-repl-handoff|" + vendorId + "|" + origin + "|" + recommendationId + "|"
                + computedHash + "|" + request.supplierId();
        jdbc.query("SELECT pg_advisory_xact_lock(hashtext(?))", (java.sql.ResultSet rs) -> {
            rs.next();
            return (Object) null;
        }, lockKey);
        existing = findExisting(vendorId, requestId);
        if (existing != null) {
            if (!existing.requestHash().equals(requestHash)) {
                throw new BusinessException(40900,
                        "This request id was already used for a different draft RFQ. Refresh before approving again.");
            }
            return replay(existing, requestId, null);
        }
        ApprovalRow alreadyDrafted = findExistingHandoff(vendorId, origin, recommendationId, computedHash,
                request.supplierId());
        if (alreadyDrafted != null) {
            log.info("Replaying AI replenishment handoff vendorId={} outletId={} requestId={} orderId={} recommendationId={}",
                    vendorId, outletId, requestId, alreadyDrafted.purchaseOrderId(), recommendationId);
            return replay(alreadyDrafted, requestId,
                    "A draft RFQ was already created from this AI recommendation for this supplier.");
        }

        LocalDate businessDate = businessTimezone.today(vendorId);
        Instant now = Instant.now();
        String invoiceNumber = "REPLAI-" + INVOICE_TIME.format(now) + "-"
                + String.format("%04x", ThreadLocalRandom.current().nextInt(0x10000));
        CreateOrderRequest orderRequest = new CreateOrderRequest();
        orderRequest.setFromId(request.supplierId());
        orderRequest.setToId(outletId);
        orderRequest.setOrderDate(businessDate);
        orderRequest.setInvoiceNumber(invoiceNumber);
        orderRequest.setReference(limit("AI replenishment " + recommendationId, 100));
        orderRequest.setNotes("AI replenishment draft RFQ approved by " + approvedByName(actor));
        orderRequest.setInternalNotes("Server-approved AI_V2 replenishment draft; recommendation "
                + recommendationId + "; handoff " + computedHash
                + "; asOf " + (preview.asOf() == null ? "" : preview.asOf())
                + "; forecast " + (forecastVersion == null ? "" : forecastVersion));
        List<ReceiveLineRequest> orderLines = new ArrayList<>();
        for (ReplenishmentApprovalDtos.LineView line : lines) {
            ReceiveLineRequest orderLine = new ReceiveLineRequest();
            orderLine.setProductId(line.productId());
            orderLine.setQuantity(line.orderedQuantity());
            orderLine.setUnitPrice(BigDecimal.ZERO);
            orderLine.setCaseQuantity(BigDecimal.ONE);
            orderLine.setDescription(line.reason());
            orderLines.add(orderLine);
        }
        orderRequest.setLines(orderLines);
        Order created = orderService.create(orderRequest);
        String createdName = limit(created.getInvoiceNumber() == null ? invoiceNumber : created.getInvoiceNumber(), 128);
        String linesJson = json(lines);
        jdbc.update("""
                INSERT INTO ai_replenishment_approval
                  (vendor_id, outlet_id, request_id, request_hash, approved_by, approved_by_name,
                   coverage_days, forecast_version, model_selection, plan_generated_at, supplier_id,
                   supplier_name, purchase_order_id, purchase_order_name, included_lines, total_units,
                   lines_json, lead_time_acknowledged, lead_time_policy, lead_time_acknowledged_at,
                   lead_time_acknowledged_lines, lead_time_acknowledged_units,
                   origin, recommendation_id, handoff_sha256)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """, vendorId, outletId, requestId, requestHash, actor.id(), approvedByName(actor),
                COVERAGE_DAYS, forecastVersion, "AI_V2_HANDOFF", limit(preview.asOf(), 64),
                request.supplierId(), supplierName, created.getId(), createdName, lines.size(), totalUnits,
                linesJson, false, null, null, 0, BigDecimal.ZERO, ORIGIN, recommendationId, computedHash);
        Long approvalId = jdbc.queryForObject(
                "SELECT id FROM ai_replenishment_approval WHERE vendor_id = ? AND request_id = ?",
                Long.class, vendorId, requestId);
        log.info("AI replenishment draft RFQ approved vendorId={} outletId={} requestId={} orderId={} lines={} approvalId={} recommendationId={}",
                vendorId, outletId, requestId, created.getId(), lines.size(), approvalId, recommendationId);
        return new ReplenishmentApprovalDtos.CreateResponse(
                created.getId(), approvalId == null ? 0L : approvalId, created.getId(), createdName,
                createdName, supplierName, "/orders/" + created.getId() + "/view", true, true, false, null,
                ORIGIN, recommendationId);
    }

    private static boolean hasMappingGap(RetailReplenishmentHandoffDtos.Preview preview,
                                         List<RetailReplenishmentHandoffDtos.Line> lines) {
        List<String> warnings = preview.warnings() == null ? List.of() : preview.warnings();
        if (warnings.contains(RetailReplenishmentHandoffDtos.WARNING_POS_MAPPING_UNAVAILABLE)
                || warnings.contains(RetailReplenishmentHandoffDtos.WARNING_UNMAPPED_PRODUCT_LINES)
                || warnings.contains(RetailReplenishmentHandoffDtos.WARNING_UNMAPPED_SUPPLIER_LINES)) {
            return true;
        }
        for (RetailReplenishmentHandoffDtos.Line line : lines) {
            if (!line.resolved() || line.posProductId() == null || line.posSupplierId() == null
                    || line.supplierId() == null) {
                return true;
            }
        }
        return false;
    }

    private static BigDecimal wholeUnits(RetailReplenishmentHandoffDtos.Line line) {
        Double units = line.suggestedUnits();
        if (units == null || units.isNaN() || units.isInfinite() || units <= 0) {
            throw new BusinessException(40900,
                    "The AI recommendation contains an invalid suggested quantity; refresh and review again.");
        }
        double rounded = Math.rint(units);
        if (Math.abs(units - rounded) > 1e-9 || rounded > MAX_QUANTITY.doubleValue()) {
            throw new BusinessException(40900,
                    "Only whole-unit recommendation lines up to 100,000 units can be drafted.");
        }
        return BigDecimal.valueOf((long) rounded);
    }

    private static BigDecimal parseUnitCost(RetailReplenishmentHandoffDtos.Line line) {
        String cost = trimToNull(line.unitCostExGst());
        if (cost == null) return null;
        try {
            return new BigDecimal(cost).setScale(4, RoundingMode.HALF_UP);
        } catch (NumberFormatException error) {
            throw new BusinessException(40900,
                    "The AI recommendation contains invalid cost data; refresh and review again.");
        }
    }

    private static String defaultReason(String recommendationId, RetailReplenishmentHandoffDtos.Line line,
                                        BigDecimal quantity) {
        StringBuilder reason = new StringBuilder("AI replenishment ").append(recommendationId).append(": ")
                .append(line.name() == null ? line.skuId() : line.name())
                .append(" — order ").append(quantity.toPlainString()).append(" units");
        if (line.risk() != null && !line.risk().isBlank()) reason.append("; risk ").append(line.risk());
        if (line.dataQuality() != null && !line.dataQuality().isBlank()) {
            reason.append("; data ").append(line.dataQuality());
        }
        if (line.policyVersion() != null && !line.policyVersion().isBlank()) {
            reason.append("; policy ").append(line.policyVersion());
        }
        return reason.toString();
    }

    private static BusinessException stateError(RetailReplenishmentHandoffDtos.Preview preview) {
        String state = preview == null ? null : preview.state();
        String message = preview == null ? null : trimToNull(preview.message());
        if (RetailReplenishmentHandoffDtos.STATE_NOT_FOUND.equals(state)) {
            return new BusinessException(40400, message == null
                    ? "Recommendation was not found for this store." : message);
        }
        if (RetailReplenishmentHandoffDtos.STATE_APPROVAL_REQUIRED.equals(state)) {
            return new BusinessException(40900, message == null
                    ? "The recommendation must be approved before a draft RFQ can be created." : message);
        }
        if (RetailReplenishmentHandoffDtos.STATE_NOT_EXECUTABLE.equals(state)
                || RetailReplenishmentHandoffDtos.STATE_NO_DRAFTABLE_LINES.equals(state)
                || RetailReplenishmentHandoffDtos.STATE_DISABLED.equals(state)) {
            return new BusinessException(40900, message == null
                    ? "The recommendation cannot be drafted for this store." : message);
        }
        return new BusinessException(50210, message == null
                ? "AI replenishment handoff is temporarily unavailable." : message);
    }

    private static int approveErrorCode(int status) {
        if (status == 0) return 50301;
        if (status == 404) return 40400;
        if (status == 409) return 40900;
        return 50210;
    }

    static String requestHash(long vendorId, long outletId, String origin, String recommendationId,
                              String previewSha256, long supplierId, int coverageDays,
                              List<ReplenishmentApprovalDtos.LineRequest> lines) {
        StringBuilder canonical = new StringBuilder();
        canonical.append(vendorId).append('|').append(outletId).append('|').append(origin).append('|')
                .append(recommendationId).append('|').append(previewSha256 == null ? "" : previewSha256)
                .append('|').append(supplierId).append('|').append(coverageDays);
        for (var line : lines) {
            canonical.append('\n').append(line.productId()).append('|')
                    .append(line.quantity() == null ? "" : line.quantity().stripTrailingZeros().toPlainString())
                    .append('|')
                    .append(trimToNull(line.reason()) == null ? "" : trimToNull(line.reason()));
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonical.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception error) {
            throw new IllegalStateException("Could not hash AI replenishment approval request.", error);
        }
    }

    private ApprovalRow findExisting(long vendorId, String requestId) {
        List<ApprovalRow> matches = jdbc.query("""
                SELECT id, request_hash, approved_by_name, coverage_days, forecast_version, model_selection,
                       plan_generated_at, supplier_id, supplier_name, purchase_order_id, purchase_order_name,
                       included_lines, total_units, lines_json, lead_time_acknowledged, lead_time_policy,
                       lead_time_acknowledged_at, lead_time_acknowledged_lines, lead_time_acknowledged_units,
                       created_at, origin, recommendation_id, handoff_sha256
                FROM ai_replenishment_approval WHERE vendor_id = ? AND request_id = ?
                """, (rs, rowNum) -> row(
                rs.getLong("id"), rs.getString("request_hash"), rs.getString("approved_by_name"),
                rs.getInt("coverage_days"), rs.getString("forecast_version"), rs.getString("model_selection"),
                rs.getString("plan_generated_at"), rs.getLong("supplier_id"), rs.getString("supplier_name"),
                rs.getLong("purchase_order_id"), rs.getString("purchase_order_name"),
                rs.getInt("included_lines"), rs.getBigDecimal("total_units"), rs.getString("lines_json"),
                rs.getBoolean("lead_time_acknowledged"), rs.getString("lead_time_policy"),
                rs.getTimestamp("lead_time_acknowledged_at") == null ? null
                        : rs.getTimestamp("lead_time_acknowledged_at").toInstant().toString(),
                rs.getInt("lead_time_acknowledged_lines"), rs.getBigDecimal("lead_time_acknowledged_units"),
                rs.getTimestamp("created_at").toInstant().toString(),
                rs.getString("origin"), rs.getString("recommendation_id"), rs.getString("handoff_sha256")),
                vendorId, requestId);
        return matches.isEmpty() ? null : matches.getFirst();
    }

    private ApprovalRow findExistingHandoff(long vendorId, String origin, String recommendationId,
                                            String handoffSha256, long supplierId) {
        String legacyOrigin = POS_ORIGIN;
        List<ApprovalRow> matches = jdbc.query("""
                SELECT id, request_hash, approved_by_name, coverage_days, forecast_version, model_selection,
                       plan_generated_at, supplier_id, supplier_name, purchase_order_id, purchase_order_name,
                       included_lines, total_units, lines_json, lead_time_acknowledged, lead_time_policy,
                       lead_time_acknowledged_at, lead_time_acknowledged_lines, lead_time_acknowledged_units,
                       created_at, origin, recommendation_id, handoff_sha256
                FROM ai_replenishment_approval
                WHERE vendor_id = ? AND origin = ? AND recommendation_id = ? AND handoff_sha256 = ? AND supplier_id = ?
                ORDER BY created_at ASC, id ASC
                LIMIT 1
                """, (rs, rowNum) -> row(
                rs.getLong("id"), rs.getString("request_hash"), rs.getString("approved_by_name"),
                rs.getInt("coverage_days"), rs.getString("forecast_version"), rs.getString("model_selection"),
                rs.getString("plan_generated_at"), rs.getLong("supplier_id"), rs.getString("supplier_name"),
                rs.getLong("purchase_order_id"), rs.getString("purchase_order_name"),
                rs.getInt("included_lines"), rs.getBigDecimal("total_units"), rs.getString("lines_json"),
                rs.getBoolean("lead_time_acknowledged"), rs.getString("lead_time_policy"),
                rs.getTimestamp("lead_time_acknowledged_at") == null ? null
                        : rs.getTimestamp("lead_time_acknowledged_at").toInstant().toString(),
                rs.getInt("lead_time_acknowledged_lines"), rs.getBigDecimal("lead_time_acknowledged_units"),
                rs.getTimestamp("created_at").toInstant().toString(),
                rs.getString("origin"), rs.getString("recommendation_id"), rs.getString("handoff_sha256")),
                vendorId, origin, recommendationId, handoffSha256, supplierId);
        return matches.isEmpty() ? null : matches.getFirst();
    }

    private ReplenishmentApprovalDtos.CreateResponse replay(ApprovalRow row, String requestId, String warning) {
        log.info("Replaying AI replenishment approval requestId={} orderId={}", requestId, row.purchaseOrderId());
        return new ReplenishmentApprovalDtos.CreateResponse(
                row.purchaseOrderId(), row.id(), row.purchaseOrderId(), row.purchaseOrderName(),
                row.purchaseOrderName(), row.supplierName(), "/orders/" + row.purchaseOrderId() + "/view",
                true, true, true, warning,
                row.origin() == null ? ORIGIN : row.origin(), row.recommendationId());
    }

    private static ApprovalRow row(long id, String requestHash, String approvedByName, int coverageDays,
                                   String forecastVersion, String modelSelection, String planGeneratedAt,
                                   long supplierId, String supplierName, long purchaseOrderId, String purchaseOrderName,
                                   int includedLines, BigDecimal totalUnits, String linesJson,
                                   boolean leadTimeAcknowledged, String leadTimePolicy, String leadTimeAcknowledgedAt,
                                   int leadTimeAcknowledgedLines, BigDecimal leadTimeAcknowledgedUnits,
                                   String createdAt, String origin, String recommendationId, String handoffSha256) {
        return new ApprovalRow(id, requestHash, approvedByName, coverageDays, forecastVersion, modelSelection,
                planGeneratedAt, supplierId, supplierName, purchaseOrderId, purchaseOrderName, includedLines,
                totalUnits, linesJson, leadTimeAcknowledged, leadTimePolicy, leadTimeAcknowledgedAt,
                leadTimeAcknowledgedLines, leadTimeAcknowledgedUnits, createdAt, origin, recommendationId,
                handoffSha256);
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Could not store replenishment approval lines.", error);
        }
    }

    private static String approvedByName(AuthUser actor) {
        String name = trimToNull(actor.username());
        return name == null ? String.valueOf(actor.id()) : name;
    }

    private static String limit(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private record ApprovalRow(long id, String requestHash, String approvedByName, int coverageDays,
                               String forecastVersion, String modelSelection, String planGeneratedAt,
                               long supplierId, String supplierName, long purchaseOrderId, String purchaseOrderName,
                               int includedLines, BigDecimal totalUnits, String linesJson,
                               boolean leadTimeAcknowledged, String leadTimePolicy, String leadTimeAcknowledgedAt,
                               int leadTimeAcknowledgedLines, BigDecimal leadTimeAcknowledgedUnits,
                               String createdAt, String origin, String recommendationId, String handoffSha256) { }
}
