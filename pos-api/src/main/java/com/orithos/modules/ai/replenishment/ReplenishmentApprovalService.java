package com.orithos.modules.ai.replenishment;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.common.BusinessException;
import com.orithos.common.BusinessTimezoneService;
import com.orithos.config.NativePosGate;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.order.CreateOrderRequest;
import com.orithos.modules.order.Order;
import com.orithos.modules.order.OrderService;
import com.orithos.modules.order.ReceiveLineRequest;
import com.orithos.security.AuthUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Creates the single native draft RFQ flow and records who approved which
 * forecast suggestion. This replaces the browser-only recent-RFQ log without
 * changing the order ledger: the created row is still an OPEN Orithos order.
 */
@Service
public class ReplenishmentApprovalService {
    private static final Logger log = LoggerFactory.getLogger(ReplenishmentApprovalService.class);
    private static final int MAX_LINES = 100;
    private static final BigDecimal MAX_QUANTITY = new BigDecimal("100000");
    private static final int MAX_REASON = 1000;
    public static final String LEAD_TIME_POLICY = "COVERAGE_ONLY_WHEN_LEAD_TIME_UNCONFIRMED";
    private static final DateTimeFormatter INVOICE_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
            .withZone(ZoneId.of("Australia/Melbourne"));

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final OrderService orderService;
    private final ReplenishmentWorkspaceService workspaceService;
    private final PurchaseDraftGate purchaseDraftGate;
    private final NativePosGate nativePosGate;
    private final BusinessTimezoneService businessTimezone;

