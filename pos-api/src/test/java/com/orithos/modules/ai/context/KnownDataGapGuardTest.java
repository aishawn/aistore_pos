package com.orithos.modules.ai.context;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KnownDataGapGuardTest {
    @Test
    void blocksFinancialSummariesThatHaveNoAuditableLedgerAndNamesTheGap() {
        assertEquals(KnownDataGapGuard.Kind.GIFT_CARD,
                KnownDataGapGuard.classify("礼品卡还有多少余额未使用？"));
        assertEquals(KnownDataGapGuard.Kind.GIFT_CARD,
                KnownDataGapGuard.classify("礼品卡一共卖出多少张？"));
        assertEquals(KnownDataGapGuard.Kind.GIFT_CARD,
                KnownDataGapGuard.classify("How many gift cards were sold?"));

        assertEquals(KnownDataGapGuard.Kind.PROMOTION,
                KnownDataGapGuard.classify("哪个促销带来的销售最多？"));
        assertEquals(KnownDataGapGuard.Kind.PROMOTION,
                KnownDataGapGuard.classify("有哪些促销正在生效？"));
        assertEquals(KnownDataGapGuard.Kind.PROMOTION,
                KnownDataGapGuard.classify("Which promotion drove the most revenue?"));

        assertEquals(KnownDataGapGuard.Kind.LOYALTY_POINTS,
                KnownDataGapGuard.classify("会员积分总额是多少？"));
        assertEquals(KnownDataGapGuard.Kind.LOYALTY_POINTS,
                KnownDataGapGuard.classify("客人有多少积分？"));
        assertEquals(KnownDataGapGuard.Kind.LOYALTY_POINTS,
                KnownDataGapGuard.classify("What is the total loyalty points balance?"));

        assertTrue(KnownDataGapGuard.message(KnownDataGapGuard.Kind.GIFT_CARD, true).contains("完整闭环"));
        assertTrue(KnownDataGapGuard.message(KnownDataGapGuard.Kind.PROMOTION, true).contains("没有稳定的促销编号"));
        assertTrue(KnownDataGapGuard.message(KnownDataGapGuard.Kind.LOYALTY_POINTS, true).contains("没有可审计的积分总账"));
    }

    @Test
    void doesNotBlockOrdinaryDiscountRefundOrGenericPromotionHelp() {
        assertNull(KnownDataGapGuard.classify("昨天退款和折扣金额是多少？"));
        assertNull(KnownDataGapGuard.classify("What is a promotion?"));
        assertNull(KnownDataGapGuard.classify("Where do I create a promotion?"));
        assertNull(KnownDataGapGuard.classify("今天营业额多少？"));
    }
}
