package com.orithos.modules.ai.customer;

import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.ai.AssistantResponseLanguage;
import com.orithos.modules.ai.customer.CustomerActivityReader.CustomerMatch;
import com.orithos.modules.ai.customer.CustomerActivityReader.CustomerValueSummary;
import com.orithos.modules.ai.customer.CustomerActivityReader.FilteredCustomer;
import com.orithos.modules.ai.customer.CustomerActivityReader.FilteredCustomerPage;
import com.orithos.modules.ai.customer.CustomerActivityReader.ProductBuyer;
import com.orithos.modules.ai.customer.CustomerActivityReader.ProductBuyerPage;
import com.orithos.modules.ai.customer.CustomerActivityReader.PaymentLine;
import com.orithos.modules.ai.customer.CustomerActivityReader.ProductScope;
import com.orithos.modules.ai.customer.CustomerActivityReader.PurchaseHistoryPage;
import com.orithos.modules.ai.customer.CustomerActivityReader.PurchaseLine;
import com.orithos.modules.ai.customer.CustomerActivityReader.RevisionLine;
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
import java.time.LocalDateTime;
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

    @Test
    void customerValueSummaryExplainsBothDenominatorsAndCoverage() {
        when(reader.summarizeCustomerValue(any(), eq(ZONE), eq(VENDOR), eq(OUTLET)))
                .thenReturn(new CustomerValueSummary(21, 10, 20, 4, new BigDecimal("1000.00")));
        when(directoryReader.linkage(VENDOR, OUTLET)).thenReturn(new SalesLinkage(163148, 267, 11));

        CustomerActivityService.Answer answer = service.tryAnswer("每位客户平均消费多少？", tenant).orElseThrow();

        assertEquals("customer_value_summary", answer.fastPathId());
        assertTrue(answer.text().contains("门店客户总数：21 位"));
        assertTrue(answer.text().contains("有购买记录的已关联客户：10 位"));
        assertTrue(answer.text().contains("**平均每位购买客户消费：A$100.00**"));
        assertTrue(answer.text().contains("平均每笔消费（已关联）：A$50.00"));
        assertTrue(answer.text().contains("平均每位购买客户购买次数（购买频率）：2 笔"));
        assertTrue(answer.text().contains("复购客户（购买 2 笔及以上）：4 位；复购率：40%"));
        assertTrue(answer.text().contains("按全店客户数（含未购买）平均消费：A$47.62"));
        assertTrue(answer.text().contains("163,148 笔已完成销售"));
        assertTrue(answer.text().contains("纳入其中 20 笔未退款的已关联销售"));
    }

    @Test
    void customerValueWithNoLinkedSalesSaysSoInsteadOfDividingByZero() {
        when(reader.summarizeCustomerValue(any(), eq(ZONE), eq(VENDOR), eq(OUTLET)))
                .thenReturn(new CustomerValueSummary(21, 0, 0, 0, BigDecimal.ZERO));
        when(directoryReader.linkage(VENDOR, OUTLET)).thenReturn(new SalesLinkage(163148, 0, 0));

        CustomerActivityService.Answer answer = service.tryAnswer("上个月复购率是多少？", tenant).orElseThrow();
        assertTrue(answer.text().contains("暂时无法计算客户平均消费、复购率或购买频率"));
        assertTrue(answer.text().contains("未关联客户的交易无法归属"));
    }

    @Test
    void owingThresholdFilterReturnsOnlyFilteredRowsAndCountModeUsesTotal() {
        FilteredCustomer row = new FilteredCustomer(4L, "张三", "0412000001", "z@example.com",
                new BigDecimal("132.50"), BigDecimal.ZERO, null, "Loyalty Customer Group",
                LocalDateTime.of(2026, 11, 10, 9, 0), LocalDate.of(2026, 12, 1), 2,
                true, 3);
        when(reader.findFilteredCustomers(any(), any(), eq(TODAY), eq(ZONE), eq(VENDOR), eq(OUTLET)))
                .thenReturn(new FilteredCustomerPage(List.of(row), 3));

        CustomerActivityService.Answer list = service.tryAnswer("哪些客户欠款超过100？", tenant).orElseThrow();
        assertEquals("customer_filter_list", list.fastPathId());
        assertTrue(list.text().contains("当前欠款 > A$100.00"));
        assertTrue(list.text().contains("| 客户 | 当前欠款 | 电话 | 邮箱 |"));
        assertTrue(list.text().contains("| 张三 | A$132.50 | 041****001 | *@example.com |"));
        assertTrue(list.text().contains("电话和邮箱已脱敏显示"));
        assertTrue(list.text().contains("共 3 位，以下显示前 1 位"));

        ArgumentCaptor<CustomerFilterQuestion> captor = ArgumentCaptor.forClass(CustomerFilterQuestion.class);
        verify(reader, org.mockito.Mockito.times(1)).findFilteredCustomers(
                captor.capture(), any(), eq(TODAY), eq(ZONE), eq(VENDOR), eq(OUTLET));
        assertEquals(CustomerFilterQuestion.Kind.OWING_ABOVE, captor.getValue().kind());
        assertEquals(new BigDecimal("100"), captor.getValue().threshold());

        CustomerActivityService.Answer count = service.tryAnswer("有多少客户欠款超过100？", tenant).orElseThrow();
        assertEquals("customer_filter_count", count.fastPathId());
        assertTrue(count.text().contains("客户共 3 位"));
    }

    @Test
    void birthdayAndInactiveAndCreatedFiltersUseStoreDateAndRealFields() {
        when(reader.findFilteredCustomers(any(), any(), eq(TODAY), eq(ZONE), eq(VENDOR), eq(OUTLET)))
                .thenReturn(new FilteredCustomerPage(List.of(new FilteredCustomer(
                        5L, "李四", null, null, BigDecimal.ZERO, BigDecimal.ZERO,
                        LocalDate.of(1990, 12, 2), null, null, null, 0, false, 1)), 1));

        CustomerActivityService.Answer birthday = service.tryAnswer("哪些客户生日在本月？", tenant).orElseThrow();
        assertTrue(birthday.text().contains("本月生日（12 月）"));
        assertTrue(birthday.text().contains("| 李四 | 1990-12-02 | 未登记 | 未登记 |"));

        when(reader.findFilteredCustomers(any(), any(), eq(TODAY), eq(ZONE), eq(VENDOR), eq(OUTLET)))
                .thenReturn(new FilteredCustomerPage(List.of(new FilteredCustomer(
                        6L, "王五", "0400000000", null, BigDecimal.ZERO, BigDecimal.ZERO,
                        null, null, null, null, 0, true, 1)), 1));
        CustomerActivityService.Answer inactive = service.tryAnswer(
                "最近90天没购买的客户有哪些？", tenant).orElseThrow();
        assertTrue(inactive.text().contains("最近 90 天没有购买记录（含从未购买）"));
        assertTrue(inactive.text().contains("| 王五 | 从未购买 | 0 | 040****000 | 未登记 |"));

        when(reader.findFilteredCustomers(any(), any(), eq(TODAY), eq(ZONE), eq(VENDOR), eq(OUTLET)))
                .thenReturn(new FilteredCustomerPage(List.of(), 0));
        CustomerActivityService.Answer created = service.tryAnswer("本月新增客户有多少？", tenant).orElseThrow();
        assertEquals("customer_filter_count", created.fastPathId());
        assertTrue(created.text().contains("创建于 2026-12-01 至 2026-12-25"));
        assertTrue(created.text().contains("客户共 0 位"));

        ArgumentCaptor<DateRange> rangeCaptor = ArgumentCaptor.forClass(DateRange.class);
        verify(reader, org.mockito.Mockito.times(3)).findFilteredCustomers(
                any(), rangeCaptor.capture(), eq(TODAY), eq(ZONE), eq(VENDOR), eq(OUTLET));
        assertEquals(new DateRange(LocalDate.of(2026, 12, 1), TODAY), rangeCaptor.getValue());
    }

    @Test
    void namedCustomerPaymentHistoryIncludesTenderStatusAndSource() {
        when(reader.findCustomerMatches("张三", VENDOR, OUTLET, 6))
                .thenReturn(List.of(new CustomerMatch(9L, "张三", "C001")));
        when(reader.findCustomerPayments(9L, ZONE, OUTLET, 20)).thenReturn(List.of(
                new PaymentLine(501L, "sale", 101L, "Cash", "COMPLETED",
                        new BigDecimal("24.00"), LocalDateTime.of(2026, 12, 24, 15, 30), 2),
                new PaymentLine(502L, "account", null, "Store credit", "VOIDED",
                        new BigDecimal("10.00"), LocalDateTime.of(2026, 11, 1, 10, 0), 2)));

        CustomerActivityService.Answer answer = service.tryAnswer("张三的付款记录", tenant).orElseThrow();

        assertEquals("customer_payment_history", answer.fastPathId());
        assertTrue(answer.text().contains("共 2 条"));
        assertTrue(answer.text().contains("| 时间 | 类型 | 方式 | 状态 | 金额 | 关联销售 |"));
        assertTrue(answer.text().contains("| 2026-12-24 15:30 | 销售支付 | Cash | 已完成 | A$24.00 | #101 |"));
        assertTrue(answer.text().contains("| 2026-11-01 10:00 | 客户账户付款 | Store credit | 已作废 | A$10.00 | — |"));
    }

    @Test
    void namedCustomerRevisionHistoryNeverHidesOldAndNewValues() {
        when(reader.findCustomerMatches("张三", VENDOR, OUTLET, 6))
                .thenReturn(List.of(new CustomerMatch(9L, "张三", "C001")));
        when(reader.findCustomerRevisions(9L, OUTLET, 20)).thenReturn(List.of(new RevisionLine(
                77L, "UPDATE", "phone", "0412000000", "0412000001", "Phone updated",
                "李四", LocalDateTime.of(2026, 12, 20, 9, 15), 1)));

        CustomerActivityService.Answer answer = service.tryAnswer("张三的变更历史", tenant).orElseThrow();

        assertEquals("customer_revision_history", answer.fastPathId());
        assertTrue(answer.text().contains("客户资料变更记录（按时间倒序），共 1 条"));
        assertTrue(answer.text().contains("| 时间 | 操作 | 字段 | 旧值 | 新值 | 修改人 |"));
        assertTrue(answer.text().contains("| 2026-12-20 09:15 | UPDATE | phone | 041****000 | 041****001 | 李四 |"));
    }

    @Test
    void missingPaymentOrRevisionLedgerRowsAreReportedAsEmpty() {
        when(reader.findCustomerMatches("张三", VENDOR, OUTLET, 6))
                .thenReturn(List.of(new CustomerMatch(9L, "张三", "C001")));
        when(reader.findCustomerPayments(9L, ZONE, OUTLET, 20)).thenReturn(List.of());
        when(reader.findCustomerRevisions(9L, OUTLET, 20)).thenReturn(List.of());

        CustomerActivityService.Answer payments = service.tryAnswer("张三的付款记录", tenant).orElseThrow();
        assertTrue(payments.text().contains("没有找到张三（C001）的付款记录"));
        CustomerActivityService.Answer revisions = service.tryAnswer("张三的修改记录", tenant).orElseThrow();
        assertTrue(revisions.text().contains("没有找到张三（C001）的客户资料变更记录"));
    }

    @Test
    void pointsLedgerLimitationIsExplicitWithoutReadingCustomerRows() {
        CustomerActivityService.Answer answer = service.tryAnswer("张三的积分流水", tenant).orElseThrow();
        assertEquals("customer_loyalty_history_unavailable", answer.fastPathId());
        assertTrue(answer.text().contains("只有客户的积分余额，没有积分变动流水"));
        verifyNoInteractions(reader);
    }
}
