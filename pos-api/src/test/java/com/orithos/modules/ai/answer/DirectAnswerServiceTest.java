package com.orithos.modules.ai.answer;

import com.orithos.modules.ai.forecast.StoreSalesForecastDtos;
import com.orithos.modules.ai.forecast.StoreSalesForecastService;
import com.orithos.modules.ai.forecast.SkuDemandShadowService;
import com.orithos.modules.tax.TaxRate;
import com.orithos.modules.tax.TaxRateMapper;
import com.orithos.modules.ai.agent.CapabilityRegistry;
import com.orithos.modules.ai.report.NativeAiReportQueryService;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.report.ReportQueryService;
import com.orithos.modules.product.CompetitorPriceObservation;
import com.orithos.modules.product.mapper.CompetitorPriceMapper;
import com.orithos.security.AuthUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DirectAnswerServiceTest {
    private static final long VENDOR = 55L;
    private static final long OUTLET = 87L;
    private static final TenantContext TENANT =
            new TenantContext(VENDOR, 99L, OUTLET, List.of(OUTLET), Set.of("ROLE_ADMIN", "perm:ai.report.query"));

    private final StoreSalesForecastService forecasts = mock(StoreSalesForecastService.class);
    private final NativeAiReportQueryService reports = mock(NativeAiReportQueryService.class);
    private final CompetitorPriceMapper competitorPrices = mock(CompetitorPriceMapper.class);
    private final SkuDemandShadowService skuShadow = mock(SkuDemandShadowService.class);
    private final TaxRateMapper taxRates = mock(TaxRateMapper.class);
    private final DirectAnswerService service = new DirectAnswerService(forecasts, reports, competitorPrices,
            new CapabilityDirectoryService(new CapabilityRegistry()), skuShadow, taxRates);

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    private static void authenticate(boolean admin) {
        AuthUser user = new AuthUser(99L, "tester", admin, OUTLET, VENDOR);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    private static StoreSalesForecastDtos.Response forecastResponse(String status, int historyDays,
                                                                    List<StoreSalesForecastDtos.ForecastDay> days,
                                                                    StoreSalesForecastDtos.ForecastTotals totals) {
        LocalDate start = LocalDate.of(2026, 12, 26);
        LocalDate end = start.plusDays(Math.max(1, days.size()) - 1L);
        StoreSalesForecastDtos.Backtest backtest = new StoreSalesForecastDtos.Backtest(
                8, 28, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 12, 1),
                new StoreSalesForecastDtos.MetricBacktest(0.124, 0.032),
                new StoreSalesForecastDtos.MetricBacktest(0.095, -0.021));
        return new StoreSalesForecastDtos.Response(
                status, "store_weekday_harmonic_ridge_v4", "store-weekly-4", "source-sha", "AUD",
                "Australia/Melbourne", Instant.parse("2026-12-26T00:30:00Z"), LocalDate.of(2026, 12, 26),
                start, end, Math.max(1, days.size()), historyDays, "VALID", "MEDIUM",
                List.of(), new StoreSalesForecastDtos.TodaySales(LocalDate.of(2026, 12, 26), 100.0, 20.0),
                days, List.of(), List.of(), totals, backtest, new StoreSalesForecastDtos.Comparisons(null, null),
                List.of("Statistical estimate; not a guarantee."), StoreSalesForecastDtos.Publication.provisional());
    }

    private static StoreSalesForecastDtos.ForecastDay day(int offset) {
        return new StoreSalesForecastDtos.ForecastDay(LocalDate.of(2026, 12, 26).plusDays(offset),
                1234.56, 1450.00, 1600.00, 321.0, 390.0, 430.0, false);
    }

    @Test
    void tomorrowForecastUsesTheExistingStoreForecastAndExposesItsLimits() {
        StoreSalesForecastDtos.Response response = forecastResponse("VALID", 720, List.of(day(0), day(1)),
                new StoreSalesForecastDtos.ForecastTotals(
                        new StoreSalesForecastDtos.MetricTotal(1234.56, 1450, 1600),
                        new StoreSalesForecastDtos.MetricTotal(321, 390, 430)));
        when(forecasts.forecast(TENANT, 2)).thenReturn(response);

        DirectAnswerService.Answer answer = service.tryAnswer("明天销量预测如何？", TENANT).orElseThrow();

        assertEquals(DirectAnswerCapabilities.STORE_FORECAST, answer.intent());
        assertEquals("forecast_store_sales", answer.fastPathId());
        assertEquals("available", answer.dataStatus());
        assertTrue(answer.answer().contains("门店级预测（2026-12-27）"));
        assertEquals("2026-12-27", answer.periodFrom());
        assertEquals("2026-12-27", answer.periodTo());
        assertTrue(answer.answer().contains("预计净销量 P50 321 件"));
        assertTrue(answer.answer().contains("store_weekday_harmonic_ridge_v4/store-weekly-4"));
        assertTrue(answer.answer().contains("WAPE 12.4%"));
        assertTrue(answer.answer().contains("P80/P90 是计划上界，不是保证"));
        verify(forecasts).forecast(TENANT, 2);
    }

    @Test
    void profitForecastIsNotRedirectedIntoTheStoreSalesOutlook() {
        assertTrue(service.tryAnswer("帮我预测下个季度的利润", TENANT).isEmpty());
        assertTrue(service.tryAnswer("Forecast next quarter's profit", TENANT).isEmpty());
        verify(forecasts, never()).forecast(any(TenantContext.class), anyInt());
    }

    @Test
    void skuForecastIsNeverApportionedFromTheStoreForecast() {
        DirectAnswerService.Answer answer = service.tryAnswer("明天哪个商品销量最高？预测一下", TENANT).orElseThrow();

        assertEquals("forecast_sku_unavailable", answer.fastPathId());
        assertEquals("unavailable", answer.dataStatus());
        assertTrue(answer.answer().contains("SKU 级预测还没有通过生产门禁"));
        verify(forecasts, never()).forecast(any(TenantContext.class), anyInt());
    }

    @Test
    void insufficientHistoryIsAnHonestForecastUnavailable() {
        StoreSalesForecastDtos.Response response = forecastResponse("INSUFFICIENT_HISTORY", 12, List.of(), null);
        when(forecasts.forecast(TENANT, 2)).thenReturn(response);

        DirectAnswerService.Answer answer = service.tryAnswer("明天销量预测如何？", TENANT).orElseThrow();

        assertEquals("forecast_store_unavailable", answer.fastPathId());
        assertEquals("unavailable", answer.dataStatus());
        assertTrue(answer.answer().contains("12 天"), answer.answer());
    }

    @Test
    void competitorQuoteRequiresVerifiedObservationAndShowsItsProvenance() {
        authenticate(true);
        when(reports.searchProducts(TENANT, "Peroni", 8)).thenReturn(
                new NativeAiReportQueryService.ProductSearchResult(List.of(
                        Map.of("id", 42, "name", "PERONI NASTRO AZZURRO 330ML", "barcode", "9300000000000")), null));
        CompetitorPriceObservation quote = new CompetitorPriceObservation();
        quote.setProductId(42L);
        quote.setSourceId(3L);
        quote.setSourceKey("dan-murphys");
        quote.setCompetitor("Dan Murphy's");
        quote.setPackSize(6);
        quote.setVolumeMl(330);
        quote.setPriceType("STANDARD");
        quote.setPriceTaxBasis("INCLUDES_GST");
        quote.setObservedPrice(new BigDecimal("24.99"));
        quote.setObservedAt(LocalDateTime.of(2026, 12, 20, 10, 0));
        quote.setEvidenceUrl("https://example.test/evidence/42");
        when(competitorPrices.verifiedForProducts(VENDOR, OUTLET, List.of(42L), false))
                .thenReturn(List.of(quote));

        DirectAnswerService.Answer answer = service.tryAnswer("Peroni 的竞品价是多少？", TENANT).orElseThrow();

        assertEquals(DirectAnswerCapabilities.COMPETITOR_PRICE, answer.intent());
        assertEquals("competitor_price_observed", answer.fastPathId());
        assertEquals("available", answer.dataStatus());
        assertTrue(answer.answer().contains("Dan Murphy's"));
        assertTrue(answer.answer().contains("AUD 24.99"));
        assertTrue(answer.answer().contains("https://example.test/evidence/42"));
        assertTrue(answer.answer().contains("不代表所有竞争对手"));
        verify(competitorPrices).verifiedForProducts(VENDOR, OUTLET, List.of(42L), false);
    }

    @Test
    void competitorLookupWithoutVerifiedQuotesDoesNotBorrowOurOrPendingPrice() {
        authenticate(true);
        when(reports.searchProducts(TENANT, "Peroni", 8)).thenReturn(
                new NativeAiReportQueryService.ProductSearchResult(List.of(
                        Map.of("id", 42, "name", "PERONI NASTRO AZZURRO 330ML")), null));
        when(competitorPrices.verifiedForProducts(VENDOR, OUTLET, List.of(42L), false)).thenReturn(List.of());

        DirectAnswerService.Answer answer = service.tryAnswer("Peroni 的竞品价是多少？", TENANT).orElseThrow();

        assertEquals("competitor_price_unavailable", answer.fastPathId());
        assertEquals("unavailable", answer.dataStatus());
        assertTrue(answer.answer().contains("没有「PERONI NASTRO AZZURRO 330ML」可用的已核验竞品价"));
        assertFalse(answer.answer().contains("24.99"));
    }

    @Test
    void competitorExactNameMatchesDespiteRepeatedSpacesInLegacyCatalogueName() {
        authenticate(true);
        String typed = "PERONI NASTRO AZZURO 330ML";
        when(reports.searchProducts(TENANT, typed, 8)).thenReturn(
                new NativeAiReportQueryService.ProductSearchResult(List.of(
                        Map.of("id", 44, "name", "PERONI NASTRO AZZURO IMPORTED 330ML"),
                        Map.of("id", 43, "name", "PERONI NASTRO AZZURO     330ML")), null));
        when(competitorPrices.verifiedForProducts(VENDOR, OUTLET, List.of(43L), false))
                .thenReturn(List.of());

        DirectAnswerService.Answer answer = service.tryAnswer(typed + " 的竞品价是多少？", TENANT).orElseThrow();

        assertEquals("competitor_price_unavailable", answer.fastPathId());
        assertFalse(answer.answer().contains("找到多个匹配商品"), answer.answer());
        verify(competitorPrices).verifiedForProducts(VENDOR, OUTLET, List.of(43L), false);
    }

    @Test
    void nonAdminCannotReadCompetitorObservations() {
        authenticate(false);

        DirectAnswerService.Answer answer = service.tryAnswer("Peroni 的竞品价是多少？", TENANT).orElseThrow();

        assertEquals("competitor_price_denied", answer.fastPathId());
        assertEquals("denied", answer.dataStatus());
        verify(reports, never()).searchProducts(any(TenantContext.class), any(), anyInt());
        verify(competitorPrices, never()).verifiedForProducts(anyLong(), anyLong(), anyList(), anyBoolean());
    }

    @Test
    void productPhraseExtractionDoesNotSearchTheWholeQuestion() {
        assertEquals("Peroni", DirectAnswerService.productQuery("Peroni 的竞品价是多少？", true));
        assertEquals("PURA FULL CREAM 2L", DirectAnswerService.productQuery("What is the competitor price for \"PURA FULL CREAM 2L\"?", false));
        assertEquals(null, DirectAnswerService.productQuery("竞品的定价情况怎么样？", true));
    }

    @Test
    void adminForecastReadinessShowsUnscoredShadowEvidenceAndGateRemainsClosed() {
        Instant generated = Instant.parse("2026-12-25T13:12:29Z");
        var latest = new SkuDemandShadowService.RunScore(UUID.randomUUID(), OUTLET, LocalDate.parse("2026-12-25"),
                7, "PENDING_ACTUAL", generated, 2145, 2144, "per_product_selected", "8",
                null, null, null, null, null, null);
        var earliest = new SkuDemandShadowService.RunScore(UUID.randomUUID(), OUTLET, LocalDate.parse("2026-12-22"),
                7, "PENDING_ACTUAL", generated, 2137, 2136, "per_product_selected", "8",
                null, null, null, null, null, null);
        when(skuShadow.report(any(TenantContext.class), anyInt())).thenReturn(new SkuDemandShadowService.Report(
                "pooled_sku_residual_lgb_v2", "sku-residual-lgb-v2.0", List.of(latest, earliest), List.of()));

        for (String question : new String[]{"SKU预测准备好了吗？", "什么时候开放SKU预测？",
                "SKU预测什么时候开放？"}) {
            DirectAnswerService.Answer answer = service.tryAnswer(question, TENANT).orElseThrow();

            assertEquals("forecast_readiness", answer.intent(), question);
            assertEquals("forecast_readiness", answer.fastPathId(), question);
            assertTrue(answer.answer().contains("已评分 0 个、待实际值 2 个"), question);
            assertTrue(answer.answer().contains("没有已评分运行"), question);
            assertTrue(answer.answer().contains("生产门禁未通过"), question);
            assertTrue(answer.answer().contains("最早一批影子窗口到 2026-12-29 结束"), question);
            assertTrue(answer.answer().contains("不会把影子预测写入补货"), question);
        }
    }

    @Test
    void nonAdminReadinessDoesNotReadShadowDetailsAndOrdinarySkuForecastStaysUnavailable() {
        TenantContext reportOnly = new TenantContext(VENDOR, 99L, OUTLET, List.of(OUTLET),
                Set.of("perm:ai.report.query"));
        DirectAnswerService.Answer answer = service.tryAnswer("为什么SKU预测还没开放？", reportOnly).orElseThrow();
        assertEquals("forecast_readiness", answer.fastPathId());
        assertTrue(answer.answer().contains("只有管理员能查看影子回测状态"));
        verify(skuShadow, never()).report(any(TenantContext.class), anyInt());

        DirectAnswerService.Answer skuForecast = service.tryAnswer("明天SKU销量预测怎么样？", TENANT).orElseThrow();
        assertEquals("forecast_sku_unavailable", skuForecast.fastPathId());
        assertEquals("unavailable", skuForecast.dataStatus());
        verify(skuShadow, never()).report(any(TenantContext.class), anyInt());
    }

    @Test
    void taxRateAnswerUsesConfiguredDefaultAndWarnsAboutNonDefaultRates() {
        TaxRate defaultGst = new TaxRate();
        defaultGst.setName("GST");
        defaultGst.setAmount(new BigDecimal("10.0000"));
        defaultGst.setIsDefault(true);
        TaxRate other = new TaxRate();
        other.setName("10.1% GST");
        other.setAmount(new BigDecimal("10.1000"));
        other.setIsDefault(false);
        when(taxRates.findAllActiveAsc(OUTLET)).thenReturn(List.of(defaultGst, other));

        DirectAnswerService.Answer answer = service.tryAnswer("我们的GST税率是多少？", TENANT).orElseThrow();

        assertEquals("qa", answer.intent());
        assertEquals("tax_rate_setting", answer.fastPathId());
        assertEquals("available", answer.dataStatus());
        assertTrue(answer.answer().contains("默认税率是「GST」：10%"));
        assertTrue(answer.answer().contains("还启用了 1 个非默认税率"));
        assertTrue(answer.answer().contains("10.1% GST：10.1%"));
        assertTrue(answer.answer().contains("个别商品可能使用各自的 tax_rate_id"));
        assertTrue(answer.answer().contains("不是税务或会计建议"));
    }

    @Test
    void taxRateAnswerDoesNotAssumeTenPercentWithoutAResolvableDefault() {
        when(taxRates.findAllActiveAsc(OUTLET)).thenReturn(List.of());
        DirectAnswerService.Answer answer = service.tryAnswer("GST税率是多少？", TENANT).orElseThrow();
        assertEquals("unavailable_tax_rate_config", answer.fastPathId());
        assertEquals("unavailable", answer.dataStatus());
        assertTrue(answer.answer().contains("不会假设税率为 10%"));

        TenantContext noReport = new TenantContext(VENDOR, 99L, OUTLET, List.of(OUTLET), Set.of());
        DirectAnswerService.Answer denied = service.tryAnswer("GST税率是多少？", noReport).orElseThrow();
        assertEquals("tax_rate_denied", denied.fastPathId());
        assertEquals("denied", denied.dataStatus());
    }

    @Test
    void salesRetentionQuestionIsAnsweredFromSyncAndRetentionPolicyNotAProvider() {
        DirectAnswerService.Answer zh = service.tryAnswer("销售数据存了多久的？2年么？", TENANT).orElseThrow();
        assertEquals("qa", zh.intent());
        assertEquals("system_knowledge_data_policy_sales_history", zh.fastPathId());
        assertEquals("system_knowledge", zh.dataSource());
        assertEquals("available", zh.dataStatus());
        assertTrue(zh.answer().contains("没有 2 年的保存上限"));
        assertTrue(zh.answer().contains("2010-01-01"));
        assertTrue(zh.answer().contains("400 天"));
        assertFalse(zh.answer().contains("暂时不可用"));

        DirectAnswerService.Answer en = service.tryAnswer("How long do you keep sales data?", TENANT).orElseThrow();
        assertTrue(en.answer().startsWith("No."));
        assertTrue(en.answer().contains("2010-01-01"));

        assertTrue(service.tryAnswer("今天销售额多少？", TENANT).isEmpty());
        assertTrue(service.tryAnswer("How long does delivery take?", TENANT).isEmpty());
    }

    @Test
    void purchaseOrderCountQuestionReturnsNativeLedgerCounts() {
        when(reports.purchaseOrderCounts(VENDOR, OUTLET)).thenReturn(new ReportQueryService.PurchaseOrderCounts(42, 7));
        DirectAnswerService.Answer zh = service.tryAnswer("目前有多少条订购单？", TENANT).orElseThrow();
        assertEquals("purchase_order_count", zh.fastPathId());
        assertTrue(zh.answer().contains("42"));
        assertTrue(zh.answer().contains("7"));
        assertEquals("orithos_native_ledger", zh.dataSource());

        assertTrue(DirectAnswerService.looksLikePurchaseOrderCount("How many purchase orders do we have?"));
        assertFalse(DirectAnswerService.looksLikePurchaseOrderCount("Open purchase orders"));
    }

    @Test
    void recentPurchaseOrdersQuestionAnswersFromNativeLedger() {
        ZoneId melbourne = ZoneId.of("Australia/Melbourne");
        LocalDate today = LocalDate.now(melbourne);
        when(reports.businessTimezone(TENANT)).thenReturn(melbourne);
        when(reports.recentPurchaseOrders(any(), any(), any())).thenReturn(
                new NativeAiReportQueryService.RecentPurchaseOrders(
                        List.of(Map.of("id", 6676, "order_date", "2026-12-28", "status", "RECEIVED",
                                        "supplier_name", "HU HUI GROCERY", "line_count", 1, "total_cost", 90)),
                        919L, 730L, today.minusDays(29), today, null));
        when(reports.purchaseOrderCounts(VENDOR, OUTLET)).thenReturn(new ReportQueryService.PurchaseOrderCounts(2567, 9));

        DirectAnswerService.Answer zh = service.tryAnswer("最近有下采购单吗?", TENANT).orElseThrow();
        assertEquals("recent_purchase_orders", zh.fastPathId());
        assertTrue(zh.answer().contains("919"), zh.answer());
        assertTrue(zh.answer().contains("#6676"), zh.answer());
        assertTrue(zh.answer().contains("HU HUI GROCERY"), zh.answer());
        assertTrue(zh.answer().contains("已收货"), zh.answer());
        assertTrue(zh.answer().contains("2567"), zh.answer());
        assertTrue(zh.answer().contains("9"), zh.answer());
        assertEquals("orithos_native_ledger", zh.dataSource());
        assertEquals(today.minusDays(29).toString(), zh.periodFrom());
        assertEquals(today.toString(), zh.periodTo());

        // English phrasing and "today" window.
        DirectAnswerService.Answer en = service.tryAnswer("Did we place any purchase orders lately?", TENANT).orElseThrow();
        assertEquals("recent_purchase_orders", en.fastPathId());
        assertTrue(en.answer().contains("919"), en.answer());

        // The window count includes cancelled orders, matching the Purchasing page,
        // and the answer states how many of them were cancelled.
        when(reports.recentPurchaseOrders(any(), any(), any())).thenReturn(
                new NativeAiReportQueryService.RecentPurchaseOrders(
                        List.of(Map.of("id", 7001, "order_date", "2026-12-29", "status", "CANCELLED",
                                        "supplier_name", "ACME WINES", "line_count", 2, "total_cost", 120)),
                        20L, 18L, today.minusDays(29), today, null, 1L));
        DirectAnswerService.Answer mixed = service.tryAnswer("最近有下采购单吗?", TENANT).orElseThrow();
        assertTrue(mixed.answer().contains("20"), mixed.answer());
        assertTrue(mixed.answer().contains("已取消"), mixed.answer());
        assertTrue(mixed.answer().contains("**19** 条未取消"), mixed.answer());
        assertTrue(mixed.answer().contains("**1** 条已取消"), mixed.answer());
        DirectAnswerService.Answer mixedEn = service.tryAnswer("Any recent purchase orders?", TENANT).orElseThrow();
        assertTrue(mixedEn.answer().contains("20"), mixedEn.answer());
        assertTrue(mixedEn.answer().contains("**1** cancelled"), mixedEn.answer());
        assertTrue(mixedEn.answer().contains("**19** not cancelled"), mixedEn.answer());

        when(reports.recentPurchaseOrders(any(), any(), any())).thenReturn(
                new NativeAiReportQueryService.RecentPurchaseOrders(List.of(), 0L, 0L, today, today, null));
        when(reports.purchaseOrderCounts(VENDOR, OUTLET)).thenReturn(new ReportQueryService.PurchaseOrderCounts(2567, 9));
        DirectAnswerService.Answer none = service.tryAnswer("今天有下采购单吗？", TENANT).orElseThrow();
        assertEquals("recent_purchase_orders", none.fastPathId());
        assertTrue(none.answer().contains("没有新的采购单"), none.answer());
        assertEquals(today.toString(), none.periodFrom());
        assertEquals(today.toString(), none.periodTo());

        assertTrue(DirectAnswerService.looksLikeRecentPurchaseOrders("最近有下采购单吗?"));
        assertTrue(DirectAnswerService.looksLikeRecentPurchaseOrders("any recent purchase orders?"));
        assertFalse(DirectAnswerService.looksLikePurchaseOrderCount("最近有下采购单吗?"));
        assertFalse(DirectAnswerService.looksLikeRecentPurchaseOrders("查看采购单"));
        assertFalse(DirectAnswerService.looksLikeRecentPurchaseOrders("采购单成本汇总"));
        assertFalse(DirectAnswerService.looksLikeRecentPurchaseOrders("最近采购了什么商品，目前商品的状态"));
    }

    @Test
    void recentPurchasedProductsQuestionAnswersWithCurrentStatus() {
        ZoneId melbourne = ZoneId.of("Australia/Melbourne");
        LocalDate today = LocalDate.now(melbourne);
        when(reports.businessTimezone(TENANT)).thenReturn(melbourne);
        when(reports.recentPurchasedProducts(any(), any(), any())).thenReturn(
                new NativeAiReportQueryService.RecentPurchasedProducts(
                        List.of(Map.of("product_id", 2375L, "name", "Free Range Egg 700G", "status", "ACTIVE",
                                        "category_name", "DELI", "quantity", new BigDecimal("15.0000"),
                                        "last_order_date", "2026-12-28", "order_count", 3L,
                                        "order_statuses", "RECEIVED", "quantity_on_hand", new BigDecimal("13.0000"))),
                        919L, 730L, today.minusDays(29), today, null));

        DirectAnswerService.Answer zh = service.tryAnswer("最近采购了什么商品，目前商品的状态", TENANT).orElseThrow();
        assertEquals("recent_purchased_products", zh.fastPathId());
        assertEquals("orithos_native_ledger", zh.dataSource());
        assertTrue(zh.answer().contains("Free Range Egg 700G"), zh.answer());
        assertTrue(zh.answer().contains("商品状态：在售"), zh.answer());
        assertTrue(zh.answer().contains("已收货"), zh.answer());
        assertTrue(zh.answer().contains("在手数量：13"), zh.answer());
        assertTrue(zh.answer().contains("919"), zh.answer());
        assertTrue(zh.answer().contains("730"), zh.answer());
        assertEquals(today.minusDays(29).toString(), zh.periodFrom());
        assertEquals(today.toString(), zh.periodTo());

        assertTrue(DirectAnswerService.looksLikeRecentPurchasedProducts("最近采购了什么商品，目前商品的状态"));
        assertTrue(DirectAnswerService.looksLikeRecentPurchasedProducts("最近进了什么货"));
        assertTrue(DirectAnswerService.looksLikeRecentPurchasedProducts("what products did we purchase recently?"));
        assertFalse(DirectAnswerService.looksLikeRecentPurchasedProducts("最近补货建议有哪些"));
        assertFalse(DirectAnswerService.looksLikeRecentPurchasedProducts("最近销售了什么商品"));
        assertFalse(DirectAnswerService.looksLikeRecentPurchasedProducts("1330是什么商品?"));
        assertFalse(DirectAnswerService.looksLikeRecentPurchasedProducts("5084和1330的区别"));
    }

    @Test
    void productIdentityQuestionAnswersFromTheVerifiedCatalogueRow() {
        when(reports.lookupProduct(TENANT, "1330")).thenReturn(new NativeAiReportQueryService.ProductSearchResult(List.of(Map.of(
                "id", 1330L, "name", "MARS MALTESERS PCH 140GM", "status", "ACTIVE",
                "category_name", "食品杂货", "list_price", new BigDecimal("6.99"),
                "barcode", "9300682047500", "quantity", new BigDecimal("12.0000"))), null));

        DirectAnswerService.Answer zh = service.tryAnswer("1330是什么商品?", TENANT).orElseThrow();
        assertEquals("product_identity", zh.fastPathId());
        assertEquals("qa", zh.intent());
        assertEquals("available", zh.dataStatus());
        assertEquals("orithos_native_catalogue", zh.dataSource());
        assertTrue(zh.answer().contains("商品 #1330"), zh.answer());
        assertTrue(zh.answer().contains("MARS MALTESERS PCH 140GM"), zh.answer());
        assertTrue(zh.answer().contains("状态：在售"), zh.answer());
        assertTrue(zh.answer().contains("售价：A$6.99"), zh.answer());
        assertTrue(zh.answer().contains("当前库存：12 件"), zh.answer());
        assertTrue(zh.answer().contains("条码：9300682047500"), zh.answer());
        assertEquals("1330", zh.slots().get("focus_product_id"));
        assertEquals("MARS MALTESERS PCH 140GM", zh.slots().get("focus_product_name"));
        verify(reports).lookupProduct(TENANT, "1330");

        // Comparison questions are not single-product lookups and stay on the model-with-tools path.
        assertTrue(service.tryAnswer("5084和1330的区别", TENANT).isEmpty());
    }

    @Test
    void productIdentityQuestionReportsNotFoundUnavailableAndAmbiguousResults() {
        when(reports.lookupProduct(TENANT, "999999"))
                .thenReturn(new NativeAiReportQueryService.ProductSearchResult(List.of(), null));
        when(reports.lookupProduct(TENANT, "boom")).thenThrow(new IllegalStateException("catalogue down"));
        when(reports.lookupProduct(TENANT, "Peroni")).thenReturn(new NativeAiReportQueryService.ProductSearchResult(List.of(
                Map.of("id", 1L, "name", "PERONI NASTRO AZZURRO 330ML", "status", "ACTIVE"),
                Map.of("id", 2L, "name", "PERONI LEGGERA 330ML", "status", "ACTIVE")), null));

        DirectAnswerService.Answer missing = service.tryAnswer("999999是什么商品", TENANT).orElseThrow();
        assertEquals("not_found", missing.dataStatus());
        assertTrue(missing.answer().contains("999999"), missing.answer());

        DirectAnswerService.Answer down = service.tryAnswer("boom是什么商品", TENANT).orElseThrow();
        assertEquals("unavailable", down.dataStatus());

        DirectAnswerService.Answer ambiguous = service.tryAnswer("Peroni是什么商品", TENANT).orElseThrow();
        assertEquals("needs_clarification", ambiguous.dataStatus());
        assertTrue(ambiguous.answer().contains("PERONI NASTRO AZZURRO 330ML"), ambiguous.answer());
        assertTrue(ambiguous.answer().contains("PERONI LEGGERA 330ML"), ambiguous.answer());
    }
}
