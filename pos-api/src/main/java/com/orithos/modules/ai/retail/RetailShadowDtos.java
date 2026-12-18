package com.orithos.modules.ai.retail;

import io.swagger.v3.oas.annotations.media.Schema;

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
            @Schema(description = "Whether the retail platform shadow is enabled for this store.", example = "true")
            boolean enabled,
            @Schema(description = "Snapshot state: DISABLED, UNAVAILABLE, NO_DATA or READY.", example = "READY")
            String state,
            @Schema(description = "Human-readable state message.")
            String message,
            @Schema(description = "Retail platform tenant identifier.", example = "tenant-1")
            String tenantId,
            @Schema(description = "Retail platform store identifier.", example = "store-1")
            String storeId,
            @Schema(description = "Business date or timestamp the snapshot reflects.", example = "2026-12-18")
            String asOf,
            @Schema(description = "Timestamp when the snapshot was generated.", example = "2026-12-18T01:02:03Z")
            String generatedAt,
            @Schema(description = "Capability readiness keyed by capability name (forecast, replenishment, pricing).")
            Map<String, Capability> readiness,
            @Schema(description = "Coverage and freshness metrics.")
            Metrics metrics,
            @Schema(description = "Replenishment recommendation section.")
            Replenishment replenishment,
            @Schema(description = "Pricing recommendation section.")
            Pricing pricing,
            @Schema(description = "Recent replenishment runs.")
            List<Run> recentRuns,
            @Schema(description = "Warnings about missing or stale inputs.")
            List<String> warnings,
            @Schema(description = "Daily data gate status and warnings.")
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
            @Schema(description = "Daily data gate status.", example = "READY")
            String status,
            @Schema(description = "Number of inventory days captured.", example = "28")
            Integer inventoryDays,
            @Schema(description = "Number of inventory days required.", example = "28")
            Integer requiredDays,
            @Schema(description = "Days remaining until the inventory gate is satisfied.", example = "0")
            Integer daysRemaining,
            @Schema(description = "Expected date when the gate will be satisfied.", example = "2026-12-18")
            String expectedCompletionDate,
            @Schema(description = "Date of the latest inventory snapshot.", example = "2026-12-18")
            String latestSnapshotDate,
            @Schema(description = "Expected business date.", example = "2026-12-18")
            String expectedBusinessDate,
            @Schema(description = "Warnings for the data gate.")
            List<String> warnings) { }

    /** One platform capability gate (forecast / replenishment / pricing). */
    public record Capability(
            @Schema(description = "Capability readiness status.", example = "READY")
            String status,
            @Schema(description = "Capability mode, such as READ_ONLY or EXECUTABLE.", example = "READ_ONLY")
            String mode,
            @Schema(description = "Readiness score from 0 to 1.", example = "0.95")
            double score,
            @Schema(description = "Reasons the capability is blocked.")
            List<String> blockers) { }

    public record Metrics(
            @Schema(description = "Inventory history days captured.", example = "28.0")
            Double inventoryDays,
            @Schema(description = "Inventory history days required.", example = "28.0")
            Double inventoryRequiredDays,
            @Schema(description = "Cost coverage ratio from 0 to 1.", example = "0.95")
            Double costCoverage,
            @Schema(description = "Supplier coverage ratio from 0 to 1.", example = "0.90")
            Double supplierCoverage,
            @Schema(description = "Lead-time coverage ratio from 0 to 1.", example = "0.85")
            Double leadTimeCoverage,
            @Schema(description = "Price coverage ratio from 0 to 1.", example = "0.98")
            Double priceCoverage,
            @Schema(description = "Age of the latest snapshot in hours.", example = "2.5")
            Double snapshotAgeHours,
            @Schema(description = "Number of SKUs that can be forecasted.", example = "1200")
            Integer forecastableSkus) { }

    public record Replenishment(
            @Schema(description = "Retail platform recommendation identifier.")
            String recommendationId,
            @Schema(description = "Replenishment recommendation status.")
            String status,
            @Schema(description = "Business date or timestamp the recommendation reflects.", example = "2026-12-18")
            String asOf,
            @Schema(description = "Capability mode, such as READ_ONLY or EXECUTABLE.", example = "READ_ONLY")
            String mode,
            @Schema(description = "Replenishment summary.")
            Summary summary,
            @Schema(description = "Replenishment suggestion lines.")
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
            @Schema(description = "Retail platform pricing recommendation identifier.")
            String recommendationId,
            @Schema(description = "Pricing recommendation status.")
            String status,
            @Schema(description = "Business date or timestamp the recommendation reflects.", example = "2026-12-18")
            String asOf,
            @Schema(description = "Capability mode, such as READ_ONLY or EXECUTABLE.", example = "READ_ONLY")
            String mode,
            @Schema(description = "Pricing summary.")
            PricingSummary summary,
            @Schema(description = "Pricing suggestion lines.")
            List<PricingLine> lines) { }

    public record PricingLine(
            @Schema(description = "SKU identifier in the retail platform.", example = "SKU-001")
            String skuId,
            @Schema(description = "Product display name.")
            String name,
            @Schema(description = "Product category name.")
            String category,
            @Schema(description = "Pricing recommendation status.")
            String status,
            @Schema(description = "Current selling price including GST.", example = "24.99")
            String currentPriceIncGst,
            @Schema(description = "Suggested selling price including GST.", example = "26.99")
            String suggestedPriceIncGst,
            @Schema(description = "Change between current and suggested price including GST.", example = "2.00")
            String deltaIncGst,
            @Schema(description = "Current margin reported by the platform.", example = "0.32")
            String currentMargin,
            @Schema(description = "Suggested margin at the suggested price.", example = "0.37")
            String suggestedMargin,
            @Schema(description = "Minimum allowed price including GST.", example = "21.99")
            String floorPriceIncGst,
            @Schema(description = "Target margin used for the suggestion.", example = "0.35")
            String targetMargin,
            @Schema(description = "Units on hand.", example = "24")
            Double stockUnits,
            @Schema(description = "Reasons for the pricing suggestion.")
            List<String> reasons) { }

    public record PricingSummary(
            @Schema(description = "Number of pricing lines evaluated.", example = "120")
            int evaluated,
            @Schema(description = "Number of lines requiring review.", example = "12")
            int review,
            @Schema(description = "Number of lines on hold.", example = "5")
            int hold,
            @Schema(description = "Number of lines with insufficient data.", example = "3")
            int insufficient,
            @Schema(description = "Number of lines with improved margins.", example = "80")
            int marginsImproved) { }

    /** One persisted replenishment run, used for the 7-day stability check. */
    public record Run(
            @Schema(description = "Business date or timestamp the run reflects.", example = "2026-12-18")
            String asOf,
            @Schema(description = "Number of SKUs to order.", example = "12")
            int skusToOrder,
            @Schema(description = "Total units to order.", example = "120.0")
            double unitsToOrder,
            @Schema(description = "Order value excluding GST.", example = "1840.00")
            String orderValueExGst) { }
}
