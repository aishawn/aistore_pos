package com.orithos.modules.ai.customer;

import com.orithos.modules.ai.customer.CustomerDirectoryQuestion.Mode;
import com.orithos.modules.ai.customer.CustomerDirectoryQuestion.PeriodKind;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CustomerDirectoryQuestionParserTest {

    @Test
    void parsesRecentBuyerContactRequests() {
        for (String question : new String[]{
                "列出最近购买的客户手机号和邮箱",
                "列出最近购买客户的手机号和邮箱",
                "最近购买过商品的顾客电话和邮箱",
                "列出最近购买客户的手机号、邮箱",
        }) {
            CustomerDirectoryQuestion parsed = parse(question);
            assertEquals(Mode.RECENT_BUYERS, parsed.mode(), question);
            assertEquals(EnumSet.of(CustomerField.PHONE, CustomerField.EMAIL), parsed.fields(), question);
            assertNull(parsed.period(), question);
            assertFalse(parsed.countOnly(), question);
        }

        CustomerDirectoryQuestion explicit = parse("最近30天购买过商品的客户电话和邮箱");
        assertEquals(Mode.RECENT_BUYERS, explicit.mode());
        assertEquals(PeriodKind.LAST_DAYS, explicit.period().kind());
        assertEquals(30, explicit.period().amount());
    }

    @Test
    void parsesTopBuyerContactRequestsAndPeriods() {
        CustomerDirectoryQuestion recentTop = parse("最近购买最多的用户的手机号");
        assertEquals(Mode.TOP_BUYERS, recentTop.mode());
        assertEquals(EnumSet.of(CustomerField.PHONE), recentTop.fields());
        assertFalse(recentTop.rankBySpend());
        assertEquals(PeriodKind.LAST_DAYS, recentTop.period().kind());
        assertEquals(30, recentTop.period().amount());
        assertEquals(10, recentTop.limit());

        CustomerDirectoryQuestion lastMonth = parse("上个月消费最高的前5位客户");
        assertEquals(Mode.TOP_BUYERS, lastMonth.mode());
        assertTrue(lastMonth.rankBySpend());
        assertEquals(PeriodKind.LAST_MONTH, lastMonth.period().kind());
        assertEquals(5, lastMonth.limit());

        CustomerDirectoryQuestion english = parse("top 10 customers by spend this month");
        assertEquals(Mode.TOP_BUYERS, english.mode());
        assertTrue(english.rankBySpend());
        assertEquals(10, english.limit());
        assertEquals(PeriodKind.THIS_MONTH, english.period().kind());

        CustomerDirectoryQuestion who = parse("Who bought the most? Give me their phone number.");
        assertEquals(Mode.TOP_BUYERS, who.mode());
        assertFalse(who.rankBySpend());
        assertEquals(EnumSet.of(CustomerField.PHONE), who.fields());
        assertNull(who.period());

        CustomerDirectoryQuestion allTime = parse("哪些客户买得最多？");
        assertEquals(Mode.TOP_BUYERS, allTime.mode());
        assertNull(allTime.period());

        CustomerDirectoryQuestion top20 = parse("最近30天购买次数最多的前20名会员的电话");
        assertEquals(Mode.TOP_BUYERS, top20.mode());
        assertEquals(20, top20.limit());
        assertEquals(PeriodKind.LAST_DAYS, top20.period().kind());
        assertEquals(30, top20.period().amount());
    }

    @Test
    void parsesPresenceAndMissingContactFilters() {
        CustomerDirectoryQuestion hasEmail = parse("哪些客户有邮箱？");
        assertEquals(Mode.ALL, hasEmail.mode());
        assertEquals(EnumSet.of(CustomerField.EMAIL), hasEmail.fields());
        assertEquals(EnumSet.of(CustomerField.EMAIL), hasEmail.presentFields());
        assertTrue(hasEmail.absentFields().isEmpty());

        CustomerDirectoryQuestion noPhone = parse("哪些客户没有手机号？");
        assertEquals(Mode.ALL, noPhone.mode());
        assertEquals(EnumSet.of(CustomerField.PHONE), noPhone.fields());
        assertEquals(EnumSet.of(CustomerField.PHONE), noPhone.absentFields());
        assertTrue(noPhone.presentFields().isEmpty());

        CustomerDirectoryQuestion contact = parse("有哪些客户有联系方式？");
        assertTrue(contact.anyContactPresent());
        assertTrue(contact.fields().containsAll(CustomerField.CONTACT_FIELDS));

        CustomerDirectoryQuestion english = parse("customers without email");
        assertEquals(EnumSet.of(CustomerField.EMAIL), english.absentFields());
    }

    @Test
    void parsesCountQuestionsWithAndWithoutFieldFilters() {
        CustomerDirectoryQuestion total = parse("总共有多少客户？");
        assertTrue(total.countOnly());
        assertTrue(total.fields().isEmpty());
        for (String question : new String[]{"客户总数是多少？", "客户有多少个？", "What is the total customer count?",
                "Total number of customers"}) {
            CustomerDirectoryQuestion wording = parse(question);
            assertTrue(wording.countOnly(), question);
            assertTrue(wording.fields().isEmpty(), question);
        }

        CustomerDirectoryQuestion emailCount = parse("有多少客户有邮箱？");
        assertTrue(emailCount.countOnly());
        assertEquals(EnumSet.of(CustomerField.EMAIL), emailCount.presentFields());

        CustomerDirectoryQuestion english = parse("How many customers do we have with email?");
        assertTrue(english.countOnly());
        assertEquals(EnumSet.of(CustomerField.EMAIL), english.presentFields());
    }

    @Test
    void parsesSpecificCustomerFieldsWithoutRequiringTheWordCustomer() {
        CustomerDirectoryQuestion zh = parse("张三的手机号和地址是多少？");
        assertEquals(Mode.SPECIFIC, zh.mode());
        assertEquals("张三", zh.search());
        assertEquals(EnumSet.of(CustomerField.PHONE, CustomerField.ADDRESS), zh.fields());

        CustomerDirectoryQuestion mixed = parse("帮我查一下客户 Alex 的邮箱");
        assertEquals(Mode.SPECIFIC, mixed.mode());
        assertEquals("Alex", mixed.search());
        assertEquals(EnumSet.of(CustomerField.EMAIL), mixed.fields());

        CustomerDirectoryQuestion english = parse("What is Alex's phone number?");
        assertEquals(Mode.SPECIFIC, english.mode());
        assertEquals("Alex", english.search());
        assertEquals(EnumSet.of(CustomerField.PHONE), english.fields());

        CustomerDirectoryQuestion profile = parse("查询张三的完整资料");
        assertEquals(Mode.SPECIFIC, profile.mode());
        assertEquals("张三", profile.search());
        assertTrue(profile.fullProfile());
    }

    @Test
    void broaderProfileFieldsAreRecognised() {
        CustomerDirectoryQuestion parsed = parse("列出所有客户的生日、会员等级、积分、欠款和公司");
        assertEquals(Mode.ALL, parsed.mode());
        assertTrue(parsed.fields().contains(CustomerField.BIRTHDAY));
        assertTrue(parsed.fields().contains(CustomerField.CUSTOMER_GROUP));
        assertTrue(parsed.fields().contains(CustomerField.LOYALTY_POINTS));
        assertTrue(parsed.fields().contains(CustomerField.CURRENT_OWING));
        assertTrue(parsed.fields().contains(CustomerField.COMPANY));

        CustomerDirectoryQuestion summary = parse("张三的购买次数、总消费和最近购买时间");
        assertEquals(Mode.SPECIFIC, summary.mode());
        assertTrue(summary.fields().contains(CustomerField.ORDER_COUNT));
        assertTrue(summary.fields().contains(CustomerField.TOTAL_SPENT));
        assertTrue(summary.fields().contains(CustomerField.LAST_PURCHASE));
    }

    @Test
    void productAndStoreQuestionsStayOutsideTheCustomerDirectory() {
        for (String question : new String[]{
                "用户购买最多的商品是哪个？",
                "客户买得最多的商品是什么？",
                "What is the store phone number?",
                "公司地址是什么？",
                "查询客户",
                "Show me our customers",
                "今天卖了多少？",
                "哪些客户喜欢我们的啤酒？",
        }) {
            assertTrue(CustomerDirectoryQuestionParser.parse(question).isEmpty(), question);
        }
    }

    @Test
    void fullProfileAndDefaultLimitsAreBounded() {
        CustomerDirectoryQuestion profile = parse("所有客户信息");
        assertTrue(profile.fullProfile());
        assertEquals(10, profile.limit());

        CustomerDirectoryQuestion many = parse("列出所有客户的手机号");
        assertEquals(Mode.ALL, many.mode());
        assertEquals(50, many.limit());
        assertEquals(EnumSet.of(CustomerField.PHONE), many.fields());
    }

    @Test
    void englishRecentPurchasingAndArticleCandidatesAreRecognised() {
        CustomerDirectoryQuestion english = parse(
                "List the phone numbers and emails of recently purchasing customers");
        assertEquals(Mode.RECENT_BUYERS, english.mode());
        assertEquals(EnumSet.of(CustomerField.PHONE, CustomerField.EMAIL), english.fields());
        assertNull(english.search());
    }

    @Test
    void fieldOnlyFollowUpsListCustomersInsteadOfSearchingForTheFieldName() {
        for (String question : new String[]{"只要邮箱", "只看手机号", "仅显示邮箱", "only emails"}) {
            CustomerDirectoryQuestion parsed = parse(question);
            assertEquals(Mode.ALL, parsed.mode(), question);
            assertNull(parsed.search(), question);
        }
        assertEquals(EnumSet.of(CustomerField.EMAIL), parse("只要邮箱").fields());
        assertEquals(EnumSet.of(CustomerField.PHONE), parse("只看手机号").fields());
    }

    @Test
    void nameBeforeACommaIsCleanedToTheCustomerName() {
        CustomerDirectoryQuestion parsed = parse("搜索客户张三，显示他的手机号和邮箱");
        assertEquals(Mode.SPECIFIC, parsed.mode());
        assertEquals("张三", parsed.search());
        assertEquals(EnumSet.of(CustomerField.PHONE, CustomerField.EMAIL), parsed.fields());

        CustomerDirectoryQuestion english = parse("Search for customer Alice, show her phone number and email");
        assertEquals(Mode.SPECIFIC, english.mode());
        assertEquals("Alice", english.search());
    }

    @Test
    void completedPurchaseCustomersWithPeriodAndPhoneProjectionAreParsed() {
        CustomerDirectoryQuestion parsed = parse("把昨天成交客户的手机号后四位列出来");
        assertEquals(Mode.RECENT_BUYERS, parsed.mode());
        assertNull(parsed.search());
        assertEquals(PeriodKind.YESTERDAY, parsed.period().kind());
        assertEquals(EnumSet.of(CustomerField.PHONE_LAST4), parsed.fields());
        assertTrue(parsed.projectionOnly());
        assertFalse(parsed.countOnly());

        CustomerDirectoryQuestion bare = parse("手机号后四位");
        assertEquals(EnumSet.of(CustomerField.PHONE_LAST4), bare.fields());
        assertTrue(bare.projectionOnly());
        assertTrue(CustomerDirectoryQuestionParser.isBareProjection("手机号后四位"));
        assertTrue(CustomerDirectoryQuestionParser.isBareProjection("只要手机号"));
        assertTrue(CustomerDirectoryQuestionParser.isBareProjection("那手机号后四位呢"));
        assertFalse(CustomerDirectoryQuestionParser.isBareProjection("把昨天成交客户的手机号后四位列出来"));
        assertFalse(CustomerDirectoryQuestionParser.isBareProjection("昨天购买客户的手机号"));
    }

    @Test
    void querySlotsRoundTripAndRejectMalformedState() {
        CustomerDirectoryQuestion parsed = parse("上个月消费最高的前5位客户的手机号");
        CustomerDirectoryQuestion restored = CustomerDirectoryQuestion.fromSlots(parsed.toSlots()).orElseThrow();
        assertEquals(parsed, restored);
        assertEquals(Mode.TOP_BUYERS, restored.mode());
        assertTrue(restored.rankBySpend());
        assertEquals(5, restored.limit());
        assertEquals(PeriodKind.LAST_MONTH, restored.period().kind());
        assertEquals(EnumSet.of(CustomerField.PHONE), restored.fields());

        java.util.Map<String, String> malformed = new java.util.HashMap<>(parsed.toSlots());
        malformed.put("customer_mode", "RAW_SQL");
        assertTrue(CustomerDirectoryQuestion.fromSlots(malformed).isEmpty());
    }

    private static CustomerDirectoryQuestion parse(String question) {
        Optional<CustomerDirectoryQuestion> parsed = CustomerDirectoryQuestionParser.parse(question);
        assertTrue(parsed.isPresent(), question);
        CustomerDirectoryQuestion value = parsed.get();
        assertNotNull(value.fields());
        return value;
    }
}