    public ReplenishmentApprovalService(
            JdbcTemplate jdbc,
            ObjectMapper objectMapper,
            OrderService orderService,
            ReplenishmentWorkspaceService workspaceService,
            PurchaseDraftGate purchaseDraftGate,
            NativePosGate nativePosGate,
            BusinessTimezoneService businessTimezone) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.orderService = orderService;
        this.workspaceService = workspaceService;
        this.purchaseDraftGate = purchaseDraftGate;
        this.nativePosGate = nativePosGate;
        this.businessTimezone = businessTimezone;
    }

    @Transactional
    public ReplenishmentApprovalDtos.CreateResponse create(
            TenantContext tenant, AuthUser actor, String rawRequestId, String host,
            ReplenishmentApprovalDtos.CreateRequest request) {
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
        if (origin != null && !"POS_V1".equals(origin)) {
            throw new BusinessException(40010, "This approval flow only accepts POS replenishment suggestions.");
        }
        if (request.lines() == null || request.lines().isEmpty()) {
            throw new BusinessException(40010, "Keep at least one product with a quantity above zero.");
        }
        if (request.lines().size() > MAX_LINES) {
            throw new BusinessException(40010, "A draft RFQ can contain at most " + MAX_LINES + " lines.");
        }
        int coverageDays = request.coverageDays() == null ? 21 : Math.min(Math.max(request.coverageDays(), 1), 180);
        String requestHash = requestHash(vendorId, outletId, request.supplierId(), coverageDays, request.lines(),
                request.acknowledgeMissingLeadTime());
        ApprovalRow existing = findExisting(vendorId, requestId);
        if (existing != null) {
            if (!existing.requestHash().equals(requestHash)) {
                throw new BusinessException(40900,
                        "This request id was already used for a different draft RFQ. Refresh before approving again.");
            }
            return replay(existing, requestId);
        }

        nativePosGate.requireEnabled();
        boolean hostDraftEnabled = purchaseDraftGate.draftEnabledForHost(host);
        ReplenishmentWorkspaceView plan = workspaceService.plan(
                tenant, coverageDays, false, hostDraftEnabled, false);
        if (!plan.purchaseWorkflow().draftEnabled()) {
            String reason = trimToNull(plan.purchaseWorkflow().disabledReason());
            throw new BusinessException(40900,
                    reason == null ? "Draft RFQ creation is not available for this store." : reason);
        }
        Map<Long, ReplenishmentWorkspaceView.ReplenishmentWorkspaceProduct> byId = new HashMap<>();
        for (var product : plan.products()) byId.put(product.id(), product);
        List<ReplenishmentApprovalDtos.LineView> lines = new ArrayList<>();
        BigDecimal totalUnits = BigDecimal.ZERO;
        int acknowledgedLeadTimeLines = 0;
        BigDecimal acknowledgedLeadTimeUnits = BigDecimal.ZERO;
        java.util.Set<Long> seenProducts = new java.util.HashSet<>();
        for (ReplenishmentApprovalDtos.LineRequest raw : request.lines()) {
            if (raw == null || raw.productId() == null) {
                throw new BusinessException(40010, "A draft RFQ line is missing its product.");
            }
            if (!seenProducts.add(raw.productId())) {
                throw new BusinessException(40010, "A draft RFQ cannot contain the same product twice.");
            }
            var product = byId.get(raw.productId());
            if (product == null) {
                throw new BusinessException(40010, "A draft RFQ line is not in the current replenishment plan.");
            }
            if (product.supplierId() == null || !Objects.equals(product.supplierId(), request.supplierId())) {
                throw new BusinessException(40010, "Every line in a draft RFQ must belong to the selected supplier.");
            }
            if (raw.quantity() == null || raw.quantity().signum() <= 0 || raw.quantity().compareTo(MAX_QUANTITY) > 0) {
                throw new BusinessException(40010, "Enter quantities above zero and no more than 100,000.");
            }
            String reason = trimToNull(raw.reason());
            if (reason == null) reason = trimToNull(product.reason());
            if (reason == null) reason = "Replenishment draft RFQ";
            if (reason.length() > MAX_REASON) reason = reason.substring(0, MAX_REASON);
            BigDecimal suggested = BigDecimal.valueOf(product.suggestedQuantity());
            if (raw.quantity().compareTo(suggested) != 0 && trimToNull(raw.reason()) == null) {
                throw new BusinessException(40010, "Explain each quantity change so the approval audit records the decision.");
            }
            BigDecimal unitCost = product.unitCost() == null ? null : BigDecimal.valueOf(product.unitCost());
            if (product.coverageOnlyTarget()) {
                acknowledgedLeadTimeLines++;
                acknowledgedLeadTimeUnits = acknowledgedLeadTimeUnits.add(raw.quantity());
            }
            lines.add(new ReplenishmentApprovalDtos.LineView(
                    product.id(), product.name(), product.sku(), suggested.stripTrailingZeros(),
                    raw.quantity().stripTrailingZeros(), unitCost, reason));
            totalUnits = totalUnits.add(raw.quantity());
        }
        boolean leadTimeAcknowledgementRequired = acknowledgedLeadTimeLines > 0;
        if (leadTimeAcknowledgementRequired && !request.acknowledgeMissingLeadTime()) {
            throw new BusinessException(40900,
                    "Confirm that missing or unconfirmed supplier lead times are excluded from the order target before creating this draft RFQ.");
        }
        boolean leadTimeAcknowledged = leadTimeAcknowledgementRequired && request.acknowledgeMissingLeadTime();

        LocalDate businessDate = businessTimezone.today(vendorId);
        Instant now = Instant.now();
        String invoiceNumber = "REPL-" + INVOICE_TIME.format(now) + "-"
                + String.format("%04x", ThreadLocalRandom.current().nextInt(0x10000));
        CreateOrderRequest orderRequest = new CreateOrderRequest();
        orderRequest.setFromId(request.supplierId());
        orderRequest.setToId(outletId);
        orderRequest.setOrderDate(businessDate);
        orderRequest.setInvoiceNumber(invoiceNumber);
        orderRequest.setReference("Replenishment " + coverageDays + "d");
        orderRequest.setNotes("Replenishment draft RFQ approved by " + approvedByName(actor));
        orderRequest.setInternalNotes("Server-approved replenishment draft; forecast "
                + (plan.forecast().modelVersion() == null ? "" : plan.forecast().modelVersion())
                + "; plan " + plan.generatedAt()
                + (leadTimeAcknowledged
                ? "; missing lead time acknowledged for " + acknowledgedLeadTimeLines
                        + " line(s), " + acknowledgedLeadTimeUnits.stripTrailingZeros().toPlainString()
                        + " units (coverage-only target)"
                : ""));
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
        String supplierName = byId.get(lines.getFirst().productId()).supplierName();
        String linesJson = json(lines);
        jdbc.update("""
                INSERT INTO ai_replenishment_approval
                  (vendor_id, outlet_id, request_id, request_hash, approved_by, approved_by_name,
                   coverage_days, forecast_version, model_selection, plan_generated_at, supplier_id,
                   supplier_name, purchase_order_id, purchase_order_name, included_lines, total_units,
                   lines_json, lead_time_acknowledged, lead_time_policy, lead_time_acknowledged_at,
                   lead_time_acknowledged_lines, lead_time_acknowledged_units)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """, vendorId, outletId, requestId, requestHash, actor.id(), approvedByName(actor),
                coverageDays, plan.forecast().modelVersion(), plan.forecast().modelSelection(), plan.generatedAt(),
                request.supplierId(), supplierName, created.getId(), created.getInvoiceNumber(),
                lines.size(), totalUnits, linesJson, leadTimeAcknowledged,
                leadTimeAcknowledged ? LEAD_TIME_POLICY : null,
                leadTimeAcknowledged ? java.sql.Timestamp.from(now) : null,
                acknowledgedLeadTimeLines, acknowledgedLeadTimeUnits);
        Long approvalId = jdbc.queryForObject(
                "SELECT id FROM ai_replenishment_approval WHERE vendor_id = ? AND request_id = ?",
                Long.class, vendorId, requestId);
        log.info("Replenishment draft RFQ approved vendorId={} outletId={} requestId={} orderId={} lines={} approvalId={}",
                vendorId, outletId, requestId, created.getId(), lines.size(), approvalId);
        return new ReplenishmentApprovalDtos.CreateResponse(
                created.getId(), approvalId == null ? 0L : approvalId, created.getId(),
                created.getInvoiceNumber() == null ? invoiceNumber : created.getInvoiceNumber(),
                created.getInvoiceNumber() == null ? invoiceNumber : created.getInvoiceNumber(),
                supplierName, "/orders/" + created.getId() + "/view", true, true, false, null,
                "POS_V1", null);
    }

    public List<ReplenishmentApprovalDtos.ApprovalView> recent(TenantContext tenant, int requestedLimit) {
        int limit = Math.min(Math.max(requestedLimit, 1), 50);
        List<ApprovalRow> rows = jdbc.query("""
                SELECT id, request_hash, approved_by_name, coverage_days, forecast_version, model_selection,
                       plan_generated_at, supplier_id, supplier_name, purchase_order_id, purchase_order_name,
                       included_lines, total_units, lines_json, lead_time_acknowledged, lead_time_policy,
                       lead_time_acknowledged_at, lead_time_acknowledged_lines, lead_time_acknowledged_units,
                created_at, origin, recommendation_id, handoff_sha256
                FROM ai_replenishment_approval
                WHERE vendor_id = ? AND outlet_id = ?
                ORDER BY created_at DESC, id DESC
                LIMIT ?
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
                tenant.vendorId(), tenant.requireOutletId(), limit);
        List<ReplenishmentApprovalDtos.ApprovalView> result = new ArrayList<>();
        for (ApprovalRow row : rows) result.add(view(row));
        return result;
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

    private ReplenishmentApprovalDtos.CreateResponse replay(ApprovalRow row, String requestId) {
        log.info("Replaying replenishment approval requestId={} orderId={}", requestId, row.purchaseOrderId());
        return new ReplenishmentApprovalDtos.CreateResponse(
                row.purchaseOrderId(), row.id(), row.purchaseOrderId(), row.purchaseOrderName(),
                row.purchaseOrderName(), row.supplierName(), "/orders/" + row.purchaseOrderId() + "/view",
                true, true, true, null, row.origin(), row.recommendationId());
    }

    private ReplenishmentApprovalDtos.ApprovalView view(ApprovalRow row) {
        List<ReplenishmentApprovalDtos.LineView> lines;
        try {
            lines = objectMapper.readValue(row.linesJson(), new TypeReference<List<ReplenishmentApprovalDtos.LineView>>() { });
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Stored replenishment approval lines are unreadable.", error);
        }
        return new ReplenishmentApprovalDtos.ApprovalView(
                row.id(), row.purchaseOrderId(), row.purchaseOrderName(), row.supplierId(), row.supplierName(),
                row.includedLines(), row.totalUnits(), null, row.approvedByName(), row.createdAt(),
                row.coverageDays(), row.forecastVersion(), row.modelSelection(), row.planGeneratedAt(), lines,
                new ReplenishmentApprovalDtos.LeadTimeAcknowledgment(
                        row.leadTimeAcknowledged(), row.leadTimeAcknowledgedLines(), row.leadTimeAcknowledgedUnits(),
                        row.leadTimePolicy(), row.leadTimeAcknowledgedAt()),
                row.origin(), row.recommendationId(), row.handoffSha256());
    }

    private ApprovalRow row(long id, String requestHash, String approvedByName, int coverageDays,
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

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    static String requestHash(long vendorId, long outletId, long supplierId, int coverageDays,
                              List<ReplenishmentApprovalDtos.LineRequest> lines,
                              boolean acknowledgeMissingLeadTime) {
        StringBuilder canonical = new StringBuilder(vendorId + "|" + outletId + "|" + supplierId + "|" + coverageDays);
        for (var line : lines) {
            canonical.append("\n").append(line.productId()).append("|")
                    .append(line.quantity() == null ? "" : line.quantity().stripTrailingZeros().toPlainString()).append("|")
                    .append(trimToNull(line.reason()) == null ? "" : trimToNull(line.reason()));
        }
        // Old hashes are intentionally unchanged when no acknowledgement is requested,
        // so an idempotent retry of a pre-existing approval still replays cleanly.
        if (acknowledgeMissingLeadTime) canonical.append("\nack=").append(LEAD_TIME_POLICY);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonical.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception error) {
            throw new IllegalStateException("Could not hash replenishment approval request.", error);
        }
    }

    private record ApprovalRow(long id, String requestHash, String approvedByName, int coverageDays,
                               String forecastVersion, String modelSelection, String planGeneratedAt,
                               long supplierId, String supplierName, long purchaseOrderId, String purchaseOrderName,
                               int includedLines, BigDecimal totalUnits, String linesJson,
                               boolean leadTimeAcknowledged, String leadTimePolicy, String leadTimeAcknowledgedAt,
                               int leadTimeAcknowledgedLines, BigDecimal leadTimeAcknowledgedUnits,
                               String createdAt, String origin, String recommendationId, String handoffSha256) { }
}
