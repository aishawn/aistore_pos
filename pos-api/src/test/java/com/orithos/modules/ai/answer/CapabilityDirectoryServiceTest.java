package com.orithos.modules.ai.answer;

import com.orithos.modules.ai.agent.CapabilityRegistry;
import com.orithos.modules.ai.report.TenantContext;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CapabilityDirectoryServiceTest {
    private final CapabilityDirectoryService service =
            new CapabilityDirectoryService(new CapabilityRegistry());
    private static final TenantContext ADMIN = new TenantContext(55L, 99L, 87L, List.of(87L),
            Set.of("ROLE_ADMIN", "perm:ai.report.query", "perm:ai.report.cost", "perm:customers.view"));
    private static final TenantContext REPORT_ONLY = new TenantContext(55L, 99L, 87L, List.of(87L),
            Set.of("perm:ai.report.query"));

    @Test
    void matchesCapabilityAndRoleHelpQuestionsWithoutMatchingOrdinaryQuestions() {
        for (String q : new String[]{"你能回答什么？", "你可以查询哪些数据？", "我的角色能看到哪些功能？",
                "What can you answer?", "What questions can I ask?",
                "可以做什么？", "可以做什么", "能做什么", "你会干什么？", "有什么功能？"}) {
            assertTrue(CapabilityDirectoryService.matches(q), q);
        }
        for (String q : new String[]{"昨天营业额是多少？", "库存健康怎么样？", "你能查库存吗？",
                "今天可以做什么促销活动？", "可以做什么报表？"}) {
            assertFalse(CapabilityDirectoryService.matches(q), q);
        }
    }

    @Test
    void adminDirectoryListsPermissionsAndExplicitUnavailableBoundaries() {
        String answer = service.answer("你能回答哪些问题？", ADMIN);
        assertTrue(answer.contains("销售、利润与支付"));
        assertTrue(answer.contains("商品毛利额排行"));
        assertTrue(answer.contains("客户账面欠款"));
        assertTrue(answer.contains("客户目录与欠款筛选"));
        assertTrue(answer.contains("商品目录数量"));
        assertTrue(answer.contains("门店级销量或净销售额预测"));
        assertTrue(answer.contains("已核验竞品价格"));
        assertTrue(answer.contains("促销效果/生效状态"));
        assertTrue(answer.contains("礼品卡余额或销售"));
        assertTrue(answer.contains("员工销售排行"));
        assertFalse(answer.contains("当前角色没有可用的报表问答权限"));
    }

    @Test
    void restrictedRoleDoesNotSeeCostProfitCustomerOrCompetitorCapabilities() {
        String answer = service.answer("我这个角色能看到哪些功能？", REPORT_ONLY);
        assertTrue(answer.contains("销售额汇总"));
        assertFalse(answer.contains("商品毛利额排行"));
        assertFalse(answer.contains("库存资金占用"));
        assertFalse(answer.contains("客户账面欠款"));
        assertFalse(answer.contains("已核验竞品价格"));
    }

    @Test
    void roleWithNoReportPermissionGetsNoCapabilityList() {
        TenantContext none = new TenantContext(55L, 99L, 87L, List.of(87L), Set.of("some.other.permission"));
        String answer = service.answer("What can you answer?", none);
        assertTrue(answer.contains("no report-query permissions"));
        assertFalse(answer.contains("report_sales:"));
    }
}
