package com.orithos.modules.ai.retail;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * Pure mapping of retail-platform responses into the dashboard snapshot.
 *
 * <p>The platform contract is JSON with snake_case keys; this class is the only
 * place that knows them. A contract change surfaces as a mapping failure, which
 * the service turns into an explicit {@code UNAVAILABLE} state instead of a
 * half-rendered card.
 */
@Component
public class RetailShadowMapper {

    static final String WARNING_NON_DRAFT = "NON_DRAFT_RECOMMENDATION";
    static final String WARNING_READINESS_UNAVAILABLE = "READINESS_UNAVAILABLE";

    private static final List<String> CAPABILITIES = List.of("forecast", "replenishment", "pricing");
    private static final double DEFAULT_INVENTORY_REQUIRED_DAYS = 28d;
    private static final int DEFAULT_RUN_HISTORY = 7;

    private final ObjectMapper mapper;

    public RetailShadowMapper(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public JsonNode parse(String body) throws RetailShadowMappingException {
        if (body == null || body.isBlank()) {
            throw new RetailShadowMappingException("empty response body");
        }
        try {
            return mapper.readTree(body);
        } catch (Exception error) {
            throw new RetailShadowMappingException("response body is not JSON", error);
        }
    }

    /**
     * @param readinessBody raw readiness payload, or null when that call failed
     * @param recommendationsBody raw recommendations payload; must contain an array
     */
    public RetailShadowDtos.Snapshot map(
            String tenantId,
            String storeId,
            String readinessBody,
            String recommendationsBody,
            int maxLines) throws RetailShadowMappingException {
        JsonNode readiness = readinessBody == null || readinessBody.isBlank() ? null : parse(readinessBody);
        JsonNode recommendations = parse(recommendationsBody);
        JsonNode items = recommendations.path("recommendations");
        if (!items.isArray()) {
            throw new RetailShadowMappingException("recommendations array is missing");
        }

        List<String> warnings = new ArrayList<>();
        if (readiness == null) {
            warnings.add(WARNING_READINESS_UNAVAILABLE);
        }

        JsonNode latestReplenishment = null;
        JsonNode latestPricing = null;
        Map<String, JsonNode> replenishmentRuns = new LinkedHashMap<>();
        boolean sawNonDraft = false;

        for (JsonNode item : items) {
            requireSameScope(item, tenantId, storeId);
            String status = text(item, "status");
            if (status != null && !"DRAFT".equals(status)) {
                sawNonDraft = true;
            }
            String kind = text(item, "kind");
            if ("replenishment".equals(kind)) {
                if (isNewer(item, latestReplenishment)) {
                    latestReplenishment = item;
                }
                String asOf = payloadText(item, "as_of");
                if (asOf != null) {
                    JsonNode previous = replenishmentRuns.get(asOf);
                    if (previous == null || isNewer(item, previous)) {
                        replenishmentRuns.put(asOf, item);
                    }
                }
            } else if ("pricing".equals(kind)) {
                if (isNewer(item, latestPricing)) {
                    latestPricing = item;
                }
            }
        }

        Map<String, RetailShadowDtos.Capability> capabilities = capabilities(readiness);
        RetailShadowDtos.Capability replenishmentCapability = capabilities.get("replenishment");
        if (sawNonDraft
                && (replenishmentCapability == null
                || !"EXECUTABLE".equals(replenishmentCapability.mode()))) {
            warnings.add(WARNING_NON_DRAFT);
        }
        RetailShadowDtos.Metrics metrics = metrics(readiness);
        RetailShadowDtos.Replenishment replenishment =
                latestReplenishment == null ? null : replenishment(latestReplenishment, maxLines);
        RetailShadowDtos.Pricing pricing = latestPricing == null ? null : pricing(latestPricing, maxLines);
        List<RetailShadowDtos.Run> recentRuns = recentRuns(replenishmentRuns);

        String asOf = replenishment != null ? replenishment.asOf()
                : pricing != null ? pricing.asOf() : null;
        String generatedAt = readiness == null ? null : text(readiness, "generated_at");
        if (generatedAt == null) {
            JsonNode newest = latestReplenishment != null ? latestReplenishment : latestPricing;
            generatedAt = newest == null ? null : text(newest, "created_at");
        }

        boolean hasData = replenishment != null || pricing != null;
        return new RetailShadowDtos.Snapshot(
                true,
                hasData ? RetailShadowDtos.STATE_READY : RetailShadowDtos.STATE_NO_DATA,
                null,
                tenantId,
                storeId,
                asOf,
                generatedAt,
                capabilities,
                metrics,
                replenishment,
                pricing,
                recentRuns,
                List.copyOf(new LinkedHashSet<>(warnings)),
                dataGate(readiness));
    }

    /**
     * Map the platform's approved replenishment handoff. The upstream already
     * enforces approval, executable readiness and draft eligibility; this method
     * rejects an unexpected contract shape so POS never acts on a partial payload.
     */
    public RetailReplenishmentHandoffDtos.Preview mapHandoff(
            String tenantId, String storeId, String body) throws RetailShadowMappingException {
        JsonNode root = parse(body);
        if (!"replenishment_draft_handoff_v1".equals(text(root, "schema_version"))) {
            throw new RetailShadowMappingException("replenishment handoff schema_version is unexpected");
        }
        if (!tenantId.equals(text(root, "tenant_id")) || !storeId.equals(text(root, "store_id"))) {
            throw new RetailShadowMappingException("replenishment handoff belongs to another scope");
        }
        if (!"EXECUTABLE".equals(text(root, "readiness_mode"))) {
            throw new RetailShadowMappingException("replenishment handoff is not executable");
        }
        if (!"pos-api".equals(text(root, "execution_owner"))
                || !root.path("requires_pos_approval").asBoolean(false)
                || root.path("transmitted").asBoolean(true)) {
            throw new RetailShadowMappingException("replenishment handoff execution contract is unexpected");
        }
        JsonNode linesNode = root.path("lines");
        if (!linesNode.isArray()) {
            throw new RetailShadowMappingException("replenishment handoff lines array is missing");
        }
        if (root.has("line_count") && root.path("line_count").asInt(-1) != linesNode.size()) {
            throw new RetailShadowMappingException("replenishment handoff line_count does not match lines");
        }
        List<RetailReplenishmentHandoffDtos.Line> lines = new ArrayList<>(linesNode.size());
        for (JsonNode line : linesNode) {
            String skuId = text(line, "sku_id");
            Double suggestedUnits = number(line, "suggested_units");
            if (skuId == null || suggestedUnits == null || suggestedUnits <= 0) {
                throw new RetailShadowMappingException("replenishment handoff line lacks a positive sku/units pair");
            }
            Boolean leadTimeConfirmed = line.has("lead_time_confirmed") && !line.get("lead_time_confirmed").isNull()
                    ? line.get("lead_time_confirmed").asBoolean() : null;
            lines.add(new RetailReplenishmentHandoffDtos.Line(
                    skuId,
                    text(line, "name"),
                    null,
                    text(line, "supplier_id"),
                    null,
                    text(line, "supplier_name"),
                    suggestedUnits,
                    text(line, "unit_cost_ex_gst"),
                    text(line, "order_value_ex_gst"),
                    text(line, "purchase_unit"),
                    number(line, "units_per_purchase_unit"),
                    nullableInteger(line, "lead_time_days"),
                    text(line, "lead_time_source"),
                    leadTimeConfirmed,
                    text(line, "forecast_model"),
                    text(line, "data_quality"),
                    text(line, "risk"),
                    text(line, "policy_version"),
                    strings(line.path("issues")),
                    false));
        }
        return new RetailReplenishmentHandoffDtos.Preview(
                true,
                RetailReplenishmentHandoffDtos.STATE_READY,
                null,
                tenantId,
                storeId,
                text(root, "source_recommendation_id"),
                text(root, "as_of"),
                text(root, "readiness_mode"),
                text(root, "execution_owner"),
                root.path("requires_pos_approval").asBoolean(false),
                root.path("transmitted").asBoolean(false),
                lines.size(),
                List.copyOf(lines),
                List.of(),
                null);
    }

    /**
     * Map the platform's read-only supplier lead-time backlog. An unexpected
     * contract shape is rejected so POS never presents a partial work queue.
     */
    public RetailLeadTimeBacklogDtos.Backlog mapLeadTimeBacklog(
            String tenantId, String storeId, String body) throws RetailShadowMappingException {
        JsonNode root = parse(body);
        if (!"lead_time_backlog_v1".equals(text(root, "reportVersion"))) {
            throw new RetailShadowMappingException("lead time backlog reportVersion is unexpected");
        }
        if (!root.path("readOnly").asBoolean(false)) {
            throw new RetailShadowMappingException("lead time backlog must be read-only");
        }
        if (!tenantId.equals(text(root, "tenantId")) || !storeId.equals(text(root, "storeId"))) {
            throw new RetailShadowMappingException("lead time backlog belongs to another scope");
        }
        JsonNode summaryNode = root.path("summary");
        RetailLeadTimeBacklogDtos.ReportSummary summary = new RetailLeadTimeBacklogDtos.ReportSummary(
                integer(summaryNode, "supplierCount"),
                integer(summaryNode, "unresolvedSupplierCount"),
                intMap(summaryNode.path("supplierStatusCounts")),
                integer(summaryNode, "productTerms"),
                integer(summaryNode, "confirmedProductTerms"),
                integer(summaryNode, "unconfirmedProductTerms"),
                integer(summaryNode, "missingLeadTimeProductTerms"),
                integer(summaryNode, "recentlySoldProductTerms"),
                integer(summaryNode, "recentlySoldUnresolvedProductTerms"));

        JsonNode suppliersNode = root.path("suppliers");
        if (!suppliersNode.isArray()) {
            throw new RetailShadowMappingException("lead time backlog suppliers array is missing");
        }
        List<RetailLeadTimeBacklogDtos.Supplier> suppliers = new ArrayList<>(suppliersNode.size());
        for (JsonNode supplier : suppliersNode) {
            String supplierId = text(supplier, "supplierId");
            if (supplierId == null) {
                throw new RetailShadowMappingException("lead time backlog supplier lacks an id");
            }
            suppliers.add(new RetailLeadTimeBacklogDtos.Supplier(
                    supplierId,
                    text(supplier, "supplierName"),
                    null,
                    false,
                    textOr(supplier, "status", "UNKNOWN"),
                    integer(supplier, "productTerms"),
                    integer(supplier, "confirmedProductTerms"),
                    integer(supplier, "unconfirmedProductTerms"),
                    integer(supplier, "missingLeadTimeProductTerms"),
                    integer(supplier, "unresolvedProductTerms"),
                    integer(supplier, "recentlySoldProductTerms"),
                    integer(supplier, "recentlySoldUnresolvedProductTerms"),
                    intMap(supplier.path("leadTimeSources")),
                    integers(supplier.path("rawLeadTimeDays")),
                    strings(supplier.path("sampleUnresolvedSkus"))));
        }
        return new RetailLeadTimeBacklogDtos.Backlog(
                true,
                RetailLeadTimeBacklogDtos.STATE_READY,
                null,
                tenantId,
                storeId,
                text(root, "generatedAt"),
                summary,
                List.copyOf(suppliers),
                nullableInteger(root, "limit"),
                root.path("suppliersTruncated").asBoolean(false),
                List.of());
    }

    private RetailShadowDtos.DataGate dataGate(JsonNode readiness) {
        if (readiness == null) {
            return null;
        }
        JsonNode gate = readiness.path("data_gate");
        if (gate.isMissingNode() || gate.isNull() || !gate.isObject()) {
            return null;
        }
        return new RetailShadowDtos.DataGate(
                text(gate, "status"),
                nullableInteger(gate, "inventoryDays"),
                nullableInteger(gate, "requiredDays"),
                nullableInteger(gate, "daysRemaining"),
                text(gate, "expectedCompletionDate"),
                text(gate, "latestSnapshotDate"),
                text(gate, "expectedBusinessDate"),
                strings(gate.path("warnings")));
    }

    private static Integer nullableInteger(JsonNode node, String field) {
        Double value = number(node, field);
        return value == null ? null : (int) Math.round(value);
    }

    private void requireSameScope(JsonNode item, String tenantId, String storeId)
            throws RetailShadowMappingException {
        String itemTenant = text(item, "tenant_id");
        if (itemTenant != null && !itemTenant.equals(tenantId)) {
            throw new RetailShadowMappingException("recommendation belongs to another tenant");
        }
        String itemStore = text(item, "store_id");
        if (itemStore != null && !itemStore.equals(storeId)) {
            throw new RetailShadowMappingException("recommendation belongs to another store");
        }
    }

    private Map<String, RetailShadowDtos.Capability> capabilities(JsonNode readiness) {
        if (readiness == null || !readiness.path("capabilities").isObject()) {
            return Map.of();
        }
        Map<String, RetailShadowDtos.Capability> result = new LinkedHashMap<>();
        for (String name : CAPABILITIES) {
            JsonNode capability = readiness.path("capabilities").path(name);
            if (capability.isMissingNode() || capability.isNull()) {
                result.put(name, new RetailShadowDtos.Capability("UNKNOWN", "UNKNOWN", 0d, List.of()));
                continue;
            }
            result.put(name, new RetailShadowDtos.Capability(
                    textOr(capability, "status", "UNKNOWN"),
                    textOr(capability, "mode", "UNKNOWN"),
                    capability.path("score").asDouble(0d),
                    strings(capability.path("blockers"))));
        }
        return result;
    }

    private RetailShadowDtos.Metrics metrics(JsonNode readiness) {
        if (readiness == null) {
            return null;
        }
        JsonNode metrics = readiness.path("metrics");
        return new RetailShadowDtos.Metrics(
                number(metrics, "inventory_days"),
                inventoryRequiredDays(readiness),
                number(metrics, "cost_coverage"),
                number(metrics, "supplier_coverage"),
                number(metrics, "lead_time_coverage"),
                number(metrics, "price_coverage"),
                number(metrics, "snapshot_age_hours"),
                integer(metrics, "forecastable_skus"));
    }

    /** The platform's admission threshold for inventory history (28 days today). */
    private Double inventoryRequiredDays(JsonNode readiness) {
        JsonNode checks = readiness.path("capabilities").path("replenishment").path("checks");
        if (checks.isArray()) {
            for (JsonNode check : checks) {
                if ("inventory_history_days".equals(text(check, "name"))) {
                    Double threshold = number(check, "threshold");
                    if (threshold != null) {
                        return threshold;
                    }
                }
            }
        }
        return DEFAULT_INVENTORY_REQUIRED_DAYS;
    }

    private RetailShadowDtos.Replenishment replenishment(JsonNode recommendation, int maxLines) {
        JsonNode payload = recommendation.path("payload");
        JsonNode summary = payload.path("summary");
        Map<String, Integer> issueCounts = intMap(summary.path("issue_counts"));
        return new RetailShadowDtos.Replenishment(
                text(recommendation, "recommendation_id"),
                text(recommendation, "status"),
                payloadText(recommendation, "as_of"),
                payloadText(recommendation, "mode"),
                new RetailShadowDtos.Summary(
                        integer(summary, "skus_to_order"),
                        number(summary, "units_to_order") == null ? 0d : number(summary, "units_to_order"),
                        summaryText(summary, "order_value_ex_gst"),
                        integer(summary, "urgent"),
                        integer(summary, "no_supplier"),
                        issueCounts.getOrDefault("COST_MISSING", 0),
                        integer(summary, "draft_ready"),
                        integer(summary, "review_data"),
                        integer(summary, "skus_skipped"),
                        integer(summary, "uncovered_skus"),
                        issueCounts),
                lines(payload.path("lines"), maxLines));
    }

    private List<RetailShadowDtos.Line> lines(JsonNode lines, int maxLines) {
        if (!lines.isArray()) {
            return List.of();
        }
        int limit = Math.max(0, maxLines);
        List<RetailShadowDtos.Line> result = new ArrayList<>(Math.min(limit, lines.size()));
        for (JsonNode line : lines) {
            if (result.size() >= limit) {
                break;
            }
            result.add(new RetailShadowDtos.Line(
                    text(line, "sku_id"),
                    text(line, "name"),
                    textOr(line, "status", "UNKNOWN"),
                    textOr(line, "risk", "UNKNOWN"),
                    number(line, "suggested_units"),
                    text(line, "order_value_ex_gst"),
                    number(line, "days_of_stock"),
                    number(line, "demand_per_day"),
                    text(line, "supplier_name"),
                    textOr(line, "confidence", "UNKNOWN"),
                    textOr(line, "data_quality", "UNKNOWN"),
                    strings(line.path("issues")),
                    line.path("draft_allowed").asBoolean(false),
                    null,
                    null,
                    null,
                    null,
                    null,
                    text(line, "supplier_id"),
                    text(line, "cost_source"),
                    text(line, "unit_cost_ex_gst")));
        }
        return result;
    }

    private RetailShadowDtos.Pricing pricing(JsonNode recommendation, int maxLines) {
        JsonNode payload = recommendation.path("payload");
        JsonNode summary = payload.path("summary");
        return new RetailShadowDtos.Pricing(
                text(recommendation, "recommendation_id"),
                text(recommendation, "status"),
                payloadText(recommendation, "as_of"),
                payloadText(recommendation, "mode"),
                new RetailShadowDtos.PricingSummary(
                        integer(summary, "evaluated"),
                        integer(summary, "review"),
                        integer(summary, "hold"),
                        integer(summary, "insufficient"),
                        integer(summary, "margins_improved")),
                pricingLines(payload.path("lines"), maxLines));
    }

    private List<RetailShadowDtos.PricingLine> pricingLines(JsonNode lines, int maxLines) {
        if (!lines.isArray()) {
            return List.of();
        }
        int limit = Math.max(0, maxLines);
        List<RetailShadowDtos.PricingLine> result = new ArrayList<>(Math.min(limit, lines.size()));
        for (JsonNode line : lines) {
            if (result.size() >= limit) {
                break;
            }
            result.add(new RetailShadowDtos.PricingLine(
                    text(line, "sku_id"),
                    text(line, "name"),
                    text(line, "category"),
                    textOr(line, "status", "UNKNOWN"),
                    text(line, "current_price_inc_gst"),
                    text(line, "suggested_price_inc_gst"),
                    text(line, "delta_inc_gst"),
                    text(line, "current_margin"),
                    text(line, "suggested_margin"),
                    text(line, "floor_price_inc_gst"),
                    text(line, "target_margin"),
                    number(line, "stock_units"),
                    strings(line.path("reasons"))));
        }
        return result;
    }

    private List<RetailShadowDtos.Run> recentRuns(Map<String, JsonNode> runsByAsOf) {
        return runsByAsOf.entrySet().stream()
                .sorted(Map.Entry.<String, JsonNode>comparingByKey(Comparator.reverseOrder()))
                .limit(DEFAULT_RUN_HISTORY)
                .map(entry -> {
                    JsonNode summary = entry.getValue().path("payload").path("summary");
                    Double units = number(summary, "units_to_order");
                    return new RetailShadowDtos.Run(
                            entry.getKey(),
                            integer(summary, "skus_to_order"),
                            units == null ? 0d : units,
                            summaryText(summary, "order_value_ex_gst"));
                })
                .toList();
    }

    private static boolean isNewer(JsonNode candidate, JsonNode current) {
        if (current == null) {
            return true;
        }
        String candidateAsOf = payloadText(candidate, "as_of");
        String currentAsOf = payloadText(current, "as_of");
        if (candidateAsOf != null && currentAsOf != null) {
            int byAsOf = candidateAsOf.compareTo(currentAsOf);
            if (byAsOf != 0) {
                return byAsOf > 0;
            }
        } else if (candidateAsOf != null) {
            return true;
        } else if (currentAsOf != null) {
            return false;
        }
        String candidateCreated = text(candidate, "created_at");
        String currentCreated = text(current, "created_at");
        return candidateCreated != null && currentCreated != null && candidateCreated.compareTo(currentCreated) > 0;
    }

    private static String text(JsonNode node, String field) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        String text = value.asText();
        return text == null || text.isBlank() ? null : text;
    }

