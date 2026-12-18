package com.orithos.modules.ai.retail;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.common.BusinessException;
import com.orithos.modules.ai.retail.AiReplenishmentDraftDtos.DraftOrder;
import com.orithos.modules.ai.retail.AiReplenishmentDraftDtos.Result;
import com.orithos.modules.ai.retail.RetailShadowDtos.Snapshot;
import com.orithos.modules.order.CreateOrderRequest;
import com.orithos.modules.order.Order;
import com.orithos.modules.order.OrderService;
import com.orithos.modules.order.ReceiveLineRequest;
import com.orithos.security.AuthUser;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Creates native Orithos draft purchase orders from an AI replenishment
 * suggestion, only after a human explicitly approves them.
 *
 * <p>The platform's SHADOW/EXECUTABLE admission is a hard gate: nothing here
 * runs while replenishment is still SHADOW. Only the top 100 eligible lines by
 * value are included, every line must carry a usable landed or Shopfront
 * catalogue cost and resolve to a POS product and supplier, and the user who
 * approves is recorded. The first pilot is additionally capped at a
 * configurable number of supplier purchase orders (10 by default) so the gate
 * opening can be reviewed before the next run. Purchase orders are created
 * OPEN and are never sent to a supplier.
 */
@Service
public class AiReplenishmentDraftService {

    static final int MAX_LINES = 100;
    static final int DEFAULT_MAX_ORDERS = 10;

    private final JdbcTemplate jdbc;
    private final RetailShadowService shadowService;
    private final RetailShadowPosLookup posLookup;
    private final OrderService orderService;
    private final ObjectMapper objectMapper;
    private final int maxOrders;

    public AiReplenishmentDraftService(
            JdbcTemplate jdbc,
            RetailShadowService shadowService,
            RetailShadowPosLookup posLookup,
            OrderService orderService,
            ObjectMapper objectMapper,
            @Value("${app.ai.retail.draft-max-orders:10}") int maxOrders) {
        this.jdbc = jdbc;
        this.shadowService = shadowService;
        this.posLookup = posLookup;
        this.orderService = orderService;
        this.objectMapper = objectMapper;
        this.maxOrders = Math.max(0, maxOrders);
    }

