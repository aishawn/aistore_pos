package com.orithos.modules.ai.pricing;

import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.product.CompetitorReferenceService;
import com.orithos.modules.product.ShopfrontProductOfferService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.time.ZoneId;
import java.time.Instant;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PriceSuggestionServiceTest {

    @SuppressWarnings("unchecked")
    private static PriceSuggestionService mockedService(JdbcTemplate jdbc) {
        return mockedService(jdbc, mock(CompetitorReferenceService.class));
    }

    @SuppressWarnings("unchecked")
    private static PriceSuggestionService mockedService(JdbcTemplate jdbc, CompetitorReferenceService market) {
        BusinessTimezoneService timezone = mock(BusinessTimezoneService.class);
        when(timezone.zoneForVendor(1L)).thenReturn(ZoneId.of("Australia/Melbourne"));
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(2L);
        return new PriceSuggestionService(jdbc, timezone, market, new PricingProperties());
    }

    @Test
    void usesCanonicalNetCompletedSalesForThe28BusinessDaysInVendorTimezone() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        PriceSuggestionService service = mockedService(jdbc);

        PriceSuggestionPage page = service.page(1L, 87L, 0.30, 0, 80, null);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> arguments = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).query(sql.capture(), any(RowMapper.class), arguments.capture());
        assertArrayEquals(new Object[]{"Australia/Melbourne", 87L, 87L, 80, 0}, arguments.getValue());
        String query = sql.getValue();
        assertTrue(query.contains("s.status = 'COMPLETED'"));
        assertTrue(query.contains("s.refund_reason IS NULL"));
        assertTrue(query.contains("s.linked_sale_id IS NULL"));
        assertTrue(query.contains("COALESCE(s.total_price, 0) >= 0"));
        assertTrue(query.contains("BETWEEN b.today - 27 AND b.today"));
        assertTrue(query.contains("ORDER BY COALESCE(sold.units, 0) DESC, p.name, p.id"));
        assertTrue(query.contains("COALESCE(inv.total_qty, 0) AS on_hand"));
        assertTrue(query.contains("product_price_change ppc"));
        assertTrue(query.contains("ppc.old_price IS NOT NULL"));
        assertEquals(2L, page.total());
        assertEquals(1, page.page());
        assertEquals(80, page.size());
        assertEquals(PriceSuggestionService.ENGINE_VERSION, page.engineVersion());
    }

    @Test
    void costPrecedenceIsLandedThenAverageThenLedgerCostThenSafeCatalogueCost() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        PriceSuggestionService service = mockedService(jdbc);
        service.page(1L, 87L, 0.30, 0, 80, null);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), any(RowMapper.class), any(Object[].class));
        String query = sql.getValue();
        int percentage = query.indexOf("COALESCE(p.cost_percentage, 0) <> 0 THEN NULL");
        int landed = query.indexOf("WHEN pc.landed_cost > 0 THEN pc.landed_cost");
        int average = query.indexOf("WHEN pc.average_cost > 0 THEN pc.average_cost");
        int ledger = query.indexOf("WHEN pc.cost > 0 THEN pc.cost");
        int catalogue = query.indexOf("p.shopfront_source_updated_at IS NULL OR p.case_cost IS NOT NULL");
        assertTrue(percentage >= 0 && percentage < landed && landed < average && average < ledger && ledger < catalogue);
    }

    @Test
    void searchMatchesNameBarcodeSupplierRegionAndVintageAndStaysScopedToOutlet() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        PriceSuggestionService service = mockedService(jdbc);

        service.page(1L, 87L, 0.30, 0, 80, "  Shiraz  ");

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> arguments = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).query(sql.capture(), any(RowMapper.class), arguments.capture());
        assertEquals(10, arguments.getValue().length);
        assertArrayEquals(new Object[]{"Australia/Melbourne", 87L, 87L,
                "%Shiraz%", "%Shiraz%", "%Shiraz%", "%Shiraz%", "%Shiraz%", 80, 0}, arguments.getValue());
        String query = sql.getValue();
        assertTrue(query.contains("p.name ILIKE ?"));
        assertTrue(query.contains("product_barcode pb"));
        assertTrue(query.contains("product_supplier ps"));
        assertTrue(query.contains("p.region ILIKE ?"));
        assertTrue(query.contains("p.vintage ILIKE ?"));
        assertTrue(query.contains("WHERE p.outlet_id = ?"));

        ArgumentCaptor<Object[]> countArguments = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).queryForObject(anyString(), eq(Long.class), countArguments.capture());
        assertArrayEquals(new Object[]{87L, "%Shiraz%", "%Shiraz%", "%Shiraz%", "%Shiraz%", "%Shiraz%"},
                countArguments.getValue());
    }

    @Test
    void normalizesMarginLimitOffsetAndWhitespace() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        PriceSuggestionService service = mockedService(jdbc);

        PriceSuggestionPage page = service.page(1L, 87L, 1.5, -5, 1000, "  Shiraz  ");

        assertEquals(0.30, page.marginTarget());
        assertEquals(100, page.size());
        assertEquals(1, page.page());
        ArgumentCaptor<Object[]> arguments = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).query(anyString(), any(RowMapper.class), arguments.capture());
        assertEquals(100, arguments.getValue()[8]);
        assertEquals(0, arguments.getValue()[9]);
        assertEquals(0.35, PriceSuggestionService.normalizeMargin(0.35));
        assertEquals(0.30, PriceSuggestionService.normalizeMargin(0));
    }

    @Test
    void returnsCostProvenanceOnlyWhenTheLandedCostWon() {
        PriceSuggestionService.SuggestionRow landed = new PriceSuggestionService.SuggestionRow(
                1L, "Shiraz", "STANDARD", "Wine", "932", 12.5, 750, " 2022 ",
                10.0, 8.0, "product_cost.landed_cost", "AS_RECORDED", "2026-12-20T00:00:00Z",
                25.0, 10.0, 5.0, 40.0, 1.0);
        PriceSuggestionView view = PriceSuggestionService.evaluate(landed, 0.30, 1L, 87L, verifiedMarket(), 0.30);

        assertEquals("raise", view.status());
        assertEquals(12.60, view.suggestedPrice());
        assertEquals("product_cost.landed_cost", view.costSource());
        assertEquals("AS_RECORDED", view.costBasis());
        assertEquals("2026-12-20T00:00:00Z", view.costObservedAt());
        assertEquals(25.0, view.costSampleUnits());
        assertEquals("932", view.sku());
        assertEquals("2022", view.vintage());
        assertEquals(12.5, view.abv());
        assertEquals(750, view.volumeMl());
        assertEquals(40.0, view.soldUnits());
        assertTrue(view.reasonCodes().contains("MARGIN_BELOW_TARGET"));

        PriceSuggestionService.SuggestionRow average = new PriceSuggestionService.SuggestionRow(
                2L, "Shiraz", "STANDARD", "Wine", "933", 12.5, 750, "2022",
                10.0, 8.0, "product_cost.average_cost", "AS_RECORDED", "2026-12-20T00:00:00Z",
                25.0, 10.0, 5.0, 40.0, 1.0);
        PriceSuggestionView fallback = PriceSuggestionService.evaluate(average, 0.30);
        assertEquals("product_cost.average_cost", fallback.costSource());
        assertNull(fallback.costBasis());
        assertNull(fallback.costObservedAt());
        assertNull(fallback.costSampleUnits());
    }

    @Test
    void negativeStockAndPercentageCostCannotProduceANumericSuggestion() {
        PriceSuggestionService.SuggestionRow negativeStock = new PriceSuggestionService.SuggestionRow(
                1L, "Shiraz", "STANDARD", "Wine", "932", null, 750, null,
                5.0, 4.0, "product_cost.landed_cost", null, null, null, 10.0, -13.0, 40.0, 1.0);
        PriceSuggestionView blocked = PriceSuggestionService.evaluate(negativeStock, 0.30);
        assertEquals("review_stock", blocked.status());
        assertNull(blocked.suggestedPrice());
        assertNull(blocked.suggestedListPrice());

        PriceSuggestionService.SuggestionRow percentageCost = new PriceSuggestionService.SuggestionRow(
                2L, "Shiraz", "STANDARD", "Wine", "933", null, 750, null,
                10.0, null, "cost_percentage", null, null, null, 10.0, 5.0, 40.0, 1.0);
        PriceSuggestionView missing = PriceSuggestionService.evaluate(percentageCost, 0.30);
        assertEquals("missing_cost", missing.status());
        assertNotNull(missing.reasonCodes());
        assertTrue(missing.reasonCodes().contains("COST_PERCENTAGE_UNSUPPORTED"));
    }

    @Test
    void unverifiedStaleOrIncompleteCostEvidenceCannotProduceAnExecutableRaise() {
        PriceSuggestionService.GuardContext current = new PriceSuggestionService.GuardContext(
                Instant.parse("2026-12-31T00:00:00Z"), 90, 14);
        PriceSuggestionService.SuggestionRow landed = new PriceSuggestionService.SuggestionRow(
                1L, "Shiraz", "STANDARD", "Wine", "932", null, 750, null,
                10.0, 8.0, "product_cost.landed_cost", "AS_RECORDED", "2026-12-20T00:00:00Z",
                10.0, 10.0, 5.0, 40.0, 1.0);
        PriceSuggestionView fresh = PriceSuggestionService.evaluate(landed, 0.30, 1L, 87L,
                verifiedMarket(), 0.30, current);
        assertEquals("raise", fresh.status());
        assertEquals(12.60, fresh.suggestedPrice());
        assertNull(fresh.cooldownUntil());

        PriceSuggestionService.SuggestionRow fallback = new PriceSuggestionService.SuggestionRow(
                2L, "Shiraz", "STANDARD", "Wine", "932", null, 750, null,
                10.0, 8.0, "product_cost.average_cost", "AS_RECORDED", "2026-12-20T00:00:00Z",
                10.0, 10.0, 5.0, 40.0, 1.0);
        assertCostBlocked(fallback, current, "COST_SOURCE_UNVERIFIED");

        PriceSuggestionService.SuggestionRow unverifiedBasis = new PriceSuggestionService.SuggestionRow(
                3L, "Shiraz", "STANDARD", "Wine", "932", null, 750, null,
                10.0, 8.0, "product_cost.landed_cost", "INCLUDES_GST", "2026-12-20T00:00:00Z",
                10.0, 10.0, 5.0, 40.0, 1.0);
        assertCostBlocked(unverifiedBasis, current, "COST_BASIS_UNVERIFIED");

        PriceSuggestionService.SuggestionRow noObservationTime = new PriceSuggestionService.SuggestionRow(
                4L, "Shiraz", "STANDARD", "Wine", "932", null, 750, null,
                10.0, 8.0, "product_cost.landed_cost", "AS_RECORDED", null,
                10.0, 10.0, 5.0, 40.0, 1.0);
        assertCostBlocked(noObservationTime, current, "COST_OBSERVED_AT_MISSING");

        PriceSuggestionService.SuggestionRow stale = new PriceSuggestionService.SuggestionRow(
                5L, "Shiraz", "STANDARD", "Wine", "932", null, 750, null,
                10.0, 8.0, "product_cost.landed_cost", "AS_RECORDED", "2026-09-01T00:00:00Z",
                10.0, 10.0, 5.0, 40.0, 1.0);
        assertCostBlocked(stale, current, "COST_STALE");

        PriceSuggestionService.SuggestionRow noSample = new PriceSuggestionService.SuggestionRow(
                6L, "Shiraz", "STANDARD", "Wine", "932", null, 750, null,
                10.0, 8.0, "product_cost.landed_cost", "AS_RECORDED", "2026-12-20T00:00:00Z",
                0.0, 10.0, 5.0, 40.0, 1.0);
        assertCostBlocked(noSample, current, "COST_PROVENANCE_INCOMPLETE");
    }

    @Test
    void recentDefaultPriceChangeEntersCooldownAndReturnsItsDeadline() {
        PriceSuggestionService.SuggestionRow changed = new PriceSuggestionService.SuggestionRow(
                1L, "Shiraz", "STANDARD", "Wine", "932", null, 750, null,
                10.0, 8.0, "product_cost.landed_cost", "AS_RECORDED", "2026-12-20T00:00:00Z",
                10.0, 10.0, 5.0, 40.0, 1.0, Instant.parse("2026-12-25T03:00:00Z"));
        PriceSuggestionService.GuardContext during = new PriceSuggestionService.GuardContext(
                Instant.parse("2026-12-31T00:00:00Z"), 90, 14);
        PriceSuggestionView blocked = PriceSuggestionService.evaluate(changed, 0.30, 1L, 87L,
                verifiedMarket(), 0.30, during);

        assertEquals("review_cooldown", blocked.status());
        assertTrue(blocked.reasonCodes().contains("PRICE_CHANGE_COOLDOWN"));
        assertEquals(12.60, blocked.marginCandidatePrice());
        assertNull(blocked.suggestedPrice());
        assertEquals("2027-01-08T03:00:00Z", blocked.cooldownUntil());

        PriceSuggestionService.GuardContext after = new PriceSuggestionService.GuardContext(
                Instant.parse("2027-01-08T03:00:01Z"), 90, 14);
        PriceSuggestionView settled = PriceSuggestionService.evaluate(changed, 0.30, 1L, 87L,
                verifiedMarket(), 0.30, after);
        assertEquals("raise", settled.status());
        assertEquals(12.60, settled.suggestedPrice());
        assertNull(settled.cooldownUntil());
        assertNotEquals(blocked.suggestionId(), settled.suggestionId());
    }

    @Test
    void manualPriceLockPausesRaiseUntilExpiryOrUnlock() {
        Instant now = Instant.parse("2026-12-31T00:00:00Z");
        PriceSuggestionService.GuardContext guard = new PriceSuggestionService.GuardContext(now, 90, 14);
        PriceSuggestionService.SuggestionRow base = new PriceSuggestionService.SuggestionRow(
                1L, "Shiraz", "STANDARD", "Wine", "932", null, 750, null,
                10.0, 8.0, "product_cost.landed_cost", "AS_RECORDED", "2026-12-20T00:00:00Z",
                10.0, 10.0, 5.0, 40.0, 1.0, null, false, null, null);
        PriceSuggestionView unlocked = PriceSuggestionService.evaluate(base, 0.30, 1L, 87L,
                verifiedMarket(), 0.30, guard);
        assertEquals("raise", unlocked.status());

        PriceSuggestionService.SuggestionRow locked = new PriceSuggestionService.SuggestionRow(
                1L, "Shiraz", "STANDARD", "Wine", "932", null, 750, null,
                10.0, 8.0, "product_cost.landed_cost", "AS_RECORDED", "2026-12-20T00:00:00Z",
                10.0, 10.0, 5.0, 40.0, 1.0, null, true,
                Instant.parse("2027-01-05T00:00:00Z"), "Wait for supplier meeting");
        PriceSuggestionView held = PriceSuggestionService.evaluate(locked, 0.30, 1L, 87L,
                verifiedMarket(), 0.30, guard);
        assertEquals("review_locked", held.status());
        assertTrue(held.reasonCodes().contains("MANUAL_PRICE_LOCK"));
        assertTrue(held.reason().contains("Wait for supplier meeting"));
        assertEquals(12.60, held.marginCandidatePrice());
        assertNull(held.suggestedPrice());
        assertNull(held.suggestedListPrice());
        assertNotEquals(unlocked.suggestionId(), held.suggestionId());

        PriceSuggestionService.GuardContext expired = new PriceSuggestionService.GuardContext(
                Instant.parse("2027-01-05T00:00:00Z"), 90, 14);
        PriceSuggestionView released = PriceSuggestionService.evaluate(locked, 0.30, 1L, 87L,
                verifiedMarket(), 0.30, expired);
        assertEquals("raise", released.status());
        assertEquals(12.60, released.suggestedPrice());

        PriceSuggestionService.SuggestionRow indefinite = new PriceSuggestionService.SuggestionRow(
                1L, "Shiraz", "STANDARD", "Wine", "932", null, 750, null,
                10.0, 8.0, "product_cost.landed_cost", "AS_RECORDED", "2026-12-20T00:00:00Z",
                10.0, 10.0, 5.0, 40.0, 1.0, null, true, null, null);
        PriceSuggestionView heldIndefinitely = PriceSuggestionService.evaluate(indefinite, 0.30, 1L, 87L,
                verifiedMarket(), 0.30, guard);
        assertEquals("review_locked", heldIndefinitely.status());
        assertTrue(heldIndefinitely.reasonCodes().contains("MANUAL_PRICE_LOCK"));
        assertTrue(heldIndefinitely.reason().contains("No reason recorded"));
    }

    @Test
    void activePromotionOrFailedLookupPausesRaise() {
        Instant now = Instant.parse("2026-12-31T00:00:00Z");
        PriceSuggestionService.SuggestionRow row = new PriceSuggestionService.SuggestionRow(
                1L, "Shiraz", "STANDARD", "Wine", "932", null, 750, null,
                10.0, 8.0, "product_cost.landed_cost", "AS_RECORDED", "2026-12-20T00:00:00Z",
                10.0, 10.0, 5.0, 40.0, 1.0);
        PriceSuggestionService.GuardContext promoting = new PriceSuggestionService.GuardContext(
                now, 90, 14, Map.of(1L, "Weekend Sale"), false);
        PriceSuggestionView inPromotion = PriceSuggestionService.evaluate(row, 0.30, 1L, 87L,
                verifiedMarket(), 0.30, promoting);
        assertEquals("review_promotion", inPromotion.status());
        assertTrue(inPromotion.reasonCodes().contains("PROMOTION_ACTIVE"));
        assertTrue(inPromotion.reason().contains("Weekend Sale"));
        assertEquals(12.60, inPromotion.marginCandidatePrice());
        assertNull(inPromotion.suggestedPrice());

        PriceSuggestionService.GuardContext unavailable = new PriceSuggestionService.GuardContext(
                now, 90, 14, Map.of(), true);
        PriceSuggestionView failedLookup = PriceSuggestionService.evaluate(row, 0.30, 1L, 87L,
                verifiedMarket(), 0.30, unavailable);
        assertEquals("review_promotion", failedLookup.status());
        assertTrue(failedLookup.reasonCodes().contains("PROMOTION_STATUS_UNAVAILABLE"));
        assertNull(failedLookup.suggestedPrice());
        assertEquals(12.60, failedLookup.marginCandidatePrice());

        PriceSuggestionService.GuardContext otherPromotion = new PriceSuggestionService.GuardContext(
                now, 90, 14, Map.of(2L, "Other Sale"), false);
        PriceSuggestionView unaffected = PriceSuggestionService.evaluate(row, 0.30, 1L, 87L,
                verifiedMarket(), 0.30, otherPromotion);
        assertEquals("raise", unaffected.status());
        assertEquals(12.60, unaffected.suggestedPrice());
    }

    private static void assertCostBlocked(PriceSuggestionService.SuggestionRow row,
                                          PriceSuggestionService.GuardContext guard, String code) {
        PriceSuggestionView view = PriceSuggestionService.evaluate(row, 0.30, 1L, 87L,
                verifiedMarket(), 0.30, guard);
        assertEquals("review_cost", view.status());
        assertTrue(view.reasonCodes().contains(code), "expected " + code + " in " + view.reasonCodes());
        assertNull(view.suggestedPrice());
        assertNull(view.suggestedListPrice());
        assertEquals(12.60, view.marginCandidatePrice());
    }

    @Test
    void suggestionIdentityIsStableForIdenticalInputsAndChangesWithInputsOrScope() {
        PriceSuggestionService.SuggestionRow row = new PriceSuggestionService.SuggestionRow(
                1L, "Shiraz", "STANDARD", "Wine", "932", 12.5, 750, "2022",
                10.5, 8.0, "product_cost.landed_cost", "AS_RECORDED", "2026-12-20T00:00:00Z",
                25.0, 10.0, 5.0, 40.0, 1.0);

        PriceSuggestionView first = PriceSuggestionService.evaluate(row, 0.30, 1L, 87L, verifiedMarket(), 0.30);
        PriceSuggestionView same = PriceSuggestionService.evaluate(row, 0.30, 1L, 87L, verifiedMarket(), 0.30);
        assertEquals(first.inputsHash(), same.inputsHash());
        assertEquals(first.suggestionId(), same.suggestionId());
        assertEquals(64, first.inputsHash().length());
        assertEquals("pr-" + first.inputsHash(), first.suggestionId());
        assertEquals(67, first.suggestionId().length());

        assertNotEquals(first.suggestionId(),
                PriceSuggestionService.evaluate(row, 0.35, 1L, 87L, verifiedMarket(), 0.30).suggestionId());
        assertNotEquals(first.suggestionId(),
                PriceSuggestionService.evaluate(row, 0.30, 1L, 88L, verifiedMarket(), 0.30).suggestionId());
        PriceSuggestionService.SuggestionRow changedPrice = new PriceSuggestionService.SuggestionRow(
                1L, "Shiraz", "STANDARD", "Wine", "932", 12.5, 750, "2022",
                11.0, 8.0, "product_cost.landed_cost", "AS_RECORDED", "2026-12-20T00:00:00Z",
                25.0, 10.0, 5.0, 40.0, 1.0);
        assertNotEquals(first.suggestionId(),
                PriceSuggestionService.evaluate(changedPrice, 0.30, 1L, 87L, verifiedMarket(), 0.30).suggestionId());
    }

    @Test
    void singleProductVerificationUsesTheSameScopedQueryAndReturnsNothingWhenAbsent() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        PriceSuggestionService service = mockedService(jdbc);

        assertNull(service.suggestionForProduct(1L, 87L, 42L, 0.30));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> arguments = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).query(sql.capture(), any(RowMapper.class), arguments.capture());
        assertArrayEquals(new Object[]{"Australia/Melbourne", 87L, 87L, 42L, 1, 0}, arguments.getValue());
        assertTrue(sql.getValue().contains("AND p.id = ?"));
        assertTrue(sql.getValue().contains("s.status = 'COMPLETED'"));
        assertTrue(sql.getValue().contains("LIMIT ? OFFSET ?"));
    }

    @Test
    void verifiedMarketConflictSuppressesTheMarginRaise() {
        PriceSuggestionService.SuggestionRow row = marketTestRow();
        PriceSuggestionView base = PriceSuggestionService.evaluate(row, 0.30, 1L, 87L, verifiedMarket(), 0.30);
        PriceSuggestionView guarded = PriceSuggestionService.evaluate(row, 0.30, 1L, 87L,
                new PriceSuggestionService.MarketContext(8.0, 0.25, 2, "OK"));

        assertEquals("raise", base.status());
        assertEquals("review_market", guarded.status());
        assertNull(guarded.suggestedPrice());
        assertNull(guarded.suggestedMargin());
        assertNull(guarded.suggestedNetPrice());
        assertNull(guarded.suggestedListPrice());
        assertEquals(12.60, guarded.marginCandidatePrice());
        assertEquals("OK", guarded.marketStatus());
        assertEquals(8.0, guarded.marketReferenceUnitPrice());
        assertEquals(2, guarded.marketSourceCount());
        assertEquals(0.575, guarded.marketCandidateGapPct(), 0.00001);
        assertTrue(guarded.reasonCodes().contains("MARGIN_BELOW_TARGET"));
        assertTrue(guarded.reasonCodes().contains("ABOVE_VERIFIED_MARKET"));
        assertTrue(guarded.reason().contains("verified local market"));
        assertNotEquals(base.suggestionId(), guarded.suggestionId());
    }

    @Test
    void marketCandidateGapAloneIsEnoughToBlockARaise() {
        PriceSuggestionService.SuggestionRow row = marketTestRow();
        PriceSuggestionView guarded = PriceSuggestionService.evaluate(row, 0.30, 1L, 87L,
                new PriceSuggestionService.MarketContext(9.5, 10.0 / 9.5 - 1, 2, "OK"));

        assertEquals("review_market", guarded.status());
        assertNull(guarded.suggestedPrice());
    }

    @Test
    void freshWithinRangeLeavesTheRaiseButStaleMarketRequiresReview() {
        PriceSuggestionService.SuggestionRow row = marketTestRow();
        PriceSuggestionView near = PriceSuggestionService.evaluate(row, 0.30, 1L, 87L,
                new PriceSuggestionService.MarketContext(11.0, 10.0 / 11.0 - 1, 2, "OK"));
        assertEquals("raise", near.status());
        assertEquals(12.60, near.suggestedPrice());
        assertNull(near.marginCandidatePrice());

        PriceSuggestionView stale = PriceSuggestionService.evaluate(row, 0.30, 1L, 87L,
                new PriceSuggestionService.MarketContext(8.0, 0.25, 2, "STALE"));
        assertEquals("review_market", stale.status());
        assertNull(stale.suggestedPrice());
        assertEquals(12.60, stale.marginCandidatePrice());
        assertEquals("STALE", stale.marketStatus());
        assertTrue(stale.reasonCodes().contains("MARKET_REFERENCE_STALE"));
    }

    @Test
    void missingMarketReferenceBlocksAnOtherwiseValidRaise() {
        PriceSuggestionView noMarket = PriceSuggestionService.evaluate(marketTestRow(), 0.30, 1L, 87L);

        assertEquals("review_market", noMarket.status());
        assertNull(noMarket.suggestedPrice());
        assertEquals(12.60, noMarket.marginCandidatePrice());
        assertEquals("UNAVAILABLE", noMarket.marketStatus());
        assertTrue(noMarket.reasonCodes().contains("MARKET_REFERENCE_UNAVAILABLE"));
    }

    @Test
    void oversizedSingleReviewRaiseIsHeldForCostReview() {
        PriceSuggestionService.SuggestionRow row = new PriceSuggestionService.SuggestionRow(
                1L, "Shiraz", "STANDARD", "Wine", "932", 12.5, 750, null,
                10.0, 8.0, "product_cost.landed_cost", "AS_RECORDED", "2026-12-20T00:00:00Z",
                25.0, 10.0, 5.0, 40.0, 1.0);
        PriceSuggestionView capped = PriceSuggestionService.evaluate(row, 0.30, 1L, 87L, verifiedMarket(), 0.20);

        assertEquals("review_cost", capped.status());
        assertNull(capped.suggestedPrice());
        assertEquals(12.60, capped.marginCandidatePrice());
        assertTrue(capped.reasonCodes().contains("RAISE_EXCEEDS_MAX_STEP"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void pageReadsTheSingleUnitMarketTierAndFailsClosedIfItIsUnavailable() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        CompetitorReferenceService market = mock(CompetitorReferenceService.class);
        PriceSuggestionService service = mockedService(jdbc, market);
        org.mockito.Mockito.when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenReturn(List.of(marketTestRow()));
        org.mockito.Mockito.when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(1L);
        Map<String, Object> tier = new HashMap<>();
        tier.put("quantity", 1);
        tier.put("referenceUnitPrice", 8.0);
        tier.put("gapPct", 0.25);
        tier.put("sourceCount", 2);
        tier.put("status", "OK");
        Map<String, Object> reference = new HashMap<>();
        reference.put("productId", 1L);
        reference.put("tiers", List.of(tier));
        when(market.forProducts(1L, 87L, List.of(1L))).thenReturn(List.of(reference));

        PriceSuggestionPage page = service.page(1L, 87L, 0.30, 0, 80, null);

        assertEquals("review_market", page.items().getFirst().status());
        verify(market).forProducts(1L, 87L, List.of(1L));

        when(market.forProducts(1L, 87L, List.of(1L))).thenThrow(new IllegalStateException("market down"));
        PriceSuggestionView unavailable = service.page(1L, 87L, 0.30, 0, 80, null).items().getFirst();
        assertEquals("review_market", unavailable.status());
        assertTrue(unavailable.reasonCodes().contains("MARKET_REFERENCE_UNAVAILABLE"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void pageFailsClosedWhenPromotionStatusCannotBeVerified() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        CompetitorReferenceService market = mock(CompetitorReferenceService.class);
        ShopfrontProductOfferService promotions = mock(ShopfrontProductOfferService.class);
        BusinessTimezoneService timezone = mock(BusinessTimezoneService.class);
        when(timezone.zoneForVendor(any())).thenReturn(ZoneId.of("Australia/Melbourne"));
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenReturn(List.of(marketTestRow()));
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(1L);
        when(market.forProducts(1L, 87L, List.of(1L))).thenReturn(List.of());
        PriceSuggestionService service = new PriceSuggestionService(
                jdbc, timezone, market, new PricingProperties(), promotions);

        when(promotions.activePromotions(1L, 87L, List.of(1L), Duration.ofHours(24)))
                .thenReturn(Map.of(1L, "Weekend Sale"));
        PriceSuggestionView promoted = service.page(1L, 87L, 0.30, 0, 80, null).items().getFirst();
        assertEquals("review_promotion", promoted.status());
        assertTrue(promoted.reasonCodes().contains("PROMOTION_ACTIVE"));
        assertEquals(12.60, promoted.marginCandidatePrice());
        assertNull(promoted.suggestedPrice());

        when(promotions.activePromotions(1L, 87L, List.of(1L), Duration.ofHours(24)))
                .thenThrow(new IllegalStateException("promotion snapshot missing"));
        PriceSuggestionView unavailable = service.page(1L, 87L, 0.30, 0, 80, null).items().getFirst();
        assertEquals("review_promotion", unavailable.status());
        assertTrue(unavailable.reasonCodes().contains("PROMOTION_STATUS_UNAVAILABLE"));
        assertNull(unavailable.suggestedPrice());
    }

    @Test
    @SuppressWarnings("unchecked")
    void pageUsesTheMarketTierThatMatchesTheSuggestionPriceTier() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        CompetitorReferenceService market = mock(CompetitorReferenceService.class);
        PriceSuggestionService service = mockedService(jdbc, market);
        PriceSuggestionService.SuggestionRow tenPack = new PriceSuggestionService.SuggestionRow(
                1L, "VB CAN 10PK 375ML", "STANDARD", "Beer", "932", null, 375, null,
                3.399, 2.5, "product_cost.landed_cost", "AS_RECORDED", "2026-12-20T00:00:00Z",
                25.0, 10.0, 5.0, 40.0, 10.0);
        org.mockito.Mockito.when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenReturn(List.of(tenPack));
        org.mockito.Mockito.when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(1L);
        Map<String, Object> reference = new HashMap<>();
        reference.put("productId", 1L);
        reference.put("tiers", List.of(
                marketTier(1, 1.0, 2.399, 2, "OK"),
                marketTier(10, 3.5, 3.399 / 3.5 - 1, 2, "OK")));
        when(market.forProducts(1L, 87L, List.of(1L))).thenReturn(List.of(reference));

        PriceSuggestionView near = service.page(1L, 87L, 0.30, 0, 80, null).items().getFirst();
        assertEquals("raise", near.status());
        assertEquals(3.95, near.suggestedPrice());

        reference.put("tiers", List.of(
                marketTier(1, 1.0, 2.399, 2, "OK"),
                marketTier(10, 3.0, 3.399 / 3.0 - 1, 2, "OK")));
        PriceSuggestionView conflict = service.page(1L, 87L, 0.30, 0, 80, null).items().getFirst();
        assertEquals("review_market", conflict.status());
        assertEquals(2, conflict.marketSourceCount());
    }

    @Test
    @SuppressWarnings("unchecked")
    void metricsEvaluatesTheWholeQueueWithoutPagination() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        CompetitorReferenceService market = mock(CompetitorReferenceService.class);
        PriceSuggestionService service = mockedService(jdbc, market);
        org.mockito.Mockito.when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenReturn(List.of(marketTestRow()));
        Map<String, Object> reference = new HashMap<>();
        reference.put("productId", 1L);
        reference.put("tiers", List.of(marketTier(1, 20.0, -0.30, 2, "OK")));
        when(market.forProducts(1L, 87L, List.of(1L))).thenReturn(List.of(reference));

        PriceSuggestionMetricsReport report = service.metrics(1L, 87L, 0.30, null);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> arguments = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).query(sql.capture(), any(RowMapper.class), arguments.capture());
        assertArrayEquals(new Object[]{"Australia/Melbourne", 87L, 87L}, arguments.getValue());
        assertTrue(sql.getValue().endsWith("ORDER BY p.id\n"));
        assertTrue(sql.getValue().contains("WHERE p.outlet_id = ?"));
        assertEquals(1, report.total());
        assertEquals(1, report.actionable());
        assertEquals(1, report.marketEvaluated());
        assertEquals(100.0, report.marketCoveragePct());
        assertEquals(PriceSuggestionService.ENGINE_VERSION, report.engineVersion());
    }

    @Test
    @SuppressWarnings("unchecked")
    void metricsParsesPromotionsOnceAcrossAllEvaluationBatches() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        CompetitorReferenceService market = mock(CompetitorReferenceService.class);
        ShopfrontProductOfferService promotions = mock(ShopfrontProductOfferService.class);
        BusinessTimezoneService timezone = mock(BusinessTimezoneService.class);
        when(timezone.zoneForVendor(any())).thenReturn(ZoneId.of("Australia/Melbourne"));
        List<PriceSuggestionService.SuggestionRow> rows = IntStream.rangeClosed(1, 201)
                .mapToObj(id -> new PriceSuggestionService.SuggestionRow(
                        (long) id, "Shiraz " + id, "STANDARD", "Wine", "932", null, 750, null,
                        10.5, 8.0, "product_cost.landed_cost", "AS_RECORDED", "2026-12-20T00:00:00Z",
                        25.0, 10.0, 5.0, 40.0, 1.0))
                .toList();
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(rows);
        when(promotions.activePromotions(eq(1L), eq(87L), any(), any(Duration.class)))
                .thenReturn(Map.of());
        PriceSuggestionService service = new PriceSuggestionService(
                jdbc, timezone, market, new PricingProperties(), promotions);

        PriceSuggestionMetricsReport report = service.metrics(1L, 87L, 0.30, null);

        assertEquals(201, report.total());
        verify(promotions).activePromotions(eq(1L), eq(87L),
                argThat(ids -> ids.size() == 201), eq(Duration.ofHours(24)));
    }

    @Test
    void strategyLayerAddsBoundedClearanceOnlyWhenEnabledAndGuardsPass() {
        PricingProperties properties = new PricingProperties();
        properties.setStrategyEnabled(true);
        PricingStrategyEngine.Config strategy = properties.strategyConfig();
        PriceSuggestionService.GuardContext guard = new PriceSuggestionService.GuardContext(
                Instant.parse("2026-12-31T00:00:00Z"), 90, 14);
        PriceSuggestionService.SuggestionRow overstocked = new PriceSuggestionService.SuggestionRow(
                1L, "Shiraz", "STANDARD", "Wine", "932", null, 750, null,
                20.0, 8.0, "product_cost.landed_cost", "AS_RECORDED", "2026-12-20T00:00:00Z",
                25.0, 10.0, 100.0, 0.0, 1.0);

        PriceSuggestionView disabled = PriceSuggestionService.evaluate(
                overstocked, 0.30, 1L, 87L, verifiedMarket(), 0.30, guard, null);
        assertEquals("ok", disabled.status());
        assertNull(disabled.suggestedPrice());

        PriceSuggestionView clearance = PriceSuggestionService.evaluate(
                overstocked, 0.30, 1L, 87L, verifiedMarket(), 0.30, guard, strategy);
        assertEquals("clearance", clearance.status());
        assertEquals(15.0, clearance.suggestedPrice());
        assertTrue(clearance.suggestedMargin() >= 0.12);
        assertEquals(13.64, clearance.suggestedNetPrice());
        assertEquals(1.36, clearance.suggestedGst());
        assertTrue(clearance.reasonCodes().contains("STRATEGY_CLEARANCE"));

        PriceSuggestionView locked = PriceSuggestionService.evaluate(
                overstocked, 0.30, 1L, 87L, verifiedMarket(), 0.30,
                new PriceSuggestionService.GuardContext(guard.now(), 90, 14,
                        Map.of(1L, "Weekend Sale"), false), strategy);
        assertEquals("ok", locked.status());
        assertNull(locked.suggestedPrice());
    }

    @Test
    void strategyLayerAddsControlledLowerOnlyWithVerifiedMarketReference() {
        PricingProperties properties = new PricingProperties();
        properties.setStrategyEnabled(true);
        PricingStrategyEngine.Config strategy = properties.strategyConfig();
        PriceSuggestionService.GuardContext guard = new PriceSuggestionService.GuardContext(
                Instant.parse("2026-12-31T00:00:00Z"), 90, 14);
        PriceSuggestionService.SuggestionRow slowMoving = new PriceSuggestionService.SuggestionRow(
                1L, "Shiraz", "STANDARD", "Wine", "932", null, 750, null,
                20.0, 8.0, "product_cost.landed_cost", "AS_RECORDED", "2026-12-20T00:00:00Z",
                25.0, 10.0, 15.0, 5.0, 1.0);

        PriceSuggestionView lower = PriceSuggestionService.evaluate(
                slowMoving, 0.30, 1L, 87L,
                new PriceSuggestionService.MarketContext(15.0, -0.25, 2, "OK"),
                0.30, guard, strategy);
        assertEquals("lower", lower.status());
        assertEquals(16.0, lower.suggestedPrice());
        assertEquals(14.55, lower.suggestedNetPrice());
        assertEquals(1.45, lower.suggestedGst());
        assertTrue(lower.suggestedMargin() >= 0.12);
        assertTrue(lower.reasonCodes().contains("STRATEGY_SLOW_MOVING"));
        assertTrue(lower.reasonCodes().contains("MARKET_REFERENCE_LOWER"));

        PriceSuggestionView noMarket = PriceSuggestionService.evaluate(
                slowMoving, 0.30, 1L, 87L, null, 0.30, guard, strategy);
        assertEquals("ok", noMarket.status());
        assertNull(noMarket.suggestedPrice());
    }

    private static Map<String, Object> marketTier(int quantity, double referenceUnitPrice,
                                                  double gapPct, int sourceCount, String status) {
        Map<String, Object> tier = new HashMap<>();
        tier.put("quantity", quantity);
        tier.put("referenceUnitPrice", referenceUnitPrice);
        tier.put("gapPct", gapPct);
        tier.put("sourceCount", sourceCount);
        tier.put("status", status);
        return tier;
    }

    private static PriceSuggestionService.SuggestionRow marketTestRow() {
        return new PriceSuggestionService.SuggestionRow(
                1L, "Shiraz", "STANDARD", "Wine", "932", 12.5, 750, "2022",
                10.5, 8.0, "product_cost.landed_cost", "AS_RECORDED", "2026-12-20T00:00:00Z",
                25.0, 10.0, 5.0, 40.0, 1.0);
    }

    private static PriceSuggestionService.MarketContext verifiedMarket() {
        return new PriceSuggestionService.MarketContext(20.0, -0.30, 2, "OK");
    }
}
