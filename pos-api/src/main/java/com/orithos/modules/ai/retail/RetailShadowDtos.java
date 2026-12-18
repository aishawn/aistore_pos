package com.orithos.modules.ai.retail;

import java.util.List;
import java.util.Map;

/**
 * Read-only snapshot of one retail-platform shadow run, shaped for the POS
 * dashboard card. The platform is the owner of the numbers; POS only relays and
 * trims them. Nothing here is an approval surface.
 */
public final class RetailShadowDtos {
    public static final String STATE_DISABLED = "DISABLED";
    public static final String STATE_UNAVAILABLE = "UNAVAILABLE";
    public static final String STATE_NO_DATA = "NO_DATA";
    public static final String STATE_READY = "READY";

    private RetailShadowDtos() { }

    public record Snapshot(
            boolean enabled,
            String state,
            String message,
            String tenantId,
            String storeId,
            String asOf,
            String generatedAt,
            Map<String, Capability> readiness,
            Metrics metrics,
            Replenishment replenishment,
            Pricing pricing,
            List<Run> recentRuns,
            List<String> warnings,
            DataGate dataGate) {

        public String modeOf(String capability) {
            Capability value = readiness == null ? null : readiness.get(capability);
            return value == null ? "UNKNOWN" : value.mode();
        }

        /** Modes in display order: forecast, replenishment, pricing. */
        public List<String> capabilityModes() {
            return List.of(modeOf("forecast"), modeOf("replenishment"), modeOf("pricing"));
        }

        /** Replaces the replenishment lines with POS-enriched copies. */
        public Snapshot withLines(List<Line> replacementLines) {
            if (replenishment == null) {
                return this;
            }
            Replenishment enriched = new Replenishment(
                    replenishment.recommendationId(), replenishment.status(), replenishment.asOf(),
                    replenishment.mode(), replenishment.summary(), replacementLines);
            return new Snapshot(enabled, state, message, tenantId, storeId, asOf, generatedAt, readiness,
                    metrics, enriched, pricing, recentRuns, warnings, dataGate);
        }
    }

    /** Daily monitor for the 28-day inventory chain and run integrity. */
    public record DataGate(
            String status,
            Integer inventoryDays,
            Integer requiredDays,
            Integer daysRemaining,
            String expectedCompletionDate,
            String latestSnapshotDate,
            String expectedBusinessDate,
            List<String> warnings) { }

    /** One platform capability gate (forecast / replenishment / pricing). */
    public record Capability(String status, String mode, double score, List<String> blockers) { }

    public record Metrics(
            Double inventoryDays,
            Double inventoryRequiredDays,
            Double costCoverage,
            Double supplierCoverage,
            Double leadTimeCoverage,
            Double priceCoverage,
            Double snapshotAgeHours,
            Integer forecastableSkus) { }

    public record Replenishment(
            String recommendationId,
            String status,
            String asOf,
            String mode,
            Summary summary,
            List<Line> lines) { }

    public record Summary(
            int skusToOrder,
            double unitsToOrder,
            String orderValueExGst,
            int highRisk,
            int noSupplier,
            int noCost,
            int draftReady,
            int reviewData,
            int skusSkipped,
            int uncoveredSkus,
            Map<String, Integer> issueCounts) { }

    public record Line(
            String skuId,
            String name,
            String status,
            String risk,
            Double suggestedUnits,
            String orderValueExGst,
            Double daysOfStock,
            Double demandPerDay,
            String supplierName,
            String confidence,
            String dataQuality,
            List<String> issues,
            boolean draftAllowed,
            Long posProductId,
            Double onHand,
            Double onOrder,
            Integer leadTimeDays,
            String posSupplierName,
            String supplierId,
            String costSource,
            String unitCostExGst) {

        /** Fills the POS-side fields once the ledger lookup has run. */
        public Line withPos(PosProduct pos) {
            if (pos == null) {
                return this;
            }
            return new Line(skuId, name, status, risk, suggestedUnits, orderValueExGst, daysOfStock,
                    demandPerDay, supplierName, confidence, dataQuality, issues, draftAllowed,
                    pos.posProductId(), pos.onHand(), pos.onOrder(), pos.leadTimeDays(), pos.supplierName(),
                    supplierId, costSource, unitCostExGst);
        }

        /** Resolved supplier name (Shopfront or POS), used for display only. */
        public Line withResolvedSupplierName(String resolvedName) {
            if (resolvedName == null || resolvedName.isBlank() || resolvedName.equals(posSupplierName)) {
                return this;
            }
            return new Line(skuId, name, status, risk, suggestedUnits, orderValueExGst, daysOfStock,
                    demandPerDay, supplierName, confidence, dataQuality, issues, draftAllowed,
                    posProductId, onHand, onOrder, leadTimeDays, resolvedName, supplierId,
                    costSource, unitCostExGst);
        }
    }

    /** One row of POS ledger data joined onto an AI suggestion by source product id. */
    public record PosProduct(
            Long posProductId,
            Double onHand,
            Double onOrder,
            Integer leadTimeDays,
            String supplierName) { }

    public record Pricing(
            String recommendationId,
            String status,
            String asOf,
            String mode,
            PricingSummary summary,
            List<PricingLine> lines) { }

    public record PricingLine(
            String skuId,
            String name,
            String category,
            String status,
            String currentPriceIncGst,
            String suggestedPriceIncGst,
            String deltaIncGst,
            String currentMargin,
            String suggestedMargin,
            String floorPriceIncGst,
            String targetMargin,
            Double stockUnits,
            List<String> reasons) { }

    public record PricingSummary(
            int evaluated,
            int review,
            int hold,
            int insufficient,
            int marginsImproved) { }

    /** One persisted replenishment run, used for the 7-day stability check. */
    public record Run(String asOf, int skusToOrder, double unitsToOrder, String orderValueExGst) { }
}