    @Transactional
    public Result create(
            long vendorId,
            long outletId,
            String rawIdempotencyKey,
            String rawRecommendationId,
            AuthUser approver) {
        if (approver == null || approver.id() == null) {
            throw new BusinessException(40100, "Unauthorized");
        }
        String idempotencyKey = trimToNull(rawIdempotencyKey);
        if (idempotencyKey == null || idempotencyKey.length() > 200) {
            throw new BusinessException("A valid Idempotency-Key header is required.");
        }
        String requestedRecommendationId = trimToNull(rawRecommendationId);
        String storeKey = shadowService.tenantFor(vendorId);
        if (storeKey == null) {
            throw new BusinessException(40900, "AI replenishment is not enabled for this store.");
        }

        Existing prior = findExistingByKey(vendorId, idempotencyKey);
        if (prior != null) {
            return replay(prior, requestedRecommendationId);
        }

        Snapshot snapshot = shadowService.snapshot(vendorId, outletId, true);
        if (!snapshot.enabled() || !RetailShadowDtos.STATE_READY.equals(snapshot.state())
                || snapshot.replenishment() == null) {
            throw new BusinessException(40900, "AI replenishment suggestions are not available right now.");
        }
        String mode = snapshot.modeOf("replenishment");
        if (!"EXECUTABLE".equals(mode)) {
            throw new BusinessException(40900,
                    "AI replenishment is " + mode
                            + "; draft PO creation opens after the 28-day inventory gate.");
        }
        String recommendationId = trimToNull(snapshot.replenishment().recommendationId());
        if (recommendationId == null) {
            throw new BusinessException(40900, "The AI suggestion has no recommendation id.");
        }
        if (requestedRecommendationId != null && !requestedRecommendationId.equals(recommendationId)) {
            throw new BusinessException(40900,
                    "The AI recommendation has changed. Refresh and review it again.");
        }

        List<RetailShadowDtos.Line> lines = snapshot.replenishment().lines();
        Set<String> skuIds = new LinkedHashSet<>();
        Set<String> supplierSourceIds = new LinkedHashSet<>();
        for (RetailShadowDtos.Line line : lines) {
            if (line.skuId() != null && !line.skuId().isBlank()) {
                skuIds.add(line.skuId());
            }
            if (line.supplierId() != null && !line.supplierId().isBlank()) {
                supplierSourceIds.add(line.supplierId());
            }
        }
        Map<String, Long> supplierIdBySource = posLookup.supplierIds(
                outletId, storeKey, List.copyOf(supplierSourceIds));
        Set<String> activeMarks = activeMarks(outletId, storeKey, List.copyOf(skuIds));

        Selection selection = select(lines, supplierIdBySource, activeMarks, maxOrders);
        int skippedByOrderLimit = selection.skippedByOrderLimit();
        int skippedNoCost = selection.skippedNoCost();
        int skippedUnmapped = selection.skippedUnmapped();
        int skippedMarked = selection.skippedMarked();
        int skippedNotDraftable = selection.skippedNotDraftable();
        int skippedByLimit = selection.skippedByLimit();
        List<Candidate> selected = selection.selected();
        if (selected.isEmpty()) {
            throw new BusinessException(40900,
                    "No draft-eligible lines: " + skippedNoCost + " without a usable cost, "
                            + skippedUnmapped + " without POS product/supplier mapping, "
                            + skippedMarked + " marked, " + skippedNotDraftable + " not draftable, "
                            + skippedByOrderLimit + " excluded by the first-pilot order limit.");
        }

        Map<Long, List<Candidate>> grouped = new LinkedHashMap<>();
        for (Candidate candidate : selected) {
            grouped.computeIfAbsent(candidate.supplierId(), ignored -> new ArrayList<>()).add(candidate);
        }
        BigDecimal totalUnits = BigDecimal.ZERO;
        BigDecimal totalValue = BigDecimal.ZERO;
        for (Candidate candidate : selected) {
            totalUnits = totalUnits.add(BigDecimal.valueOf(candidate.units()));
            totalValue = totalValue.add(candidate.value());
        }

        String asOf = snapshot.replenishment().asOf() == null ? snapshot.asOf() : snapshot.replenishment().asOf();
        LocalDate orderDate = parseDate(asOf);
        if (orderDate == null) {
            orderDate = LocalDate.now(ZoneId.of("Australia/Melbourne"));
            asOf = orderDate.toString();
        }
        String requestHash = hash(vendorId + "|" + outletId + "|" + recommendationId);
        String approvedByName = approver.username() == null ? String.valueOf(approver.id()) : approver.username();
        String pilotLimit = maxOrders > 0 ? "; first pilot max " + maxOrders + " purchase orders" : "";
        int inserted = jdbc.update("""
                INSERT INTO ai_replenishment_draft
                  (vendor_id, outlet_id, store_key, recommendation_id, idempotency_key, request_hash,
                   approved_by, approved_by_name, included_lines, supplier_count, total_units,
                   total_value_ex_gst, purchase_order_ids)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)
                ON CONFLICT DO NOTHING
                """,
                vendorId, outletId, storeKey, recommendationId, idempotencyKey, requestHash,
                approver.id(), approvedByName, selected.size(), grouped.size(), totalUnits,
                totalValue, "[]");
        if (inserted == 0) {
            Existing raced = findExistingByKey(vendorId, idempotencyKey);
            if (raced != null) {
                return replay(raced, recommendationId);
            }
            Existing sameRecommendation = findExistingByRecommendation(vendorId, outletId, recommendationId);
            if (sameRecommendation != null) {
                return replay(sameRecommendation, recommendationId);
            }
            throw new BusinessException(40900, "This draft was already requested; retry shortly.");
        }

        List<DraftOrder> orders = new ArrayList<>();
        List<String> purchaseOrderIds = new ArrayList<>();
        for (Map.Entry<Long, List<Candidate>> entry : grouped.entrySet()) {
            Long supplierId = entry.getKey();
            List<Candidate> supplierLines = entry.getValue();
            CreateOrderRequest request = new CreateOrderRequest();
            request.setFromId(supplierId);
            request.setToId(outletId);
            request.setOrderDate(orderDate);
            request.setInvoiceNumber(invoiceNumber(asOf, recommendationId, supplierId));
            request.setReference("AI replenishment " + asOf);
            request.setNotes("AI draft recommendation " + recommendationId);
            request.setInternalNotes("Approved by " + approvedByName
                    + "; cost_source=LANDED or SHOPFRONT catalogue; top " + MAX_LINES + " by value"
                    + pilotLimit + "; not sent. Recommendation " + recommendationId + ".");
            request.setLines(supplierLines.stream().map(AiReplenishmentDraftService::toLine).toList());
            Order created = orderService.create(request);
            String supplierName = supplierName(supplierLines.getFirst().line());
            orders.add(new DraftOrder(
                    created.getId(),
                    created.getInvoiceNumber(),
                    supplierId,
                    supplierName,
                    supplierLines.size(),
                    created.getTotalCost() == null ? "0" : created.getTotalCost().toPlainString()));
            purchaseOrderIds.add(String.valueOf(created.getId()));
        }

        List<String> messages = new ArrayList<>();
        messages.add("Created " + orders.size() + " OPEN draft purchase order(s); nothing was sent to a supplier.");
        if (skippedByLimit > 0) {
            messages.add(skippedByLimit + " lower-value line(s) excluded by the top-100 draft limit.");
        }
        if (skippedByOrderLimit > 0) {
            messages.add(skippedByOrderLimit + " line(s) from lower-value supplier groups excluded by the "
                    + maxOrders + "-purchase-order first-pilot limit.");
        }
        if (skippedNoCost > 0) {
            messages.add(skippedNoCost + " line(s) excluded: no usable cost.");
        }
        if (skippedUnmapped > 0) {
            messages.add(skippedUnmapped + " line(s) excluded: POS product or supplier mapping is missing.");
        }
        if (skippedMarked > 0) {
            messages.add(skippedMarked + " line(s) excluded: already marked Ordered or Ignored.");
        }
        if (skippedNotDraftable > 0) {
            messages.add(skippedNotDraftable + " line(s) excluded: not draftable.");
        }

        Result result = new Result(
                recommendationId,
                idempotencyKey,
                "COMPLETED",
                asOf,
                approvedByName,
                Instant.now().toString(),
                false,
                selected.size(),
                orders.size(),
                totalUnits.doubleValue(),
                totalValue.toPlainString(),
                skippedByLimit,
                skippedByOrderLimit,
                skippedNoCost,
                skippedUnmapped,
                skippedMarked,
                skippedNotDraftable,
                List.copyOf(orders),
                List.copyOf(messages));
        String responseJson = writeJson(result);
        jdbc.update("""
                UPDATE ai_replenishment_draft
                SET purchase_order_ids=?, response_json=?, completed_at=CURRENT_TIMESTAMP
                WHERE vendor_id=? AND idempotency_key=?
                """,
                writeJson(purchaseOrderIds), responseJson, vendorId, idempotencyKey);
        return result;
    }

