package com.orithos.modules.ai.replenishment;

import com.orithos.modules.ai.report.TenantContext;
import com.orithos.config.CorrelationIdContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.time.Instant;
import java.time.LocalDate;
import java.sql.SQLException;

import org.springframework.dao.DataAccessException;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.security.access.AccessDeniedException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.eq;

@ExtendWith(OutputCaptureExtension.class)
class ReplenishmentChatBriefTest {

    @Test
    void nextWeekAlcoholQuestionUsesSevenDayAlcoholScopedPlan() {
        ReplenishmentWorkspaceService client = mock(ReplenishmentWorkspaceService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        when(client.replenishmentSnapshot(eq(tenant), eq(7), eq(3), eq(true))).thenReturn(new ReplenishmentPlan(7, 0, List.of()));

        String answer = new ReplenishmentChatBrief(client).brief("哪些酒快卖完了，下周需要进多少？", tenant);

        assertTrue(answer.contains("商品范围") || answer.contains("酒类范围按商品名称"));
        assertTrue(answer.contains("覆盖未来 7 天"));
        verify(client).replenishmentSnapshot(tenant, 7, 3, true);
    }

    @Test
    void briefListsTopSuggestionsAndCta() {
        ReplenishmentWorkspaceService client = mock(ReplenishmentWorkspaceService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        when(client.replenishmentSnapshot(tenant, 21, 3, false)).thenReturn(new ReplenishmentPlan(
                21,
                5,
                List.of(
                        new ReplenishmentSuggestion(1, "VB Cans", "Units", 24, 3.0, 2.0,
                                3d, 3d, null, 6d),
                        new ReplenishmentSuggestion(2, "Shiraz", "Units", 12, 5.0, 1.0,
                                5d, 5d, null, 12d))));

        String text = new ReplenishmentChatBrief(client).brief("What should I restock?", tenant);

        assertTrue(text.contains("Top restock suggestions (21d cover): 5 items need order."));
        assertTrue(text.contains("\n• VB Cans — order 24 (4 cases of 6 units) (≈3.0d left)"));
        assertTrue(text.contains("\n• Shiraz — order 12 (1 case of 12 units)"));
        assertTrue(text.contains("\n\nTap below to review quantities"));
        assertFalse(text.contains("Opening the requested workflow"));
    }

    @Test
    void briefFormatsChineseSuggestionsWithTheSameSourceValues() {
        ReplenishmentWorkspaceService client = mock(ReplenishmentWorkspaceService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        when(client.replenishmentSnapshot(tenant, 21, 3, false)).thenReturn(new ReplenishmentPlan(
                21, 5, List.of(new ReplenishmentSuggestion(1, "Shiraz", "Units", 12, 5.0, 1.0,
                        4d, 4d, null, 6d))));

        String text = new ReplenishmentChatBrief(client).brief("哪些商品需要补货？", tenant);

        assertTrue(text.contains("建议补货（覆盖 21 天）：5 个商品需要补货。"));
        assertTrue(text.contains("\n• Shiraz — 建议订购 12（2 箱，每箱 6 件）（约剩 5.0 天）"));
        assertTrue(text.contains("数据来源：Orithos POS 销售与库存账本；商品范围：本店全部纳入库存管理的商品；销售窗口：未知 至 未知"));
        assertTrue(text.contains("销售数据更新时间：未知；库存最新更新时间：未知"));
        assertTrue(text.contains("节假日和门店活动日历未纳入"));
        assertTrue(text.contains("打开补货页面审核数量并确认订单。"));
    }

    @Test
    void briefSeparatesSalesAndInventoryFreshnessAndDisclosesCalculationWindow() {
        ReplenishmentWorkspaceService client = mock(ReplenishmentWorkspaceService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        Instant salesUpdated = Instant.parse("2026-11-26T17:10:00Z");
        Instant inventoryUpdated = Instant.parse("2026-11-26T16:45:00Z");
        when(client.replenishmentSnapshot(tenant, 21, 3, false)).thenReturn(new ReplenishmentPlan(
                21, 1,
                List.of(new ReplenishmentSuggestion(1, "Shiraz", "Units", 12, 5d, 2d,
                        10d, 10d, null, 6d)),
                "VALID", List.of(), salesUpdated, 0, 0, 0, 0,
                LocalDate.parse("2026-10-02"), LocalDate.parse("2026-11-26"), "Australia/Melbourne",
                salesUpdated, inventoryUpdated));

        String english = new ReplenishmentChatBrief(client).brief("What should I restock?", tenant);
        String chinese = new ReplenishmentChatBrief(client).brief("哪些商品需要补货？", tenant);

        assertTrue(english.contains("sales window 2026-10-02 to 2026-11-26"));
        assertTrue(english.contains("sales data updated 2026-11-26T17:10:00Z"));
        assertTrue(english.contains("latest inventory update 2026-11-26T16:45:00Z"));
        assertTrue(english.contains("public holidays and store events are not included"));
        assertTrue(chinese.contains("销售窗口：2026-10-02 至 2026-11-26"));
        assertTrue(chinese.contains("销售数据更新时间：2026-11-26T17:10:00Z"));
        assertTrue(chinese.contains("库存最新更新时间：2026-11-26T16:45:00Z"));
        assertTrue(chinese.contains("节假日和门店活动日历未纳入"));
    }

    @Test
    void briefDisclosesUnknownArrivalAndOutOfStockInBothLanguages() {
        ReplenishmentWorkspaceService client = mock(ReplenishmentWorkspaceService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        when(client.replenishmentSnapshot(tenant, 21, 3, false)).thenReturn(new ReplenishmentPlan(21, 1,
                List.of(new ReplenishmentSuggestion(1, "VB Cans", "Units", 24, 0d, 0d,
                        0d, 0d, null, 24d))));
        ReplenishmentChatBrief brief = new ReplenishmentChatBrief(client);

        String english = brief.brief("What should I restock, and when will it arrive?", tenant);
        String chinese = brief.brief("哪些商品需要补货，什么时候到货？", tenant);

        assertTrue(english.contains("out of stock"));
        assertTrue(english.contains("supplier lead time not recorded, arrival timing unknown"));
        assertFalse(english.contains("0.0d left"));
        assertTrue(chinese.contains("当前缺货"));
        assertTrue(chinese.contains("供应商交期未记录，到货时间未知"));
        assertFalse(chinese.contains("约剩 0 天"));
    }

    @Test
    void briefLabelsRecordedLeadTimeAsAnEstimateNotAConfirmedArrival() {
        ReplenishmentWorkspaceService client = mock(ReplenishmentWorkspaceService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        when(client.replenishmentSnapshot(tenant, 21, 3, false)).thenReturn(new ReplenishmentPlan(21, 1,
                List.of(new ReplenishmentSuggestion(1, "Shiraz", "Units", 12, 5d, 2d,
                        10d, 10d, 3, 6d))));
        ReplenishmentChatBrief brief = new ReplenishmentChatBrief(client);

        String english = brief.brief("What should I restock?", tenant);
        String chinese = brief.brief("哪些商品需要补货？", tenant);

        assertTrue(english.contains("supplier-recorded lead time: about 3 days (not a confirmed arrival date)"));
        assertTrue(chinese.contains("供应商记录交期约 3 天（不是确认到货日期）"));
        assertFalse(english.contains("arrival timing unknown"));
    }

    @Test
    void briefMarksMissingPlanUnavailableAndOffersRetry() {
        ReplenishmentWorkspaceService client = mock(ReplenishmentWorkspaceService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        when(client.replenishmentSnapshot(tenant, 21, 3, false)).thenReturn(null);

        String text = new ReplenishmentChatBrief(client).brief("补货建议", tenant);

        assertTrue(text.contains("暂不可用"));
        assertTrue(text.contains("重试"));

        String missingTenant = new ReplenishmentChatBrief(client).brief("补货建议", null);
        assertTrue(missingTenant.contains("暂不可用"));
        verify(client, times(1)).replenishmentSnapshot(tenant, 21, 3, false);
    }

    @Test
    void briefMarksClientFailureUnavailableAndLogsUnknownGapCount(CapturedOutput output) throws Exception {
        ReplenishmentWorkspaceService client = mock(ReplenishmentWorkspaceService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        when(client.replenishmentSnapshot(tenant, 21, 3, false)).thenThrow(new IllegalStateException("upstream unavailable"));

        String correlationId = "c87e4ba1-fef2-4312-aea7-e38c7f2ee91d";
        String text = CorrelationIdContext.with(correlationId,
                () -> new ReplenishmentChatBrief(client).brief("What should I restock?", tenant));

        assertTrue(text.toLowerCase().contains("unavailable"));
        assertTrue(text.toLowerCase().contains("retry"));
        assertTrue(output.getAll().contains("correlationId=" + correlationId));
        assertTrue(output.getAll().contains("category=service"));
        assertTrue(output.getAll().contains("dataGapCount=unknown"));
        assertTrue(output.getAll().matches("(?s).*elapsedMs=\\d+.*"));
        assertFalse(output.getAll().contains("upstream unavailable"));
    }

    @Test
    void briefMarksChineseClientFailureUnavailableInChinese() {
        ReplenishmentWorkspaceService client = mock(ReplenishmentWorkspaceService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        when(client.replenishmentSnapshot(tenant, 21, 3, false)).thenThrow(new IllegalStateException("upstream unavailable"));

        String text = new ReplenishmentChatBrief(client).brief("给我补货建议", tenant);

        assertTrue(text.contains("暂不可用"));
        assertTrue(text.contains("重试"));
    }

    @Test
    void databasePermissionFailureIsExplainedWithoutExposingDatabaseDetails() {
        ReplenishmentWorkspaceService client = mock(ReplenishmentWorkspaceService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        DataAccessException failure = new DataAccessException(
                "database password=must-not-leak", new SQLException("permission denied", "42501")) { };
        when(client.replenishmentSnapshot(tenant, 21, 3, false)).thenThrow(failure);

        String text = new ReplenishmentChatBrief(client).brief("补货建议", tenant);

        assertTrue(text.contains("权限"));
        assertFalse(text.contains("must-not-leak"));
        assertFalse(text.contains("permission denied"));
    }

    @Test
    void applicationPermissionFailureIsExplainedWithoutQueryingOrLeakingDetails() {
        ReplenishmentWorkspaceService client = mock(ReplenishmentWorkspaceService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of());
        when(client.replenishmentSnapshot(tenant, 21, 3, false)).thenThrow(new AccessDeniedException("internal permission detail"));

        String text = new ReplenishmentChatBrief(client).brief("补货建议", tenant);

        assertTrue(text.contains("权限"));
        assertFalse(text.contains("internal permission detail"));
    }

    @Test
    void queryConfigurationFailureIsNotMisreportedAsPermissionFailure() {
        ReplenishmentWorkspaceService client = mock(ReplenishmentWorkspaceService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        DataAccessException failure = new DataAccessException(
                "database password=must-not-leak", new SQLException("syntax error", "42601")) { };
        when(client.replenishmentSnapshot(tenant, 21, 3, false)).thenThrow(failure);

        String text = new ReplenishmentChatBrief(client).brief("补货建议", tenant);

        assertTrue(text.contains("暂不可用"));
        assertFalse(text.contains("权限"));
        assertFalse(text.contains("must-not-leak"));
        assertFalse(text.contains("syntax error"));
    }

    @Test
    void queryTimeoutHasAnActionableMessage() {
        ReplenishmentWorkspaceService client = mock(ReplenishmentWorkspaceService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        DataAccessException failure = new DataAccessException(
                "database password=must-not-leak", new SQLException("statement timeout", "57014")) { };
        when(client.replenishmentSnapshot(tenant, 21, 3, false)).thenThrow(failure);

        String text = new ReplenishmentChatBrief(client).brief("补货建议", tenant);

        assertTrue(text.contains("查询超时"));
        assertTrue(text.contains("重试"));
        assertFalse(text.contains("must-not-leak"));
    }

    @Test
    void incompleteBriefShowsDataDateAndManualReviewBoundary() {
        ReplenishmentWorkspaceService client = mock(ReplenishmentWorkspaceService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        when(client.replenishmentSnapshot(tenant, 21, 3, false)).thenReturn(new ReplenishmentPlan(
                21, 0, List.of(), "DATA_INCOMPLETE", List.of("Shiraz: supplier unavailable"),
                Instant.parse("2026-11-03T04:00:00Z")));

        String text = new ReplenishmentChatBrief(client).brief("What do we need to buy?", tenant);

        assertTrue(text.contains("sales data updated unknown; latest inventory update unknown"));
        assertTrue(text.contains("sales window unknown to unknown"));
        assertTrue(text.contains("Manual review is required"));
        assertTrue(text.contains("no quantities were generated"));
    }

    @Test
    void incompleteBriefSeparatesInventoryAndSupplierDataGapsInBothLanguages() {
        ReplenishmentWorkspaceService client = mock(ReplenishmentWorkspaceService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        when(client.replenishmentSnapshot(tenant, 21, 3, false)).thenReturn(new ReplenishmentPlan(
                21, 0, List.of(), "DATA_INCOMPLETE",
                List.of("VB Cans: inventory data stale", "Shiraz: supplier unavailable"),
                Instant.parse("2026-11-03T04:00:00Z"), 3, 2, 1));

        String english = new ReplenishmentChatBrief(client).brief("What should I restock?", tenant);
        String chinese = new ReplenishmentChatBrief(client).brief("哪些商品需要补货？", tenant);

        assertTrue(english.contains("negative stock records needing reconciliation for 2 items"));
        assertTrue(english.contains("supplier details incomplete for 1 item"));
        assertTrue(chinese.contains("负库存待核对 2 项"));
        assertTrue(chinese.contains("供应商资料不完整 1 项"));
    }

    @Test
    void missingSalesHistoryDoesNotClaimThatNoRestockIsNeeded() {
        ReplenishmentWorkspaceService client = mock(ReplenishmentWorkspaceService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        when(client.replenishmentSnapshot(tenant, 21, 3, false)).thenReturn(new ReplenishmentPlan(
                21, 0, List.of(), "NO_DATA", List.of("sales history unavailable"), null, 4));

        String text = new ReplenishmentChatBrief(client).brief("What should I restock?", tenant);

        assertTrue(text.contains("No verifiable sales history"));
        assertTrue(text.contains("no replenishment quantities were generated"));
        assertFalse(text.contains("1970-01-01"));
    }

    @Test
    void partialDataGapIsShownAlongsideAvailableSuggestions() {
        ReplenishmentWorkspaceService client = mock(ReplenishmentWorkspaceService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        when(client.replenishmentSnapshot(tenant, 21, 3, false)).thenReturn(new ReplenishmentPlan(
                21, 1, List.of(new ReplenishmentSuggestion(1, "VB Cans", "Units", 24, 3.0, 2.0)),
                "DATA_INCOMPLETE", List.of("Shiraz: supplier unavailable"), Instant.now()));

        String text = new ReplenishmentChatBrief(client).brief("What should I restock?", tenant);

        assertTrue(text.contains("VB Cans"));
        assertTrue(text.contains("Some items are excluded pending data review"));
        assertTrue(text.contains("Shiraz: supplier unavailable"));

        String chinese = new ReplenishmentChatBrief(client).brief("哪些商品需要补货？", tenant);
        assertTrue(chinese.contains("部分商品因数据不全暂未纳入："));
        assertTrue(chinese.contains("Shiraz: supplier unavailable"));
    }

    @Test
    void shortageQuestionUsesGroundedRestockBriefAndExplainsNegativeStockExclusion() {
        ReplenishmentWorkspaceService client = mock(ReplenishmentWorkspaceService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        when(client.replenishmentSnapshot(tenant, 21, 3, false)).thenReturn(new ReplenishmentPlan(
                21, 1, List.of(new ReplenishmentSuggestion(1, "VB Cans", "Units", 24, 3.0, 2.0,
                        0d, 0d, null, 6d))));
        ReplenishmentChatBrief brief = new ReplenishmentChatBrief(client);

        String chinese = brief.brief("最近缺什么货？", tenant);
        assertTrue(chinese.startsWith("建议补货（覆盖 21 天）：1 个商品需要补货。"));
        assertTrue(chinese.contains("按近期销售速度与 21 天覆盖目标估算，以下商品库存偏低或已缺货"));
        assertTrue(chinese.contains("负库存属于数据异常，不按缺货处理，也不参与数量计算。"));
        assertFalse(chinese.contains("已按你的要求排除负库存商品"));
        assertTrue(chinese.contains("VB Cans"));
        assertFalse(chinese.contains("暂不支持"));

        String english = brief.brief("What are we short on?", tenant);
        assertTrue(english.startsWith("Top restock suggestions (21d cover): 1 item need order."));
        assertTrue(english.contains("low or out-of-stock items to prioritise"));
        assertTrue(english.contains("Negative stock is a data anomaly, not a shortage"));
        assertFalse(english.contains("excluded as requested"));
        assertFalse(english.contains("not supported"));
    }

    @Test
    void exclusionFollowUpIsAcknowledgedAndStillUsesOnlyVerifiableInventory() {
        ReplenishmentWorkspaceService client = mock(ReplenishmentWorkspaceService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        when(client.replenishmentSnapshot(tenant, 21, 3, false)).thenReturn(new ReplenishmentPlan(
                21, 1, List.of(new ReplenishmentSuggestion(1, "VB Cans", "Units", 24, 3.0, 2.0,
                        0d, 0d, null, 6d))));
        ReplenishmentChatBrief brief = new ReplenishmentChatBrief(client);

        String chinese = brief.brief("你建议补什么货物？除了那些负数的", tenant);
        assertTrue(chinese.contains("已按你的要求排除负库存商品；以下建议只使用库存数量可核验且未为负数的商品。"));
        assertFalse(chinese.contains("按近期销售速度与 21 天覆盖目标估算"));
        assertTrue(chinese.contains("VB Cans"));
        assertFalse(chinese.contains("暂不支持"));

        String english = brief.brief("What should I reorder, excluding negative stock?", tenant);
        assertTrue(english.contains("Negative-stock products are excluded as requested."));
        assertFalse(english.contains("low or out-of-stock items to prioritise"));
        assertTrue(english.contains("VB Cans"));
        assertFalse(english.contains("not supported"));
    }

    @Test
    void ordinaryReorderBriefDoesNotAddShortageOrExclusionBoilerplate() {
        ReplenishmentWorkspaceService client = mock(ReplenishmentWorkspaceService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        when(client.replenishmentSnapshot(tenant, 21, 3, false)).thenReturn(new ReplenishmentPlan(
                21, 1, List.of(new ReplenishmentSuggestion(1, "VB Cans", "Units", 24, 3.0, 2.0,
                        3d, 3d, null, 6d))));
        ReplenishmentChatBrief brief = new ReplenishmentChatBrief(client);

        String english = brief.brief("What should I restock?", tenant);
        String chinese = brief.brief("哪些商品需要补货？", tenant);

        assertFalse(english.contains("low or out-of-stock items to prioritise"));
        assertFalse(english.contains("excluded as requested"));
        assertFalse(chinese.contains("按近期销售速度与 21 天覆盖目标估算"));
        assertFalse(chinese.contains("已按你的要求排除负库存商品"));
    }

    @Test
    void revenueGroundedAdviceDisclosesTheActualDriversOfReplenishmentQuantities() {
        ReplenishmentWorkspaceService client = mock(ReplenishmentWorkspaceService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        when(client.replenishmentSnapshot(tenant, 21, 3, false)).thenReturn(new ReplenishmentPlan(
                21, 1, List.of(new ReplenishmentSuggestion(1, "VB Cans", "Units", 24, 3.0, 2.0,
                        3d, 3d, null, 6d))));
        ReplenishmentChatBrief brief = new ReplenishmentChatBrief(client);

        String chinese = brief.brief("根据最近一周的营业额情况，给我一些采购的建议", tenant);
        assertTrue(chinese.contains("不是用营业额直接推算的"));
        assertTrue(chinese.contains("近期销售速度、当前库存和覆盖目标"));
        assertTrue(chinese.contains("VB Cans"));

        String english = brief.brief("Give me purchasing advice based on last week's revenue", tenant);
        assertTrue(english.contains("not calculated from revenue"));
        assertTrue(english.contains("recent sales pace, current stock and the cover target"));
        assertTrue(english.contains("VB Cans"));

        String ordinary = brief.brief("What should I restock?", tenant);
        assertFalse(ordinary.contains("not calculated from revenue"));
        String ordinaryChinese = brief.brief("哪些商品需要补货？", tenant);
        assertFalse(ordinaryChinese.contains("不是用营业额直接推算的"));
    }

    @Test
    void explanationUsesTheFocusProductLineFromTheSameReplenishmentPlan() {
        ReplenishmentWorkspaceService client = mock(ReplenishmentWorkspaceService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        ReplenishmentWorkspaceView view = workspace(21, 1, List.of(
                line(5084, "VB Cans", "READY", 10d, 4d, 14d, 2d, 56d, 40d, 30d, 46d,
                        6d, 5, "CUB", 5d, "HIGH", List.of()),
                line(7001, "Shiraz", "READY", 5d, 0d, 5d, 1d, 14d, 12d, 12d, 16d,
                        12d, 3, "Accolade", 5d, "MEDIUM", List.of())));
        when(client.plan(tenant, 21, false, false, false, null)).thenReturn(view);
        ReplenishmentChatBrief brief = new ReplenishmentChatBrief(client);

        ReplenishmentChatBrief.Explanation explanation = brief.explain(
                "它昨天卖得最好，为什么需要补货？",
                Map.of("focus_product_id", "5084", "focus_product_name", "VB Cans"),
                tenant, true);

        assertEquals("replenishment_explanation", explanation.fastPathId());
        String text = explanation.text();
        assertTrue(text.contains("VB Cans"));
        assertTrue(text.contains("#5084"));
        assertTrue(text.contains("需要补货，原因如下"));
        assertTrue(text.contains("在手库存 10 件"));
        assertTrue(text.contains("在途 4 件"));
        assertTrue(text.contains("可用于补货计算的库存 14 件"));
        assertTrue(text.contains("有效日均需求 2 件"));
        assertTrue(text.contains("最近 28 天销量 56 件"));
        assertTrue(text.contains("在手库存约可覆盖 5.0 天"));
        assertTrue(text.contains("覆盖目标 21 天"));
        assertTrue(text.contains("规则法近期销量"));
        assertTrue(text.contains("缺口 46 件"));
        assertTrue(text.contains("按箱规 5 箱（每箱 6 件）取整"));
        assertTrue(text.contains("建议补货 30 件"));
        assertTrue(text.contains("缺货风险：高"));
        assertTrue(text.contains("供应商 CUB 记录交期约 5 天"));
        assertTrue(text.contains("不是用营业额直接推算的"));
        assertTrue(text.contains("VB Cans"));
        verify(client).plan(tenant, 21, false, false, false, null);
        assertEquals("5084", explanation.slots().get("focus_product_id"));
        assertEquals("VB Cans", explanation.slots().get("focus_product_name"));
    }

    @Test
    void explanationAnswersEnglishWhyQuestionByProductNameWithoutFocusSlots() {
        ReplenishmentWorkspaceService client = mock(ReplenishmentWorkspaceService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        ReplenishmentWorkspaceView view = workspace(21, 1, List.of(
                line(5084, "VB Cans", "READY", 10d, 4d, 14d, 2d, 56d, 40d, 30d, 46d,
                        6d, 5, "CUB", 5d, "HIGH", List.of())));
        when(client.plan(tenant, 21, false, false, false, null)).thenReturn(view);
        ReplenishmentChatBrief brief = new ReplenishmentChatBrief(client);

        ReplenishmentChatBrief.Explanation explanation = brief.explain(
                "Why does VB Cans need restocking?", Map.of(), tenant, false);

        assertEquals("replenishment_explanation", explanation.fastPathId());
        String text = explanation.text();
        assertTrue(text.contains("\"VB Cans\" #5084 needs restocking"));
        assertTrue(text.contains("On hand 10 units, on order 4 units"));
        assertTrue(text.contains("suggested order of 30 units"));
        assertTrue(text.contains("Stockout risk: high"));
        assertTrue(text.contains("supplier CUB records a lead time of about 5 days"));
        assertTrue(text.contains("not calculated from revenue"));
    }

    @Test
    void explanationWithoutAnyProductReferenceAsksForAProductInsteadOfListingTheStore() {
        ReplenishmentWorkspaceService client = mock(ReplenishmentWorkspaceService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        ReplenishmentWorkspaceView view = workspace(21, 1, List.of(
                line(5084, "VB Cans", "READY", 10d, 0d, 10d, 2d, 56d, 40d, 30d, 46d,
                        null, 5, "CUB", 5d, "HIGH", List.of())));
        when(client.plan(tenant, 21, false, false, false, null)).thenReturn(view);
        ReplenishmentChatBrief brief = new ReplenishmentChatBrief(client);

        ReplenishmentChatBrief.Explanation explanation = brief.explain("为什么需要补货？", Map.of(), tenant, true);

        assertEquals("replenishment_explanation_clarify", explanation.fastPathId());
        assertTrue(explanation.text().contains("具体商品"));
        assertTrue(explanation.text().contains("哪些商品需要补货"));
        assertFalse(explanation.text().contains("VB Cans"));
    }

    @Test
    void explanationForAProductNotInTheCurrentPlanSaysItIsNotListed() {
        ReplenishmentWorkspaceService client = mock(ReplenishmentWorkspaceService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        ReplenishmentWorkspaceView view = workspace(21, 1, List.of(
                line(5084, "VB Cans", "READY", 10d, 0d, 10d, 2d, 56d, 40d, 30d, 46d,
                        null, 5, "CUB", 5d, "HIGH", List.of())));
        when(client.plan(tenant, 21, false, false, false, null)).thenReturn(view);
        ReplenishmentChatBrief brief = new ReplenishmentChatBrief(client);

        ReplenishmentChatBrief.Explanation explanation = brief.explain(
                "为什么 #999 需要补货？", Map.of("focus_product_id", "999"), tenant, true);

        assertEquals("replenishment_explanation_not_listed", explanation.fastPathId());
        assertTrue(explanation.text().contains("#999"));
        assertTrue(explanation.text().contains("不在补货建议清单"));
        assertFalse(explanation.text().contains("VB Cans"));
    }

    @Test
    void explanationForReviewDataDisclosesDataBlockersAndDoesNotSuggestAnOrder() {
        ReplenishmentWorkspaceService client = mock(ReplenishmentWorkspaceService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        ReplenishmentWorkspaceView view = workspace(21, 1, List.of(
                line(5084, "VB Cans", "REVIEW_DATA", -3d, 0d, -3d, 2d, 56d, 40d, 0d, 0d,
                        6d, 5, "CUB", 0d, "HIGH", List.of("NEGATIVE_STOCK", "SUPPLIER_MISSING"))));
        when(client.plan(tenant, 21, false, false, false, null)).thenReturn(view);
        ReplenishmentChatBrief brief = new ReplenishmentChatBrief(client);

        ReplenishmentChatBrief.Explanation explanation = brief.explain(
                "为什么 VB Cans 需要补货？", Map.of("focus_product_id", "5084"), tenant, true);

        assertEquals("replenishment_explanation", explanation.fastPathId());
        String text = explanation.text();
        assertTrue(text.contains("需要先核对数据"));
        assertTrue(text.contains("负库存需要核对"));
        assertTrue(text.contains("未关联供应商"));
        assertTrue(text.contains("不按缺货处理"));
        assertTrue(text.contains("核对完成后会重新纳入可下单数量"));
        assertFalse(text.contains("建议补货"));
    }

    @Test
    void explanationQuestionDetectionOnlyMatchesWhyQuestions() {
        assertTrue(ReplenishmentChatBrief.isExplanationQuestion("昨天卖得最好的啤酒为什么需要补货？"));
        assertTrue(ReplenishmentChatBrief.isExplanationQuestion("Why does VB Cans need restocking?"));
        assertTrue(ReplenishmentChatBrief.isExplanationQuestion("How is the restock quantity calculated?"));
        assertFalse(ReplenishmentChatBrief.isExplanationQuestion("哪些商品需要补货？"));
        assertFalse(ReplenishmentChatBrief.isExplanationQuestion("What should I restock?"));
    }

    private static ReplenishmentWorkspaceView workspace(int coverageDays, int itemsNeedingOrder,
                                                        List<ReplenishmentWorkspaceView.ReplenishmentWorkspaceProduct> products) {
        ReplenishmentPlan snapshot = new ReplenishmentPlan(
                coverageDays, itemsNeedingOrder, List.of(), "VALID", List.of(), Instant.parse("2026-12-30T01:00:00Z"),
                0, 0, 0, 0, LocalDate.of(2026, 11, 4), LocalDate.of(2026, 12, 29), "Australia/Melbourne",
                Instant.parse("2026-12-30T01:00:00Z"), Instant.parse("2026-12-30T00:30:00Z"),
                30d, 0, 0, Map.of(), "OK", 46d, 30d);
        return new ReplenishmentWorkspaceView(
                "Cellarbrations at St Kilda Road", 56, coverageDays, coverageDays, products,
                false, 0, false, null, 0, Map.of(), "2026-12-30T01:00:00Z",
                null, null, null, null, null, snapshot);
    }

    private static ReplenishmentWorkspaceView.ReplenishmentWorkspaceProduct line(
            long id, String name, String status, double onHand, double onOrder, double forecastStock,
            double unitsPerDay, double recentUnits, double previousUnits, double suggestedQuantity,
            double demandShortfallQuantity, Double caseQuantity, Integer leadTimeDays, String supplierName,
            Double daysOfStock, String risk, List<String> issues) {
        return new ReplenishmentWorkspaceView.ReplenishmentWorkspaceProduct(
                id, name, "SKU-1", "Units", 0d, recentUnits, previousUnits, unitsPerDay, null, "steady",
                onHand, forecastStock, daysOfStock, status, issues, suggestedQuantity,
                "reason", List.of(), "rules_v1_weighted_velocity", 8.5d, 15.0d, risk, "LOW",
                List.of(), 9L, supplierName, caseQuantity, onOrder, leadTimeDays, "MANUAL",
                "VALID", "HIGH", null, null, "HIGH", "short", List.of(),
                demandShortfallQuantity, suggestedQuantity, leadTimeDays == null);
    }
}
