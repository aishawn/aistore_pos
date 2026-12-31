package com.orithos.modules.ai.retail;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RetailShadowServiceTest {

    private static final String READINESS = """
            {"generated_at": "2026-12-04T20:03:32+00:00",
             "capabilities": {"forecast": {"mode": "ADVISORY"},
                              "replenishment": {"mode": "SHADOW"},
                              "pricing": {"mode": "ADVISORY"}},
             "metrics": {"inventory_days": 10, "cost_coverage": 0.921}}
            """;

    private static final String RECOMMENDATIONS = """
            {"recommendations": [
              {"recommendation_id": "rec_1", "tenant_id": "skr", "store_id": "main",
               "kind": "replenishment", "status": "DRAFT",
               "created_at": "2026-12-04T20:03:00+00:00",
               "payload": {"as_of": "2026-12-04", "mode": "SHADOW",
                 "summary": {"skus_to_order": 105, "units_to_order": 1914,
                             "order_value_ex_gst": "11539.71", "urgent": 77},
                 "lines": [{"sku_id": "SKU-1", "name": "Henschke Shiraz", "status": "REORDER",
                            "risk": "HIGH", "suggested_units": 24, "order_value_ex_gst": "168.00",
                            "days_of_stock": 3.2, "supplier_id": "SUP-1", "supplier_name": "SUP-1",
                            "confidence": "HIGH", "data_quality": "VALID", "issues": [],
                            "draft_allowed": false}]}}
            ]}
            """;

    private static final String HANDOFF = """
            {"schema_version": "replenishment_draft_handoff_v1",
             "tenant_id": "skr", "store_id": "main", "source_recommendation_id": "rec_1",
             "as_of": "2026-12-04", "coverage_days": 21, "horizon_days": 7,
             "readiness_mode": "EXECUTABLE", "execution_owner": "pos-api",
             "requires_pos_approval": true, "transmitted": false, "line_count": 1,
             "lines": [{"sku_id": "SKU-1", "name": "Henschke Shiraz",
               "supplier_id": "SUP-1", "supplier_name": "Metcash", "suggested_units": 24,
               "unit_cost_ex_gst": "8.50", "order_value_ex_gst": "204.00",
               "purchase_unit": "CASE", "units_per_purchase_unit": 6,
               "lead_time_days": 7, "lead_time_source": "MANUAL", "lead_time_confirmed": true,
               "forecast_model": "seasonal_naive_ew_v1", "data_quality": "VALID",
               "risk": "HIGH", "policy_version": "canonical_v2", "issues": []}]}
            """;

    private static final String APPROVAL_REQUIRED = """
            {"code": "APPROVAL_REQUIRED", "message": "recommendation must be approved", "detail": {}}
            """;

    private final RetailShadowClient client = mock(RetailShadowClient.class);
    private final RetailShadowPosLookup posLookup = mock(RetailShadowPosLookup.class);
    private final RetailShadowMapper mapper = new RetailShadowMapper(new ObjectMapper());

    @Test
    void disabledServiceNeverCallsThePlatform() {
        RetailShadowDtos.Snapshot snapshot = service(false, "token", "55:skr").snapshot(55, 87L, false);

        assertThat(snapshot.enabled()).isFalse();
        assertThat(snapshot.state()).isEqualTo(RetailShadowDtos.STATE_DISABLED);
        verifyNoInteractions(client, posLookup);
    }

    @Test
    void unmappedVendorIsDisabled() {
        RetailShadowDtos.Snapshot snapshot = service(true, "token", "55:skr").snapshot(1, 87L, false);

        assertThat(snapshot.enabled()).isFalse();
        assertThat(snapshot.state()).isEqualTo(RetailShadowDtos.STATE_DISABLED);
        verifyNoInteractions(client, posLookup);
    }

    @Test
    void missingTokenReportsUnavailableWithoutCalling() {
        RetailShadowDtos.Snapshot snapshot = service(true, "", "55:skr").snapshot(55, 87L, false);

        assertThat(snapshot.enabled()).isTrue();
        assertThat(snapshot.state()).isEqualTo(RetailShadowDtos.STATE_UNAVAILABLE);
        assertThat(snapshot.message()).isEqualTo("AI retail service is not configured.");
        verifyNoInteractions(client, posLookup);
    }

    @Test
    void mapsReadyRunAndCachesIt() {
        givenUpstream(new RetailShadowClient.Upstream(200, READINESS),
                new RetailShadowClient.Upstream(200, RECOMMENDATIONS));
        RetailShadowService service = service(true, "token", "55:skr");

        RetailShadowDtos.Snapshot first = service.snapshot(55, 87L, false);
        RetailShadowDtos.Snapshot second = service.snapshot(55, 87L, false);

        assertThat(first.state()).isEqualTo(RetailShadowDtos.STATE_READY);
        assertThat(first.tenantId()).isEqualTo("skr");
        assertThat(first.replenishment().summary().skusToOrder()).isEqualTo(105);
        assertThat(first.modeOf("replenishment")).isEqualTo("SHADOW");
        assertThat(second.replenishment().recommendationId()).isEqualTo("rec_1");
        verify(client, times(1)).recommendations("token", "skr", "main");
    }

    @Test
    void refreshBypassesTheCache() {
        givenUpstream(new RetailShadowClient.Upstream(200, READINESS),
                new RetailShadowClient.Upstream(200, RECOMMENDATIONS));
        RetailShadowService service = service(true, "token", "55:skr");

        service.snapshot(55, 87L, false);
        service.snapshot(55, 87L, true);

        verify(client, times(2)).recommendations("token", "skr", "main");
        verify(client, times(2)).readiness("token", "skr", "main");
    }

    @Test
    void notFoundRecommendationsReportNoData() {
        givenUpstream(new RetailShadowClient.Upstream(200, READINESS),
                new RetailShadowClient.Upstream(404, "{\"detail\":\"not found\"}"));

        RetailShadowDtos.Snapshot snapshot = service(true, "token", "55:skr").snapshot(55, 87L, false);

        assertThat(snapshot.state()).isEqualTo(RetailShadowDtos.STATE_NO_DATA);
        assertThat(snapshot.readiness()).isNotEmpty();
    }

    @Test
    void platformFailureReportsUnavailable() {
        givenUpstream(new RetailShadowClient.Upstream(200, READINESS),
                new RetailShadowClient.Upstream(503, "{}"));

        RetailShadowDtos.Snapshot snapshot = service(true, "token", "55:skr").snapshot(55, 87L, false);

        assertThat(snapshot.state()).isEqualTo(RetailShadowDtos.STATE_UNAVAILABLE);
        assertThat(snapshot.replenishment()).isNull();
    }

    @Test
    void readinessFailureKeepsRecommendations() {
        givenUpstream(new RetailShadowClient.Upstream(500, "{}"),
                new RetailShadowClient.Upstream(200, RECOMMENDATIONS));

        RetailShadowDtos.Snapshot snapshot = service(true, "token", "55:skr").snapshot(55, 87L, false);

        assertThat(snapshot.state()).isEqualTo(RetailShadowDtos.STATE_READY);
        assertThat(snapshot.readiness()).isEmpty();
        assertThat(snapshot.warnings()).contains(RetailShadowMapper.WARNING_READINESS_UNAVAILABLE);
    }

    @Test
    void invalidPayloadReportsUnavailable() {
        givenUpstream(new RetailShadowClient.Upstream(200, READINESS),
                new RetailShadowClient.Upstream(200, "not-json"));

        RetailShadowDtos.Snapshot snapshot = service(true, "token", "55:skr").snapshot(55, 87L, false);

        assertThat(snapshot.state()).isEqualTo(RetailShadowDtos.STATE_UNAVAILABLE);
    }

    @Test
    void foreignTenantPayloadReportsUnavailable() {
        givenUpstream(new RetailShadowClient.Upstream(200, READINESS),
                new RetailShadowClient.Upstream(200, RECOMMENDATIONS.replace(
                        "\"tenant_id\": \"skr\"", "\"tenant_id\": \"demo\"")));

        RetailShadowDtos.Snapshot snapshot = service(true, "token", "55:skr").snapshot(55, 87L, false);

        assertThat(snapshot.state()).isEqualTo(RetailShadowDtos.STATE_UNAVAILABLE);
    }

    @Test
    void enrichesLinesWithPosLedger() {
        givenUpstream(new RetailShadowClient.Upstream(200, READINESS),
                new RetailShadowClient.Upstream(200, RECOMMENDATIONS));
        when(posLookup.lookup(anyLong(), anyString(), anyList())).thenReturn(Map.of(
                "SKU-1", new RetailShadowDtos.PosProduct(42L, 3.0, 1.0, 7, "Metcash")));
        when(posLookup.supplierNames(anyLong(), anyString(), anyList())).thenReturn(Map.of("SUP-1", "Metcash (Shopfront)"));

        RetailShadowDtos.Snapshot snapshot = service(true, "token", "55:skr").snapshot(55, 87L, true);

        RetailShadowDtos.Line line = snapshot.replenishment().lines().get(0);
        assertThat(line.posProductId()).isEqualTo(42L);
        assertThat(line.onHand()).isEqualTo(3.0);
        assertThat(line.onOrder()).isEqualTo(1.0);
        assertThat(line.leadTimeDays()).isEqualTo(7);
        assertThat(line.posSupplierName()).isEqualTo("Metcash (Shopfront)");
    }

    @Test
    void handoffPreviewIsDisabledWithoutCallingThePlatform() {
        var preview = service(false, "token", "55:skr").handoffPreview(55, 87L, "rec_1");

        assertThat(preview.state()).isEqualTo(RetailReplenishmentHandoffDtos.STATE_DISABLED);
        verifyNoInteractions(client, posLookup);
    }

    @Test
    void handoffPreviewReportsApprovalRequired() {
        when(client.replenishmentHandoff(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(
                        new RetailShadowClient.Upstream(409, APPROVAL_REQUIRED)));

        var preview = service(true, "token", "55:skr").handoffPreview(55, 87L, "rec_1");

        assertThat(preview.state()).isEqualTo(RetailReplenishmentHandoffDtos.STATE_APPROVAL_REQUIRED);
        assertThat(preview.enabled()).isTrue();
        assertThat(preview.recommendationId()).isEqualTo("rec_1");
    }

    @Test
    void handoffPreviewReportsShadowModeAndNoDraftableLines() {
        when(client.replenishmentHandoff(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(new RetailShadowClient.Upstream(
                        409, "{\"code\":\"CONFLICT\",\"message\":\"replenishment is not in executable mode\",\"detail\":{\"mode\":\"SHADOW\"}}")));
        assertThat(service(true, "token", "55:skr").handoffPreview(55, 87L, "rec_1").state())
                .isEqualTo(RetailReplenishmentHandoffDtos.STATE_NOT_EXECUTABLE);
        assertThat(service(true, "token", "55:skr").handoffPreview(55, 87L, "rec_1").readinessMode())
                .isEqualTo("SHADOW");

        when(client.replenishmentHandoff(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(new RetailShadowClient.Upstream(
                        409, "{\"code\":\"CONFLICT\",\"message\":\"no draft-eligible lines on this recommendation\",\"detail\":{}}")));
        assertThat(service(true, "token", "55:skr").handoffPreview(55, 87L, "rec_1").state())
                .isEqualTo(RetailReplenishmentHandoffDtos.STATE_NO_DRAFTABLE_LINES);
    }

    @Test
    void handoffPreviewResolvesNativePosIds() {
        when(client.replenishmentHandoff(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(
                        new RetailShadowClient.Upstream(200, HANDOFF)));
        when(posLookup.lookup(anyLong(), anyString(), anyList())).thenReturn(Map.of(
                "SKU-1", new RetailShadowDtos.PosProduct(42L, 3.0, 1.0, 7, "Metcash")));
        when(posLookup.supplierIds(anyLong(), anyString(), anyList())).thenReturn(Map.of("SUP-1", 9L));
        when(posLookup.supplierNames(anyLong(), anyString(), anyList())).thenReturn(Map.of("SUP-1", "Metcash (Shopfront)"));

        var preview = service(true, "token", "55:skr").handoffPreview(55, 87L, "rec_1");

        assertThat(preview.state()).isEqualTo(RetailReplenishmentHandoffDtos.STATE_READY);
        assertThat(preview.lines()).hasSize(1);
        assertThat(preview.lines().get(0).posProductId()).isEqualTo(42L);
        assertThat(preview.lines().get(0).posSupplierId()).isEqualTo(9L);
        assertThat(preview.lines().get(0).supplierName()).isEqualTo("Metcash (Shopfront)");
        assertThat(preview.lines().get(0).resolved()).isTrue();
        assertThat(preview.warnings()).isEmpty();
    }

    @Test
    void handoffPreviewMarksUnmappedLines() {
        when(client.replenishmentHandoff(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(
                        new RetailShadowClient.Upstream(200, HANDOFF)));
        when(posLookup.lookup(anyLong(), anyString(), anyList())).thenReturn(Map.of());
        when(posLookup.supplierIds(anyLong(), anyString(), anyList())).thenReturn(Map.of());
        when(posLookup.supplierNames(anyLong(), anyString(), anyList())).thenReturn(Map.of());

        var preview = service(true, "token", "55:skr").handoffPreview(55, 87L, "rec_1");

        assertThat(preview.state()).isEqualTo(RetailReplenishmentHandoffDtos.STATE_READY);
        assertThat(preview.lines().get(0).resolved()).isFalse();
        assertThat(preview.warnings()).contains(
                RetailReplenishmentHandoffDtos.WARNING_UNMAPPED_PRODUCT_LINES,
                RetailReplenishmentHandoffDtos.WARNING_UNMAPPED_SUPPLIER_LINES);
    }

    @Test
    void handoffPreviewRejectsForeignScope() {
        when(client.replenishmentHandoff(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(
                        new RetailShadowClient.Upstream(200, HANDOFF.replace(
                                "\"tenant_id\": \"skr\"", "\"tenant_id\": \"demo\""))));

        assertThat(service(true, "token", "55:skr").handoffPreview(55, 87L, "rec_1").state())
                .isEqualTo(RetailReplenishmentHandoffDtos.STATE_UNAVAILABLE);
    }

    private RetailShadowService service(boolean enabled, String token, String tenantMap) {
        return new RetailShadowService(mapper, client, posLookup, enabled, true, token, tenantMap, "main", 60, 300, 5000);
    }

    private void givenUpstream(RetailShadowClient.Upstream readiness, RetailShadowClient.Upstream recommendations) {
        when(client.readiness(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(readiness));
        when(client.recommendations(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(recommendations));
    }
}