    private Result replay(Existing existing, String requestedRecommendationId) {
        if (requestedRecommendationId != null
                && !requestedRecommendationId.equals(existing.recommendationId())) {
            throw new BusinessException(40900,
                    "Idempotency-Key was already used for a different AI recommendation.");
        }
        if (existing.responseJson() == null || existing.responseJson().isBlank()) {
            throw new BusinessException(40900, "This draft is still being created; retry shortly.");
        }
        try {
            return objectMapper.readValue(existing.responseJson(), Result.class).replayed(true);
        } catch (Exception error) {
            throw new IllegalStateException("Stored AI replenishment draft is unreadable", error);
        }
    }

    /**
     * Applies the execution policy, keeps the top 100 lines by value and, for a
     * limited first pilot, the top supplier groups.
     * Kept separate from the database and HTTP work so the policy is testable.
     */
    static Selection select(
            List<RetailShadowDtos.Line> lines,
            Map<String, Long> supplierIdBySource,
            Set<String> activeMarks,
            int maxOrders) {
        int skippedNoCost = 0;
        int skippedUnmapped = 0;
        int skippedMarked = 0;
        int skippedNotDraftable = 0;
        List<Candidate> candidates = new ArrayList<>();
        for (RetailShadowDtos.Line line : lines) {
            if (!"REORDER".equals(line.status())) {
                continue;
            }
            double units = line.suggestedUnits() == null ? 0d : line.suggestedUnits();
            if (units <= 0d) {
                continue;
            }
            if (!line.draftAllowed()) {
                skippedNotDraftable++;
                continue;
            }
            String skuId = line.skuId();
            if (skuId == null || skuId.isBlank()) {
                skippedUnmapped++;
                continue;
            }
            if (activeMarks.contains(skuId)) {
                skippedMarked++;
                continue;
            }
            if (!isShopfrontCostSource(line.costSource())) {
                skippedNoCost++;
                continue;
            }
            BigDecimal unitCost = decimal(line.unitCostExGst());
            if (unitCost == null || unitCost.signum() <= 0) {
                skippedNoCost++;
                continue;
            }
            Long posProductId = line.posProductId();
            Long supplierId = line.supplierId() == null ? null : supplierIdBySource.get(line.supplierId());
            if (posProductId == null || supplierId == null) {
                skippedUnmapped++;
                continue;
            }
            BigDecimal value = decimal(line.orderValueExGst());
            if (value == null || value.signum() < 0) {
                value = unitCost.multiply(BigDecimal.valueOf(units));
            }
            candidates.add(new Candidate(line, posProductId, supplierId, units, unitCost, value));
        }
        candidates.sort(Comparator
                .comparing(Candidate::value, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(candidate -> candidate.line().skuId(), Comparator.nullsLast(String::compareTo)));
        int skippedByLimit = Math.max(0, candidates.size() - MAX_LINES);
        List<Candidate> selected = candidates.size() > MAX_LINES
                ? List.copyOf(candidates.subList(0, MAX_LINES))
                : List.copyOf(candidates);
        int skippedByOrderLimit = 0;
        if (maxOrders > 0) {
            Map<Long, List<Candidate>> groups = new LinkedHashMap<>();
            for (Candidate candidate : selected) {
                groups.computeIfAbsent(candidate.supplierId(), ignored -> new ArrayList<>()).add(candidate);
            }
            if (groups.size() > maxOrders) {
                List<Long> orderedSuppliers = groups.entrySet().stream()
                        .sorted(Comparator
                                .comparing((Map.Entry<Long, List<Candidate>> entry) -> sumValue(entry.getValue()),
                                        Comparator.reverseOrder())
                                .thenComparing(Map.Entry::getKey))
                        .map(Map.Entry::getKey)
                        .toList();
                Set<Long> keptSuppliers = new LinkedHashSet<>(orderedSuppliers.subList(0, maxOrders));
                List<Candidate> afterOrderLimit = new ArrayList<>();
                for (Candidate candidate : selected) {
                    if (keptSuppliers.contains(candidate.supplierId())) {
                        afterOrderLimit.add(candidate);
                    } else {
                        skippedByOrderLimit++;
                    }
                }
                selected = List.copyOf(afterOrderLimit);
            }
        }
        return new Selection(selected, skippedByLimit, skippedByOrderLimit, skippedNoCost, skippedUnmapped,
                skippedMarked, skippedNotDraftable);
    }

    private Set<String> activeMarks(long outletId, String storeKey, List<String> skuIds) {
        if (skuIds.isEmpty()) {
            return Set.of();
        }
        String placeholders = String.join(",", java.util.Collections.nCopies(skuIds.size(), "?"));
        List<Object> args = new ArrayList<>();
        args.add(outletId);
        args.add(storeKey);
        args.addAll(skuIds);
        try {
            return Set.copyOf(jdbc.queryForList(
                    "SELECT sku_id FROM ai_replenishment_mark "
                            + "WHERE outlet_id=? AND store_key=? AND cleared_at IS NULL "
                            + "AND (expires_at IS NULL OR expires_at > CURRENT_TIMESTAMP) "
                            + "AND sku_id IN (" + placeholders + ")",
                    String.class,
                    args.toArray()));
        } catch (RuntimeException error) {
            return Set.of();
        }
    }

    private Existing findExistingByKey(long vendorId, String idempotencyKey) {
        return findExisting(
                "SELECT recommendation_id, response_json FROM ai_replenishment_draft "
                        + "WHERE vendor_id=? AND idempotency_key=?",
                vendorId, idempotencyKey);
    }

    private Existing findExistingByRecommendation(long vendorId, long outletId, String recommendationId) {
        return findExisting(
                "SELECT recommendation_id, response_json FROM ai_replenishment_draft "
                        + "WHERE vendor_id=? AND outlet_id=? AND recommendation_id=?",
                vendorId, outletId, recommendationId);
    }

    private Existing findExisting(String sql, Object... args) {
        List<Existing> rows = jdbc.query(sql,
                (rs, rowNumber) -> new Existing(
                        rs.getString("recommendation_id"),
                        rs.getString("response_json")),
                args);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception error) {
            throw new IllegalStateException("Could not store the AI replenishment draft", error);
        }
    }

