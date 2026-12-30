package com.orithos.modules.ai.customer;

import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.ai.AssistantResponseLanguage;
import com.orithos.modules.ai.customer.CustomerDirectoryReader.Address;
import com.orithos.modules.ai.customer.CustomerDirectoryReader.Addresses;
import com.orithos.modules.ai.customer.CustomerDirectoryReader.CustomerProfile;
import com.orithos.modules.ai.customer.CustomerDirectoryReader.CustomerProfilePage;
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
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CustomerDirectoryServiceTest {

    private static final long VENDOR = 55L;
    private static final long OUTLET = 87L;
    private static final ZoneId ZONE = ZoneId.of("Australia/Melbourne");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 25);

    private CustomerDirectoryReader reader;
    private BusinessTimezoneService timezone;
    private CustomerDirectoryService service;
    private TenantContext tenant;

    @BeforeEach
    void setUp() {
        AssistantResponseLanguage.clear();
        reader = mock(CustomerDirectoryReader.class);
        timezone = mock(BusinessTimezoneService.class);
        when(timezone.zoneForVendor(VENDOR)).thenReturn(ZONE);
        when(timezone.today(VENDOR)).thenReturn(TODAY);
        service = new CustomerDirectoryService(reader, timezone);
        tenant = new TenantContext(VENDOR, 7L, OUTLET, List.of(OUTLET), Set.of("perm:customers.view"));
    }

    @AfterEach
    void clearLanguage() {
        AssistantResponseLanguage.clear();
    }

    @Test
    void explicitEnglishPreferenceSwitchesAChineseContactQuestionToEnglishAndMasksContacts() {
        AssistantResponseLanguage.bind("en");
        CustomerProfile profile = profile("张三", Map.of(
                CustomerField.PHONE, List.of("0412 000 001", "03 9000 0001"),
                CustomerField.EMAIL, List.of("zhang@example.com", "billing@example.com"),
                CustomerField.LAST_PURCHASE, LocalDate.of(2026, 12, 24)
        ));
        when(reader.findProfiles(any(), any(), eq(ZONE), eq(VENDOR), eq(OUTLET)))
                .thenReturn(new CustomerProfilePage(List.of(profile), 1));
        when(reader.linkage(VENDOR, OUTLET)).thenReturn(new SalesLinkage(1000, 2, 1));

        CustomerDirectoryService.Answer answer = service.tryAnswer(
                "列出最近购买的客户手机号和邮箱", tenant).orElseThrow();

        assertNotNull(answer);
        assertTrue(answer.text().contains("Phone"));
        assertTrue(answer.text().contains("041****001 / 039****001"));
        assertTrue(answer.text().contains("z***g@example.com; b***g@example.com"));
        assertTrue(answer.text().contains("Period: all history (newest first)"));
        assertTrue(answer.text().contains("unlinked sales cannot be attributed"));
        assertTrue(answer.text().contains("1,000 completed sales"));
        assertTrue(answer.text().contains("masked for customer privacy"));
        assertFalse(answer.text().contains("0412 000 001"));
        assertFalse(answer.text().contains("zhang@example.com"));
        assertFalse(answer.text().contains("统计范围"));

        ArgumentCaptor<CustomerDirectoryQuestion> queryCaptor =
                ArgumentCaptor.forClass(CustomerDirectoryQuestion.class);
        ArgumentCaptor<DateRange> rangeCaptor = ArgumentCaptor.forClass(DateRange.class);
        verify(reader).findProfiles(queryCaptor.capture(), rangeCaptor.capture(), eq(ZONE), eq(VENDOR), eq(OUTLET));
        assertEquals(CustomerDirectoryQuestion.Mode.RECENT_BUYERS, queryCaptor.getValue().mode());
        assertEquals(null, rangeCaptor.getValue());
        verify(reader, never()).countProfiles(any(), any(), any(), anyLong(), anyLong());
    }

    @Test
    void topBuyerQuestionUsesSpendRankingMonthRangeAndDisclosesLinkedCoverage() {
        CustomerProfile profile = profile("李四", Map.of(
                CustomerField.PHONE, List.of("0400 000 002"),
                CustomerField.ORDER_COUNT, 8L,
                CustomerField.TOTAL_SPENT, new BigDecimal("880.50"),
                CustomerField.LAST_PURCHASE, LocalDate.of(2026, 11, 20)
        ));
        when(reader.findProfiles(any(), any(), eq(ZONE), eq(VENDOR), eq(OUTLET)))
                .thenReturn(new CustomerProfilePage(List.of(profile), 1));
        when(reader.linkage(VENDOR, OUTLET)).thenReturn(new SalesLinkage(500, 20, 3));

        CustomerDirectoryService.Answer answer = service.tryAnswer(
                "上个月消费最高的前5位客户的手机号", tenant).orElseThrow();

        assertTrue(answer.text().contains("按销售额排序"));
        assertTrue(answer.text().contains("统计范围：2026-11-01 至 2026-11-30"));
        assertTrue(answer.text().contains("A$880.50"));
        assertTrue(answer.text().contains("500 笔已完成销售"));
        assertTrue(answer.text().contains("仅代表已关联交易"));
        ArgumentCaptor<CustomerDirectoryQuestion> queryCaptor =
                ArgumentCaptor.forClass(CustomerDirectoryQuestion.class);
        ArgumentCaptor<DateRange> rangeCaptor = ArgumentCaptor.forClass(DateRange.class);
        verify(reader).findProfiles(queryCaptor.capture(), rangeCaptor.capture(), eq(ZONE), eq(VENDOR), eq(OUTLET));
        assertTrue(queryCaptor.getValue().rankBySpend());
        assertEquals(5, queryCaptor.getValue().limit());
        assertEquals(new DateRange(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)),
                rangeCaptor.getValue());
    }

    @Test
    void countOnlyUsesTheFilteredCountWithoutReturningContactRows() {
        when(reader.countProfiles(any(), any(), eq(ZONE), eq(VENDOR), eq(OUTLET))).thenReturn(1L);

        CustomerDirectoryService.Answer answer = service.tryAnswer("有多少客户有邮箱？", tenant).orElseThrow();

        assertTrue(answer.text().contains("符合条件（有邮箱）"));
        assertTrue(answer.text().contains("1 位"));
        verify(reader, never()).findProfiles(any(), any(), any(), anyLong(), anyLong());
        verify(reader).countProfiles(any(), any(), eq(ZONE), eq(VENDOR), eq(OUTLET));
    }

    @Test
    void specificCustomerReturnsAllAvailableProfileFields() {
        EnumMap<CustomerField, Object> values = profileValues("张三", Map.of());
        values.put(CustomerField.CODE, "C001");
        values.put(CustomerField.PHONE, List.of("0412 000 001"));
        values.put(CustomerField.EMAIL, List.of("zhang@example.com"));
        values.put(CustomerField.CUSTOMER_GROUP, "VIP");
        values.put(CustomerField.LOYALTY_POINTS, new BigDecimal("12.5"));
        values.put(CustomerField.CURRENT_OWING, new BigDecimal("25.00"));
        values.put(CustomerField.ADDRESS, new Addresses(
                new Address("1 Example St", null, "Melbourne", "3000", "VIC", "Australia"), null));
        CustomerProfile profile = new CustomerProfile(9L, "张三", Map.copyOf(values));
        when(reader.findProfiles(any(), any(), eq(ZONE), eq(VENDOR), eq(OUTLET)))
                .thenReturn(new CustomerProfilePage(List.of(profile), 1));

        CustomerDirectoryService.Answer answer = service.tryAnswer("张三的完整资料", tenant).orElseThrow();

        assertTrue(answer.text().contains("**1. 张三**"));
        assertTrue(answer.text().contains("- 客户编号：C001"));
        assertTrue(answer.text().contains("- 手机 / 电话：041****001"));
        assertTrue(answer.text().contains("- 邮箱：z***g@example.com"));
        assertTrue(answer.text().contains("手机号和邮箱已脱敏显示"));
        assertFalse(answer.text().contains("0412 000 001"));
        assertFalse(answer.text().contains("zhang@example.com"));
        assertTrue(answer.text().contains("- 客户分组：VIP"));
        assertTrue(answer.text().contains("- 积分：12.5"));
        assertTrue(answer.text().contains("- 当前欠款：A$25.00"));
        assertTrue(answer.text().contains("- 地址：1 Example St, Melbourne, 3000, VIC, Australia"));
        verify(reader, never()).linkage(anyLong(), anyLong());
    }

    @Test
    void customerPermissionIsRequiredBeforeAnyQuery() {
        TenantContext noPermission = new TenantContext(VENDOR, 7L, OUTLET, List.of(OUTLET), Set.of("perm:ai.report.query"));

        CustomerDirectoryService.Answer answer = service.tryAnswer("张三的手机号", noPermission).orElseThrow();

        assertTrue(answer.text().contains("没有查看客户资料的权限"));
        assertEquals("customer_directory_no_permission", answer.fastPathId());
        verifyNoInteractions(reader);
    }

    @Test
    void adminAndCustomerViewerPermissionsCanRead() {
        TenantContext admin = new TenantContext(VENDOR, 1L, OUTLET, List.of(OUTLET), Set.of("ROLE_ADMIN"));
        when(reader.findProfiles(any(), any(), eq(ZONE), eq(VENDOR), eq(OUTLET)))
                .thenReturn(new CustomerProfilePage(List.of(profile("张三", Map.of(
                        CustomerField.PHONE, List.of("0412 000 001")))), 1));

        assertTrue(service.tryAnswer("张三的手机号", admin).isPresent());
        assertTrue(service.tryAnswer("张三的手机号", tenant).isPresent());
    }

    @Test
    void isolatedTenantWithoutOutletIsRejected() {
        TenantContext noOutlet = new TenantContext(VENDOR, 7L, null, List.of(), Set.of("perm:customers.view"));

        CustomerDirectoryService.Answer answer = service.tryAnswer("张三的手机号", noOutlet).orElseThrow();

        assertTrue(answer.text().contains("没有绑定门店"));
        verifyNoInteractions(reader);
    }

    @Test
    void databaseFailureProducesAnHonestRetryMessage() {
        when(reader.findProfiles(any(), any(), eq(ZONE), eq(VENDOR), eq(OUTLET)))
                .thenThrow(new DataAccessResourceFailureException("database unavailable"));

        CustomerDirectoryService.Answer answer = service.tryAnswer("张三的手机号", tenant).orElseThrow();

        assertTrue(answer.text().contains("暂时无法查询"));
        assertEquals("customer_directory_unavailable", answer.fastPathId());
    }

    @Test
    void writingContactDetailsNeverEntersTheReadOnlyDirectory() {
        Optional<CustomerDirectoryService.Answer> answer =
                service.tryAnswer("修改客户张三的手机号为0412000000", tenant);

        assertTrue(answer.isEmpty());
        verifyNoInteractions(reader);
    }

    @Test
    void unsupportedFiltersAreClarifiedBeforeAnyDatabaseRead() {
        CustomerDirectoryService.Answer numeric = service.tryAnswer("哪些客户欠款超过100？", tenant).orElseThrow();
        assertTrue(numeric.text().contains("没有执行"));
        assertEquals("customer_directory_numeric_clarify", numeric.fastPathId());

        CustomerDirectoryService.Answer inactive = service.tryAnswer(
                "最近90天没购买的客户有哪些？", tenant).orElseThrow();
        assertTrue(inactive.text().contains("不会把它当成"));
        assertEquals("customer_directory_inactive_clarify", inactive.fastPathId());

        CustomerDirectoryService.Answer productRanking = service.tryAnswer(
                "哪个客户买啤酒最多？", tenant).orElseThrow();
        assertTrue(productRanking.text().contains("全店客户排行"));
        assertEquals("customer_directory_product_scope_clarify", productRanking.fastPathId());

        CustomerDirectoryService.Answer attribute = service.tryAnswer(
                "哪些客户生日在本月？", tenant).orElseThrow();
        assertTrue(attribute.text().contains("未筛选"));
        assertEquals("customer_directory_attribute_clarify", attribute.fastPathId());

        verifyNoInteractions(reader);
    }

    @Test
    void productAndHistoryActivityIsDelegatedBeforeTheMasterDataParser() {
        CustomerActivityService activity = mock(CustomerActivityService.class);
        when(activity.tryAnswer(eq("哪些客户买过Peroni？"), eq(tenant))).thenReturn(Optional.of(
                new CustomerActivityService.Answer("商品购买客户结果", "customer_product_buyers")));
        CustomerDirectoryService withActivity = new CustomerDirectoryService(reader, timezone, activity);

        CustomerDirectoryService.Answer answer = withActivity.tryAnswer(
                "哪些客户买过Peroni？", tenant).orElseThrow();

        assertEquals("customer_product_buyers", answer.fastPathId());
        assertEquals("商品购买客户结果", answer.text());
        verifyNoInteractions(reader);
    }

    @Test
    void englishQuestionStillGetsEnglishAnswer() {
        when(reader.findProfiles(any(), any(), eq(ZONE), eq(VENDOR), eq(OUTLET)))
                .thenReturn(new CustomerProfilePage(List.of(profile("Alex", Map.of(
                        CustomerField.EMAIL, List.of("alex@example.com")))), 1));

        CustomerDirectoryService.Answer answer = service.tryAnswer("What is Alex's email?", tenant).orElseThrow();

        assertTrue(answer.text().contains("Found 1 customers matching"));
        assertTrue(answer.text().contains("a***x@example.com"));
        assertTrue(answer.text().contains("masked for customer privacy"));
        assertFalse(answer.text().contains("alex@example.com"));
    }

    @Test
    void projectionFollowUpKeepsThePreviousRecentBuyerScopeAndLimit() {
        AssistantResponseLanguage.bind("zh");
        CustomerProfile profile = profile("张三", Map.of(
                CustomerField.PHONE, List.of("0412 000 001"),
                CustomerField.LAST_PURCHASE, LocalDate.of(2026, 12, 24),
                CustomerField.ORDER_COUNT, 3L,
                CustomerField.TOTAL_SPENT, new BigDecimal("120.00")
        ));
        when(reader.findProfiles(any(), any(), eq(ZONE), eq(VENDOR), eq(OUTLET)))
                .thenReturn(new CustomerProfilePage(List.of(profile), 1));
        when(reader.linkage(VENDOR, OUTLET)).thenReturn(new SalesLinkage(100, 2, 1));

        CustomerDirectoryService.Answer first = service.tryAnswer("列出最近购买的客户", tenant).orElseThrow();
        assertEquals("customer_directory", first.fastPathId());
        assertTrue(first.slots().containsKey("customer_mode"));
        org.mockito.Mockito.clearInvocations(reader);

        CustomerDirectoryService.Answer followUp = service.tryAnswer(
                "只要手机号", tenant, "customer_directory", first.slots()).orElseThrow();

        ArgumentCaptor<CustomerDirectoryQuestion> queryCaptor =
                ArgumentCaptor.forClass(CustomerDirectoryQuestion.class);
        verify(reader).findProfiles(queryCaptor.capture(), any(), eq(ZONE), eq(VENDOR), eq(OUTLET));
        CustomerDirectoryQuestion query = queryCaptor.getValue();
        assertEquals(CustomerDirectoryQuestion.Mode.RECENT_BUYERS, query.mode());
        assertEquals(EnumSet.of(CustomerField.PHONE), query.fields());
        assertTrue(query.projectionOnly());
        assertEquals(50, query.limit());
        assertTrue(followUp.text().contains("041****001"));
        assertTrue(followUp.text().contains("| 手机 / 电话 |"));
        assertFalse(followUp.text().contains("A$120.00"));
    }

    @Test
    void projectionFollowUpKeepsThePreviousTopBuyerScopeRankingAndPeriod() {
        CustomerProfile profile = profile("李四", Map.of(
                CustomerField.PHONE, List.of("0400 000 002"),
                CustomerField.ORDER_COUNT, 8L,
                CustomerField.TOTAL_SPENT, new BigDecimal("880.50")
        ));
        when(reader.findProfiles(any(), any(), eq(ZONE), eq(VENDOR), eq(OUTLET)))
                .thenReturn(new CustomerProfilePage(List.of(profile), 1));
        when(reader.linkage(VENDOR, OUTLET)).thenReturn(new SalesLinkage(500, 20, 3));

        CustomerDirectoryService.Answer first = service.tryAnswer("上个月消费最高的前5位客户", tenant).orElseThrow();
        org.mockito.Mockito.clearInvocations(reader);

        CustomerDirectoryService.Answer followUp = service.tryAnswer(
                "只要手机号", tenant, "customer_directory", first.slots()).orElseThrow();

        ArgumentCaptor<CustomerDirectoryQuestion> queryCaptor =
                ArgumentCaptor.forClass(CustomerDirectoryQuestion.class);
        ArgumentCaptor<DateRange> rangeCaptor = ArgumentCaptor.forClass(DateRange.class);
        verify(reader).findProfiles(queryCaptor.capture(), rangeCaptor.capture(), eq(ZONE), eq(VENDOR), eq(OUTLET));
        CustomerDirectoryQuestion query = queryCaptor.getValue();
        assertEquals(CustomerDirectoryQuestion.Mode.TOP_BUYERS, query.mode());
        assertTrue(query.rankBySpend());
        assertEquals(5, query.limit());
        assertEquals(CustomerDirectoryQuestion.PeriodKind.LAST_MONTH, query.period().kind());
        assertTrue(query.projectionOnly());
        assertEquals(new DateRange(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)), rangeCaptor.getValue());
        assertTrue(followUp.text().contains("040****002"));
        assertFalse(followUp.text().contains("A$880.50"));
    }

    @Test
    void bareProjectionWithoutCustomerContextStartsUnfiltered() {
        when(reader.findProfiles(any(), any(), eq(ZONE), eq(VENDOR), eq(OUTLET)))
                .thenReturn(new CustomerProfilePage(List.of(profile("王五", Map.of(
                        CustomerField.PHONE, List.of("0400 000 003")))), 1));

        service.tryAnswer("只要手机号", tenant, "sales_summary", Map.of("customer_mode", "TOP_BUYERS", "customer_limit", "5"))
                .orElseThrow();

        ArgumentCaptor<CustomerDirectoryQuestion> queryCaptor =
                ArgumentCaptor.forClass(CustomerDirectoryQuestion.class);
        verify(reader).findProfiles(queryCaptor.capture(), any(), eq(ZONE), eq(VENDOR), eq(OUTLET));
        assertEquals(CustomerDirectoryQuestion.Mode.ALL, queryCaptor.getValue().mode());
        assertEquals(50, queryCaptor.getValue().limit());
    }

    @Test
    void completedPurchaseCustomersReturnOnlyPhoneLastFour() {
        AssistantResponseLanguage.bind("zh");
        CustomerProfile profile = profile("张三", Map.of(
                CustomerField.PHONE, List.of("0412 000 001")
        ));
        when(reader.findProfiles(any(), any(), eq(ZONE), eq(VENDOR), eq(OUTLET)))
                .thenReturn(new CustomerProfilePage(List.of(profile), 1));
        when(reader.linkage(VENDOR, OUTLET)).thenReturn(new SalesLinkage(100, 2, 1));

        CustomerDirectoryService.Answer answer = service.tryAnswer(
                "把昨天成交客户的手机号后四位列出来", tenant).orElseThrow();

        ArgumentCaptor<CustomerDirectoryQuestion> queryCaptor =
                ArgumentCaptor.forClass(CustomerDirectoryQuestion.class);
        ArgumentCaptor<DateRange> rangeCaptor = ArgumentCaptor.forClass(DateRange.class);
        verify(reader).findProfiles(queryCaptor.capture(), rangeCaptor.capture(), eq(ZONE), eq(VENDOR), eq(OUTLET));
        CustomerDirectoryQuestion query = queryCaptor.getValue();
        assertEquals(CustomerDirectoryQuestion.Mode.RECENT_BUYERS, query.mode());
        assertEquals(EnumSet.of(CustomerField.PHONE_LAST4), query.fields());
        assertTrue(query.projectionOnly());
        assertEquals(new DateRange(LocalDate.of(2026, 12, 24), LocalDate.of(2026, 12, 24)), rangeCaptor.getValue());
        assertTrue(answer.text().contains("****0001"));
        assertFalse(answer.text().contains("0412 000 001"));
        assertFalse(answer.text().contains("0412000001"));
        assertTrue(answer.text().contains("已脱敏显示"));
        assertEquals("RECENT_BUYERS", answer.slots().get("customer_mode"));
        assertEquals("true", answer.slots().get("customer_projection_only"));
        assertEquals("YESTERDAY", answer.slots().get("customer_period_kind"));
        assertEquals("PHONE_LAST4", answer.slots().get("customer_fields"));
    }

    private static CustomerProfile profile(String name, Map<CustomerField, Object> extra) {
        return new CustomerProfile(1L, name, Map.copyOf(profileValues(name, extra)));
    }

    private static EnumMap<CustomerField, Object> profileValues(String name, Map<CustomerField, Object> extra) {
        EnumMap<CustomerField, Object> values = new EnumMap<>(CustomerField.class);
        values.put(CustomerField.NAME, name);
        values.putAll(extra);
        return values;
    }
}
