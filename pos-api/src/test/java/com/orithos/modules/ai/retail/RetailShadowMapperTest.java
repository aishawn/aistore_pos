package com.orithos.modules.ai.retail;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RetailShadowMapperTest {

    private RetailShadowMapper mapper;

    @BeforeEach
    void setUp() {
        mapper = new RetailShadowMapper(new ObjectMapper());
    }

    @Test
    void mapsLatestRunAndSummaries() {
        RetailShadowDtos.Snapshot snapshot = mapper.map(
                "skr", "main", ReadinessJson.VALID, RecommendationsJson.VALID, 300);

        assertThat(snapshot.enabled()).isTrue();
        assertThat(snapshot.state()).isEqualTo(RetailShadowDtos.STATE_READY);
        assertThat(snapshot.asOf()).isEqualTo("2026-12-04");
        assertThat(snapshot.generatedAt()).isEqualTo("2026-12-04T20:03:32+00:00");

        RetailShadowDtos.Replenishment replenishment = snapshot.replenishment();
        assertThat(replenishment).isNotNull();
        assertThat(replenishment.asOf()).isEqualTo("2026-12-04");
        assertThat(replenishment.mode()).isEqualTo("SHADOW");
        assertThat(replenishment.status()).isEqualTo("DRAFT");
        assertThat(replenishment.summary().skusToOrder()).isEqualTo(105);
        assertThat(replenishment.summary().unitsToOrder()).isEqualTo(1914.0);
        assertThat(replenishment.summary().orderValueExGst()).isEqualTo("11539.71");
        assertThat(replenishment.summary().highRisk()).isEqualTo(77);
        assertThat(replenishment.summary().noSupplier()).isEqualTo(7);
        assertThat(replenishment.summary().noCost()).isEqualTo(2);
        assertThat(replenishment.summary().draftReady()).isZero();
        assertThat(replenishment.lines()).hasSize(3);
        assertThat(replenishment.lines().get(0).skuId()).isEqualTo("SKU-1");
        assertThat(replenishment.lines().get(0).daysOfStock()).isEqualTo(3.2);
        assertThat(replenishment.lines().get(0).draftAllowed()).isFalse();
        assertThat(replenishment.lines().get(0).costSource()).isEqualTo("LANDED_EX_GST");
        assertThat(replenishment.lines().get(0).unitCostExGst()).isEqualTo("7.00");

        RetailShadowDtos.Pricing pricing = snapshot.pricing();
        assertThat(pricing).isNotNull();
        assertThat(pricing.summary().evaluated()).isEqualTo(2293);
        assertThat(pricing.summary().review()).isEqualTo(136);
        assertThat(pricing.summary().hold()).isEqualTo(2157);
        assertThat(pricing.summary().marginsImproved()).isEqualTo(1);
        assertThat(pricing.lines()).hasSize(1);
        assertThat(pricing.lines().get(0).skuId()).isEqualTo("SKU-P1");
        assertThat(pricing.lines().get(0).deltaIncGst()).isEqualTo("-5.50");
        assertThat(pricing.lines().get(0).reasons()).containsExactly("Slow seller");

        assertThat(snapshot.recentRuns()).hasSize(2);
        assertThat(snapshot.recentRuns().get(0).asOf()).isEqualTo("2026-12-04");
        assertThat(snapshot.recentRuns().get(0).skusToOrder()).isEqualTo(105);
        assertThat(snapshot.recentRuns().get(1).asOf()).isEqualTo("2026-12-03");
        assertThat(snapshot.warnings()).isEmpty();
    }

    @Test
    void executableModeTreatsPendingApprovalAsExpected() {
        String readiness = ReadinessJson.VALID.replace(
                "\"replenishment\": {\"capability\": \"replenishment\", \"status\": \"BLOCKED\", \"mode\": \"SHADOW\"",
                "\"replenishment\": {\"capability\": \"replenishment\", \"status\": \"READY\", \"mode\": \"EXECUTABLE\"");

        RetailShadowDtos.Snapshot snapshot = mapper.map(
                "skr", "main", readiness, RecommendationsJson.NON_DRAFT, 300);

        assertThat(snapshot.modeOf("replenishment")).isEqualTo("EXECUTABLE");
        assertThat(snapshot.warnings()).doesNotContain(RetailShadowMapper.WARNING_NON_DRAFT);
    }

    @Test
    void mapsReadinessGatesAndMetrics() {
        RetailShadowDtos.Snapshot snapshot = mapper.map(
                "skr", "main", ReadinessJson.VALID, RecommendationsJson.VALID, 300);

        assertThat(snapshot.capabilityModes())
                .isEqualTo(List.of("ADVISORY", "SHADOW", "ADVISORY"));
        RetailShadowDtos.Capability replenishment = snapshot.readiness().get("replenishment");
        assertThat(replenishment.status()).isEqualTo("BLOCKED");
        assertThat(replenishment.blockers()).containsExactly("inventory_history_days");
        assertThat(snapshot.metrics().inventoryDays()).isEqualTo(10.0);
        assertThat(snapshot.metrics().inventoryRequiredDays()).isEqualTo(28.0);
        assertThat(snapshot.metrics().costCoverage()).isEqualTo(0.921);
        assertThat(snapshot.metrics().forecastableSkus()).isEqualTo(1234);
        assertThat(snapshot.dataGate()).isNotNull();
        assertThat(snapshot.dataGate().status()).isEqualTo("PENDING");
        assertThat(snapshot.dataGate().inventoryDays()).isEqualTo(11);
        assertThat(snapshot.dataGate().daysRemaining()).isEqualTo(17);
        assertThat(snapshot.dataGate().expectedCompletionDate()).isEqualTo("2026-12-22");
        assertThat(snapshot.dataGate().warnings()).containsExactly("11/28 inventory days");
    }

    @Test
    void missingDataGateIsNull() {
        RetailShadowDtos.Snapshot snapshot = mapper.map(
                "skr", "main", "{}", RecommendationsJson.VALID, 300);

        assertThat(snapshot.dataGate()).isNull();
    }

    @Test
    void limitsReturnedLines() {
        RetailShadowDtos.Snapshot snapshot = mapper.map(
                "skr", "main", ReadinessJson.VALID, RecommendationsJson.VALID, 1);

        assertThat(snapshot.replenishment().lines()).hasSize(1);
    }

    @Test
    void emptyRecommendationsReportNoDataButKeepReadiness() {
        RetailShadowDtos.Snapshot snapshot = mapper.map(
                "skr", "main", ReadinessJson.VALID, "{\"recommendations\":[]}", 300);

        assertThat(snapshot.state()).isEqualTo(RetailShadowDtos.STATE_NO_DATA);
        assertThat(snapshot.replenishment()).isNull();
        assertThat(snapshot.pricing()).isNull();
        assertThat(snapshot.readiness()).isNotEmpty();
        assertThat(snapshot.recentRuns()).isEmpty();
    }

    @Test
    void missingReadinessAddsWarning() {
        RetailShadowDtos.Snapshot snapshot = mapper.map(
                "skr", "main", null, RecommendationsJson.VALID, 300);

        assertThat(snapshot.state()).isEqualTo(RetailShadowDtos.STATE_READY);
        assertThat(snapshot.readiness()).isEmpty();
        assertThat(snapshot.metrics()).isNull();
        assertThat(snapshot.warnings()).containsExactly(RetailShadowMapper.WARNING_READINESS_UNAVAILABLE);
    }

    @Test
    void nonDraftRecommendationRaisesWarning() {
        RetailShadowDtos.Snapshot snapshot = mapper.map(
                "skr", "main", ReadinessJson.VALID, RecommendationsJson.NON_DRAFT, 300);

        assertThat(snapshot.state()).isEqualTo(RetailShadowDtos.STATE_READY);
        assertThat(snapshot.warnings()).contains(RetailShadowMapper.WARNING_NON_DRAFT);
    }

    @Test
    void foreignTenantIsRejected() {
        assertThatThrownBy(() -> mapper.map("demo", "main", ReadinessJson.VALID,
                RecommendationsJson.VALID, 300))
                .isInstanceOf(RetailShadowMapper.RetailShadowMappingException.class)
                .hasMessageContaining("another tenant");
    }

    @Test
    void missingRecommendationsArrayIsRejected() {
        assertThatThrownBy(() -> mapper.map("skr", "main", ReadinessJson.VALID, "{}", 300))
                .isInstanceOf(RetailShadowMapper.RetailShadowMappingException.class);
    }

    @Test
    void malformedJsonIsRejected() {
        assertThatThrownBy(() -> mapper.map("skr", "main", ReadinessJson.VALID, "not-json", 300))
                .isInstanceOf(RetailShadowMapper.RetailShadowMappingException.class);
    }

    static final class ReadinessJson {
        static final String VALID = """
                {
                  "tenant_id": "skr",
                  "store_id": "main",
                  "generated_at": "2026-12-04T20:03:32+00:00",
                  "capabilities": {
                    "forecast": {"capability": "forecast", "status": "PARTIAL", "mode": "ADVISORY",
                                 "score": 0.83, "checks": [], "blockers": ["sales_history_days"]},
                    "replenishment": {"capability": "replenishment", "status": "BLOCKED", "mode": "SHADOW",
                                 "score": 0.71, "blockers": ["inventory_history_days"],
                                 "checks": [{"name": "inventory_history_days", "passed": false,
                                             "required": true, "detail": "10 of 28 days",
                                             "value": 10.0, "threshold": 28.0}]},
                    "pricing": {"capability": "pricing", "status": "PARTIAL", "mode": "ADVISORY",
                                 "score": 0.75, "checks": [], "blockers": []}
                  },
                  "metrics": {"products": 11523, "inventory_days": 10, "cost_coverage": 0.921,
                              "supplier_coverage": 0.987, "lead_time_coverage": 0.971,
                              "price_coverage": 0.997, "forecastable_skus": 1234,
                              "snapshot_age_hours": 12.5},
                  "data_gate": {"status": "PENDING", "inventoryDays": 11, "requiredDays": 28,
                                "daysRemaining": 17, "expectedCompletionDate": "2026-12-22",
                                "latestSnapshotDate": "2026-12-05", "expectedBusinessDate": "2026-12-05",
                                "warnings": ["11/28 inventory days"]}
                }
                """;

        private ReadinessJson() { }
    }

    static final class RecommendationsJson {
        static final String VALID = """
                {"recommendations": [
                  {"recommendation_id": "rec_rep_03", "tenant_id": "skr", "store_id": "main",
                   "kind": "replenishment", "status": "DRAFT",
                   "created_at": "2026-12-03T20:00:00+00:00",
                   "payload": {"as_of": "2026-12-03", "mode": "SHADOW",
                     "summary": {"skus_to_order": 109, "units_to_order": 1880,
                                 "order_value_ex_gst": "11371.20", "urgent": 70,
                                 "no_supplier": 7, "draft_ready": 0,
                                 "issue_counts": {"COST_MISSING": 2, "SUPPLIER_MISSING": 7}},
                     "lines": []}},
                  {"recommendation_id": "rec_rep_04", "tenant_id": "skr", "store_id": "main",
                   "kind": "replenishment", "status": "DRAFT",
                   "created_at": "2026-12-04T20:03:32+00:00",
                   "payload": {"as_of": "2026-12-04", "mode": "SHADOW",
                     "summary": {"skus_to_order": 105, "units_to_order": 1914,
                                 "order_value_ex_gst": "11539.71", "urgent": 77,
                                 "no_supplier": 7, "draft_ready": 0, "review_data": 0,
                                 "skus_skipped": 8135, "uncovered_skus": 2,
                                 "issue_counts": {"COST_MISSING": 2, "SUPPLIER_MISSING": 7}},
                     "lines": [
{"sku_id": "SKU-1", "name": "Henschke Shiraz", "status": "REORDER",
"risk": "HIGH", "suggested_units": 24, "order_value_ex_gst": "168.00",
"days_of_stock": 3.2, "supplier_name": "Supplier A",
"confidence": "MEDIUM", "data_quality": "OK", "issues": [],
"draft_allowed": false, "cost_source": "LANDED_EX_GST",
"unit_cost_ex_gst": "7.00"},
                       {"sku_id": "SKU-2", "name": "Penfolds Bin 28", "status": "REORDER",
                        "risk": "MEDIUM", "suggested_units": 12, "order_value_ex_gst": "96.00",
                        "days_of_stock": 5.0, "supplier_name": "Supplier B",
                        "confidence": "HIGH", "data_quality": "OK", "issues": [],
                        "draft_allowed": false},
                       {"sku_id": "SKU-3", "name": "Unknown SKU", "status": "REVIEW_DATA",
                        "risk": "LOW", "suggested_units": 6, "order_value_ex_gst": "0.00",
                        "days_of_stock": null, "supplier_name": null,
                        "confidence": "LOW", "data_quality": "INSUFFICIENT_HISTORY",
                        "issues": ["COST_MISSING"], "draft_allowed": false}
                     ]}},
                  {"recommendation_id": "rec_price_04", "tenant_id": "skr", "store_id": "main",
                   "kind": "pricing", "status": "DRAFT",
                   "created_at": "2026-12-04T20:03:40+00:00",
                   "payload": {"as_of": "2026-12-04", "mode": "ADVISORY",
                     "summary": {"evaluated": 2293, "review": 136, "hold": 2157,
                                 "insufficient": 0, "margins_improved": 1},
                     "lines": [{"sku_id": "SKU-P1", "name": "Penfolds Bin 28",
                                "category": "Wine", "status": "REVIEW",
                                "current_price_inc_gst": "55.00", "suggested_price_inc_gst": "49.50",
                                "delta_inc_gst": "-5.50", "current_margin": "0.30",
                                "suggested_margin": "0.23", "floor_price_inc_gst": "45.00",
                                "target_margin": "0.25", "stock_units": 12,
                                "reasons": ["Slow seller"]}]}}
                ]}
                """;

        static final String NON_DRAFT = VALID.replace("\"status\": \"DRAFT\"",
                "\"status\": \"PENDING_APPROVAL\"");

        private RecommendationsJson() { }
    }
}