    private static ReceiveLineRequest toLine(Candidate candidate) {
        ReceiveLineRequest line = new ReceiveLineRequest();
        line.setProductId(candidate.posProductId());
        line.setQuantity(BigDecimal.valueOf(candidate.units()));
        line.setUnitPrice(candidate.unitCost());
        line.setCaseQuantity(BigDecimal.ONE);
        line.setDescription("AI suggestion " + candidate.line().skuId());
        return line;
    }

    private static String supplierName(RetailShadowDtos.Line line) {
        if (line.posSupplierName() != null && !line.posSupplierName().isBlank()) {
            return line.posSupplierName();
        }
        if (line.supplierName() != null && !line.supplierName().isBlank()) {
            return line.supplierName();
        }
        return "Supplier " + line.supplierId();
    }

    private static String invoiceNumber(String asOf, String recommendationId, Long supplierId) {
        String compactDate = asOf.replace("-", "");
        String suffix = recommendationId.length() > 8
                ? recommendationId.substring(recommendationId.length() - 8)
                : recommendationId;
        return "AI-" + compactDate + "-" + suffix + "-" + supplierId;
    }

    private static boolean isShopfrontCostSource(String costSource) {
        if (costSource == null) {
            return false;
        }
        String source = costSource.trim().toUpperCase(Locale.ROOT);
        return source.startsWith("LANDED")
                || source.startsWith("CATALOGUE")
                || source.startsWith("SHOPFRONT");
    }

    private static BigDecimal sumValue(List<Candidate> candidates) {
        BigDecimal total = BigDecimal.ZERO;
        for (Candidate candidate : candidates) {
            if (candidate.value() != null) {
                total = total.add(candidate.value());
            }
        }
        return total;
    }

    private static BigDecimal decimal(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return new BigDecimal(value.trim());
        } catch (NumberFormatException error) {
            return null;
        }
    }

    private static LocalDate parseDate(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(value.substring(0, Math.min(10, value.length())));
        } catch (RuntimeException error) {
            return null;
        }
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String hash(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException("Could not hash the AI replenishment draft", error);
        }
    }

    record Candidate(
            RetailShadowDtos.Line line,
            Long posProductId,
            Long supplierId,
            double units,
            BigDecimal unitCost,
            BigDecimal value) { }

    record Selection(
            List<Candidate> selected,
            int skippedByLimit,
            int skippedByOrderLimit,
            int skippedNoCost,
            int skippedUnmapped,
            int skippedMarked,
            int skippedNotDraftable) { }

    private record Existing(String recommendationId, String responseJson) { }
}
