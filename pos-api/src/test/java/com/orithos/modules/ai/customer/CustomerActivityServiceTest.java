package com.orithos.modules.ai.customer;

import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.ai.AssistantResponseLanguage;
import com.orithos.modules.ai.customer.CustomerActivityReader.CustomerMatch;
import com.orithos.modules.ai.customer.CustomerActivityReader.ProductBuyer;
import com.orithos.modules.ai.customer.CustomerActivityReader.ProductBuyerPage;
import com.orithos.modules.ai.customer.CustomerActivityReader.ProductScope;
import com.orithos.modules.ai.customer.CustomerActivityReader.PurchaseHistoryPage;
import com.orithos.modules.ai.customer.CustomerActivityReader.PurchaseLine;
import com.orithos.modules.ai.customer.CustomerDirectoryReader.DateRange;
import com.orithos.modules.ai.customer.CustomerDirectoryReader.SalesLinkage;
import com.orithos.modules.ai.report.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CustomerActivityServiceTest {

    private static final long VENDOR = 55L;
    private static final long OUTLET = 87L;
    private static final ZoneId ZONE = ZoneId.of("Australia/Melbourne");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 25);
    private static final ProductScope PERONI = new ProductScope(
            List.of(10L, 11L), List.of("BEER"), List.of("PERONI NASTRO AZZURRO BTL330ML"), 2, false);

    private CustomerActivityReader reader;
    private CustomerDirectoryReader directoryReader;
    private BusinessTimezoneService timezone;
    private CustomerActivityService service;
    private TenantContext tenant;

    @BeforeEach
    void setUp() {
        AssistantResponseLanguage.clear();
        reader = mock(CustomerActivityReader.class);
        directoryReader = mock(CustomerDirectoryReader.class);
        timezone = mock(BusinessTimezoneService.class);
        when(timezone.zoneForVendor(VENDOR)).thenReturn(ZONE);
        when(timezone.today(VENDOR)).thenReturn(TODAY);
        service = new CustomerActivityService(reader, directoryReader, timezone);
        tenant = new TenantContext(VENDOR, 7L, OUTLET, List.of(OUTLET), Set.of("perm:customers.view"));
    }

    @AfterEach
    void clearLanguage() {
        AssistantResponseLanguage.clear();
    }

    @Test
    void productBuyerListShowsRealAggregatesInChinese() {
        when(reader.resolveProducts(eq("Peroni"), any(), eq(VENDOR), eq(OUTLET))).thenReturn(PERONI);
        when(reader.findProductBuyers(eq(PERONI), eq(CustomerActivityQuestion.Metric.UNITS), any(), eq(ZONE),
                eq(VENDOR), eq(OUTLET), eq(50))).thenReturn(new ProductBuyerPage(List.of(
                new ProductBuyer(1L, "张三", new BigDecimal("3"), new BigDecimal("89.50"), 2L,
                        LocalDate.of(2026, 12, 24))), 1));

        CustomerActivityService.Answer answer = service.tryAnswer("哪些客户买过Peroni？", tenant).orElseThrow();

        assertEquals("customer_product_buyers", answer.fastPathId());
        assertTrue(answer.text().contains("商品范围：“Peroni”"));
        assertTrue(answer.text().contains("匹配 2 个商品"));
        assertTrue(answer.text().contains("| 客户 | 购买件数 | 销售额 | 购买笔数 | 最近购买 |"));
        assertTrue(answer.text().contains("| 张三 | 3 | A$89.50 | 2 | 2026-12-24 |"));
        assertTrue(answer.text().contains("未关联") || answer.text().contains("已完成且未退款"));
        verify(directoryReader, never()).linkage(anyLong(), anyLong());
    }

    @Test
    void productScopedRankingUsesProductMetricPeriodAndLinkedCoverage() {
        when(reader.resolveProducts(eq("啤酒"), any(), eq(VENDOR), eq(OUTLET))).thenReturn(
                new ProductScope(List.of(20L, 21L), List.of("BEER", "Craft beer"), List.of("BEER A"), 2, false));
        when(reader.findProductBuyers(any(), eq(CustomerActivityQuestion.Metric.UNITS), any(), eq(ZONE),
                eq(VENDOR), eq(OUTLET), eq(5))).thenReturn(new ProductBuyerPage(List.of(
                new ProductBuyer(2L, "李四", new BigDecimal("12.5"), new BigDecimal("120.00"), 3L,
                        LocalDate.of(2026, 12, 20))), 1));
        when(directoryReader.linkage(VENDOR, OUTLET)).thenReturn(new SalesLinkage(500, 20, 3));

        CustomerActivityService.Answer answer = service.tryAnswer(
                "最近30天买啤酒最多的前5位客户", tenant).orElseThrow();

        assertEquals("customer_product_top_buyers", answer.fastPathId());
        assertTrue(answer.text().contains("统计范围：2026-11-26 至 2026-12-25"));
        assertTrue(answer.text().contains("按购买件数排序"));
        assertTrue(answer.text().contains("12.5"));
        assertTrue(answer.text().contains("500 笔已完成销售"));
        assertTrue(answer.text().contains("仅代表已关联交易"));
        ArgumentCaptor<DateRange> rangeCaptor = ArgumentCaptor.forClass(DateRange.class);
        verify(reader).findProductBuyers(any(), eq(CustomerActivityQuestion.Metric.UNITS),
                rangeCaptor.capture(), eq(ZONE), eq(VENDOR), eq(OUTLET), eq(5));
        assertEquals(new DateRange(LocalDate.of(2026, 11, 26), TODAY), rangeCaptor.getValue());
    }

    @Test
    void tooBroadOrMissingProductScopeNeverQueriesAllCustomers() {
        when(reader.resolveProducts(eq("酒"), any(), eq(VENDOR), eq(OUTLET)))
                .thenReturn(new ProductScope(List.of(), List.of(), List.of(), 5001, true));
        CustomerActivityService.Answer broad = service.tryAnswer("哪个客户买酒最多？", tenant).orElseThrow();
        assertTrue(broad.text().contains("太宽"));
        assertEquals("customer_activity_scope_too_broad", broad.fastPathId());
        verify(reader, never()).findProductBuyers(any(), any(), any(), any(), anyLong(), anyLong(), anyInt());

        when(reader.resolveProducts(eq("NoSuchItem"), any(), eq(VENDOR), eq(OUTLET)))
                .thenReturn(new ProductScope(List.of(), List.of(), List.of(), 0, false));
        CustomerActivityService.Answer missing = service.tryAnswer("哪些客户买过NoSuchItem？", tenant).orElseThrow();
        assertTrue(missing.text().contains("没有找到"));
        assertEquals("customer_activity_product_not_found", missing.fastPathId());
    }

    @Test
    void namedCustomerPurchaseHistoryIsItemisedAndDisclosed() {
        when(reader.findCustomerMatches("张三", VENDOR, OUTLET, 6))
                .thenReturn(List.of(new CustomerMatch(9L, "张三", "C001")));
        when(reader.findPurchaseHistory(eq(9L), any(), eq(ZONE), eq(VENDOR), eq(OUTLET), eq(20)))
                .thenReturn(new PurchaseHistoryPage(List.of(
                        new PurchaseLine(101L, LocalDate.of(2026, 12, 24), "PERONI NASTRO AZZURRO BTL330ML",
                                new BigDecimal("2"), new BigDecimal("24.00")),
                        new PurchaseLine(100L, LocalDate.of(2026, 12, 20), "CRAFT BEER",
                                new BigDecimal("1.5"), new BigDecimal("15.00"))), 5));

        CustomerActivityService.Answer answer = service.tryAnswer("张三最近买了什么商品？", tenant).orElseThrow();

        assertEquals("customer_purchase_history", answer.fastPathId());
        assertTrue(answer.text().contains("客户：张三（C001）"));
        assertTrue(answer.text().contains("共 5 条，以下显示最近 2 条"));
        assertTrue(answer.text().contains("| 日期 | 商品 | 数量 | 金额 |"));
        assertTrue(answer.text().contains("PERONI NASTRO AZZURRO BTL330ML"));
        assertTrue(answer.text().contains("| 2026-12-24 |"));
        assertTrue(answer.text().contains("A$24.00"));
        assertTrue(answer.text().contains("1.5"));
        verify(directoryReader, never()).linkage(anyLong(), anyLong());
    }

    @Test
    void multipleCustomerMatchesAskForCodeInsteadOfGuessing() {
        when(reader.findCustomerMatches("张三", VENDOR, OUTLET, 6)).thenReturn(List.of(
                new CustomerMatch(1L, "张三", "C001"), new CustomerMatch(2L, "张三", "C002")));

        CustomerActivityService.Answer answer = service.tryAnswer("张三的购买记录", tenant).orElseThrow();

        assertEquals("customer_history_customer_clarify", answer.fastPathId());
        assertTrue(answer.text().contains("找到多位"));
        assertTrue(answer.text().contains("C001"));
        verify(reader, never()).findPurchaseHistory(anyLong(), any(), any(), anyLong(), anyLong(), anyInt());
    }

    @Test
    void missingCustomerAndPermissionAndDatabaseFailureAreHonest() {
        TenantContext noPermission = new TenantContext(VENDOR, 7L, OUTLET, List.of(OUTLET),
                Set.of("perm:ai.report.query"));
        CustomerActivityService.Answer forbidden = service.tryAnswer("张三的购买记录", noPermission).orElseThrow();
        assertEquals("customer_activity_no_permission", forbidden.fastPathId());
        verifyNoInteractions(reader);

        when(reader.findCustomerMatches("Nobody", VENDOR, OUTLET, 6)).thenReturn(List.of());
        CustomerActivityService.Answer missing = service.tryAnswer("Nobody的购买记录", tenant).orElseThrow();
        assertEquals("customer_history_customer_not_found", missing.fastPathId());

        when(reader.findCustomerMatches("张三", VENDOR, OUTLET, 6))
                .thenThrow(new DataAccessResourceFailureException("database unavailable"));
        CustomerActivityService.Answer failed = service.tryAnswer("张三的购买记录", tenant).orElseThrow();
        assertEquals("customer_activity_unavailable", failed.fastPathId());
        assertTrue(failed.text().contains("暂时无法查询"));
    }

    @Test
    void unrelatedQuestionsAreNotHandledAndEnglishStaysEnglish() {
        assertTrue(service.tryAnswer("今天销售额是多少？", tenant).isEmpty());

        when(reader.resolveProducts(eq("Peroni"), any(), eq(VENDOR), eq(OUTLET))).thenReturn(PERONI);
        when(reader.findProductBuyers(eq(PERONI), any(), any(), eq(ZONE), eq(VENDOR), eq(OUTLET), eq(50)))
                .thenReturn(new ProductBuyerPage(List.of(), 0));
        CustomerActivityService.Answer english = service.tryAnswer("Which customers bought Peroni?", tenant).orElseThrow();
        assertTrue(english.text().contains("No customers have completed"));
        assertFalse(english.text().contains("没有找到"));
    }

    @Test
    void writeQuestionsNeverBecomeReadOnlyActivity() {
        Optional<CustomerActivityService.Answer> answer = service.tryAnswer(
                "把客户张三的购买记录删除", tenant);
        assertTrue(answer.isEmpty());
        verifyNoInteractions(reader);
    }
}
