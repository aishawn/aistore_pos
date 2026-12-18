package com.orithos.modules.ai.retail;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.common.BusinessException;
import com.orithos.modules.order.CreateOrderRequest;
import com.orithos.modules.order.Order;
import com.orithos.modules.order.OrderService;
import com.orithos.security.AuthUser;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AiReplenishmentDraftServiceTest {

    @Test
    void selectsDraftableUnmarkedLinesWithShopfrontOrLandedCostAndPosMappings() {
        List<RetailShadowDtos.Line> lines = List.of(
                line("OK", "REORDER", true, "40", "LANDED", "10", "SUP-1", 101L),
                line("CATALOGUE", "REORDER", true, "50", "CATALOGUE_AS_CASE", "10", "SUP-1", 102L),
                line("MARKED", "REORDER", true, "60", "LANDED_EX_GST", "10", "SUP-1", 103L),
                line("UNMAPPED", "REORDER", true, "70", "LANDED_EX_GST", "10", "SUP-X", 104L),
                line("NOTDRAFT", "REORDER", false, "80", "LANDED_EX_GST", "10", "SUP-1", 105L),
                line("SUFFICIENT", "STOCK_SUFFICIENT", true, "90", "LANDED_EX_GST", "10", "SUP-1", 106L),
                line("NOCOST", "REORDER", true, "95", "LANDED_EX_GST", null, "SUP-1", 107L),
                line("UNKNOWN-COST", "REORDER", true, "96", "SOURCE_EX_GST", "10", "SUP-1", 108L)
        );

        AiReplenishmentDraftService.Selection selection = AiReplenishmentDraftService.select(
                lines, Map.of("SUP-1", 501L), Set.of("MARKED"), AiReplenishmentDraftService.DEFAULT_MAX_ORDERS);

        assertThat(selection.selected()).extracting(candidate -> candidate.line().skuId())
                .containsExactly("CATALOGUE", "OK");
        assertThat(selection.skippedByLimit()).isZero();
        assertThat(selection.skippedByOrderLimit()).isZero();
        assertThat(selection.skippedNoCost()).isEqualTo(2);
        assertThat(selection.skippedUnmapped()).isEqualTo(1);
        assertThat(selection.skippedMarked()).isEqualTo(1);
        assertThat(selection.skippedNotDraftable()).isEqualTo(1);
        assertThat(selection.selected().getFirst().supplierId()).isEqualTo(501L);
    }

    @Test
    void capsTheBatchAtTheTopHundredEligibleLinesByValue() {
        List<RetailShadowDtos.Line> lines = new ArrayList<>();
        for (int index = 1; index <= 101; index++) {
            lines.add(line("SKU-" + index, "REORDER", true, String.valueOf(index),
                    "LANDED_EX_GST", "1", "SUP-1", 1000L + index));
        }

        AiReplenishmentDraftService.Selection selection = AiReplenishmentDraftService.select(
                lines, Map.of("SUP-1", 501L), Set.of(), AiReplenishmentDraftService.DEFAULT_MAX_ORDERS);

        assertThat(selection.selected()).hasSize(AiReplenishmentDraftService.MAX_LINES);
        assertThat(selection.skippedByLimit()).isEqualTo(1);
        assertThat(selection.selected().getFirst().line().skuId()).isEqualTo("SKU-101");
        assertThat(selection.selected().getLast().line().skuId()).isEqualTo("SKU-2");
        assertThat(selection.selected()).noneMatch(candidate -> candidate.line().skuId().equals("SKU-1"));
    }

    @Test
    void capsTheFirstPilotAtTheTopSupplierPurchaseOrders() {
        List<RetailShadowDtos.Line> lines = new ArrayList<>();
        Map<String, Long> supplierIds = new java.util.HashMap<>();
        for (int index = 1; index <= 12; index++) {
            String supplier = "SUP-" + index;
            lines.add(line("SKU-" + index, "REORDER", true, String.valueOf(index),
                    "CATALOGUE_EX_GST", "1", supplier, 1000L + index));
            supplierIds.put(supplier, 500L + index);
        }

        AiReplenishmentDraftService.Selection selection = AiReplenishmentDraftService.select(
                lines, supplierIds, Set.of(), 10);

        assertThat(selection.selected()).hasSize(10);
        assertThat(selection.skippedByLimit()).isZero();
        assertThat(selection.skippedByOrderLimit()).isEqualTo(2);
        assertThat(selection.selected()).extracting(candidate -> candidate.line().skuId())
                .containsExactly("SKU-12", "SKU-11", "SKU-10", "SKU-9", "SKU-8", "SKU-7",
                        "SKU-6", "SKU-5", "SKU-4", "SKU-3");
    }

    @Test
    void rejectsDraftCreationWhileReplenishmentIsStillShadow() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        RetailShadowService shadowService = mock(RetailShadowService.class);
        RetailShadowPosLookup posLookup = mock(RetailShadowPosLookup.class);
        OrderService orderService = mock(OrderService.class);
        when(shadowService.tenantFor(55L)).thenReturn("skr");
        when(shadowService.snapshot(55L, 87L, true)).thenReturn(snapshot("SHADOW"));
        AiReplenishmentDraftService service = new AiReplenishmentDraftService(
                jdbc, shadowService, posLookup, orderService, new ObjectMapper(),
                AiReplenishmentDraftService.DEFAULT_MAX_ORDERS);

        assertThatThrownBy(() -> service.create(55L, 87L, "key-1", "rec_test",
                new AuthUser(7L, "shawn", true, 87L, 55L)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("SHADOW");
        verify(orderService, never()).create(any());
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void createsOneDraftPurchaseOrderPerSupplierForExecutableLines() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        RetailShadowService shadowService = mock(RetailShadowService.class);
        RetailShadowPosLookup posLookup = mock(RetailShadowPosLookup.class);
        OrderService orderService = mock(OrderService.class);
        when(shadowService.tenantFor(55L)).thenReturn("skr");
        when(shadowService.snapshot(55L, 87L, true)).thenReturn(snapshot("EXECUTABLE"));
        when(posLookup.supplierIds(anyLong(), anyString(), anyList()))
                .thenReturn(Map.of("SUP-1", 501L, "SUP-2", 502L));
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        AtomicInteger ids = new AtomicInteger();
        when(orderService.create(any(CreateOrderRequest.class))).thenAnswer(invocation -> {
            CreateOrderRequest request = invocation.getArgument(0);
            Order order = new Order();
            order.setId((long) ids.incrementAndGet());
            order.setInvoiceNumber(request.getInvoiceNumber());
            order.setFromId(request.getFromId());
            order.setTotalCost(request.getLines().stream()
                    .map(line -> line.getUnitPrice().multiply(line.getQuantity()))
                    .reduce(BigDecimal.ZERO, BigDecimal::add));
            return order;
        });
        AiReplenishmentDraftService service = new AiReplenishmentDraftService(
                jdbc, shadowService, posLookup, orderService, new ObjectMapper(),
                AiReplenishmentDraftService.DEFAULT_MAX_ORDERS);

        AiReplenishmentDraftDtos.Result result = service.create(55L, 87L, "key-1", "rec_test",
                new AuthUser(7L, "shawn", true, 87L, 55L));

        assertThat(result.includedLines()).isEqualTo(3);
        assertThat(result.supplierCount()).isEqualTo(2);
        assertThat(result.skippedNoCost()).isZero();
        assertThat(result.skippedByOrderLimit()).isZero();
        assertThat(result.orders()).hasSize(2);
        assertThat(result.orders()).extracting(AiReplenishmentDraftDtos.DraftOrder::supplierId)
                .containsExactlyInAnyOrder(501L, 502L);
        assertThat(result.orders()).allMatch(order -> order.invoiceNumber().startsWith("AI-20261222-rec_test-"));
        verify(orderService, times(2)).create(any(CreateOrderRequest.class));
        verify(jdbc, times(2)).update(anyString(), any(Object[].class));
    }

    private static RetailShadowDtos.Snapshot snapshot(String mode) {
        RetailShadowDtos.Summary summary = new RetailShadowDtos.Summary(
                3, 36.0, "90.00", 0, 0, 1, 0, 0, 0, 0, Map.of());
        List<RetailShadowDtos.Line> lines = List.of(
                line("SKU-1", "REORDER", true, "30.00", "LANDED_EX_GST", "10.00", "SUP-1", 101L),
                line("SKU-2", "REORDER", true, "20.00", "LANDED_EX_GST", "5.00", "SUP-2", 102L),
                line("SKU-3", "REORDER", true, "40.00", "CATALOGUE_EX_GST", "10.00", "SUP-1", 103L));
        RetailShadowDtos.Replenishment replenishment = new RetailShadowDtos.Replenishment(
                "rec_test", "PENDING_APPROVAL", "2026-12-22", mode, summary, lines);
        return new RetailShadowDtos.Snapshot(
                true, RetailShadowDtos.STATE_READY, null, "skr", "main", "2026-12-22",
                "2026-12-22T00:00:00Z",
                Map.of(
                        "forecast", new RetailShadowDtos.Capability("READY", "CERTIFIED", 1d, List.of()),
                        "replenishment", new RetailShadowDtos.Capability("READY", mode, 1d, List.of()),
                        "pricing", new RetailShadowDtos.Capability("READY", "ADVISORY", 1d, List.of())),
                null, replenishment, null, List.of(), List.of(), null);
    }

    private static RetailShadowDtos.Line line(
            String skuId,
            String status,
            boolean draftAllowed,
            String value,
            String costSource,
            String unitCost,
            String supplierSourceId,
            Long posProductId) {
        return new RetailShadowDtos.Line(
                skuId, "Product " + skuId, status, "HIGH", 12.0, value, 2.0, 1.0,
                "Supplier", "HIGH", "OK", List.of(), draftAllowed, posProductId, 1.0, 0.0, 7,
                "Supplier", supplierSourceId, costSource, unitCost);
    }
}