    private static String textOr(JsonNode node, String field, String fallback) {
        String value = text(node, field);
        return value == null ? fallback : value;
    }

    private static String payloadText(JsonNode recommendation, String field) {
        return text(recommendation.path("payload"), field);
    }

    private static String summaryText(JsonNode summary, String field) {
        return text(summary, field);
    }

    private static Integer integer(JsonNode node, String field) {
        Double value = number(node, field);
        return value == null ? 0 : (int) Math.round(value);
    }

    private static Double number(JsonNode node, String field) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (value.isNumber()) {
            return value.asDouble();
        }
        if (value.isTextual()) {
            try {
                return Double.parseDouble(value.asText());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static List<String> strings(JsonNode array) {
        if (array == null || !array.isArray()) {
            return List.of();
        }
        List<String> result = new ArrayList<>(array.size());
        for (JsonNode item : array) {
            if (item != null && !item.isNull()) {
                result.add(item.asText());
            }
        }
        return result;
    }

    private static Map<String, Integer> intMap(JsonNode object) {
        if (object == null || !object.isObject()) {
            return Map.of();
        }
        Map<String, Integer> result = new LinkedHashMap<>();
        object.fields().forEachRemaining(entry -> {
            if (entry.getValue() != null && entry.getValue().isNumber()) {
                result.put(entry.getKey(), entry.getValue().asInt());
            }
        });
        return result;
    }

    private static List<Integer> integers(JsonNode array) {
        if (array == null || !array.isArray()) {
            return List.of();
        }
        List<Integer> result = new ArrayList<>(array.size());
        for (JsonNode item : array) {
            if (item != null && item.isNumber()) {
                result.add((int) Math.round(item.asDouble()));
            }
        }
        return result;
    }

    /** Raised when the platform payload cannot be trusted. */
    public static class RetailShadowMappingException extends RuntimeException {
        public RetailShadowMappingException(String message) {
            super(message);
        }

        public RetailShadowMappingException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
