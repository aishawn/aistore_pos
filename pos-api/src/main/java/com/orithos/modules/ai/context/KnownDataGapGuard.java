package com.orithos.modules.ai.context;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Explicit boundaries for data that exists as fields but is not a complete,
 * auditable ledger. Refusing these questions is more accurate than summing
 * incomplete rows or turning them into a customer receivable/points balance.
 */
public final class KnownDataGapGuard {
    public enum Kind { GIFT_CARD, PROMOTION, LOYALTY_POINTS }

    private static final Pattern GIFT_CARD = Pattern.compile(
            "(?is).*(?:礼品卡|gift\\s*cards?|giftcards?).*(?:余额|金额|多少|几张|多少张|卖出|售出|销售|未使用|未核销|充值|核销|总额|负债|balance|how\\s+many|sold|redeem|liabilit|outstanding).*"
                    + "|.*(?:余额|金额|多少|几张|多少张|卖出|售出|销售|未使用|未核销|充值|核销|总额|how\\s+many|sold|redeem).*(?:礼品卡|gift\\s*cards?|giftcards?).*"
    );
    private static final Pattern PROMOTION = Pattern.compile(
            "(?is).*(?:促销|优惠活动|优惠券|promotion|campaign|coupon).*(?:销售|营业额|收入|利润|效果|转化|带来|贡献|归因|排行|排名|最好|最多|正在生效|生效|有哪些|roi|performance|attribution|revenue|sales|uplift|active).*"
                    + "|.*(?:销售|营业额|收入|利润|效果|转化|带来|贡献|归因|排行|排名|最好|最多|正在生效|有哪些|roi|performance|attribution|revenue|sales|uplift).*(?:促销|优惠活动|优惠券|promotion|campaign|coupon).*"
    );
    private static final Pattern LOYALTY_POINTS = Pattern.compile(
            "(?is).*(?:积分|loyalty\\s+points?|reward\\s+points?|points\\s+balance).*(?:多少|总额|合计|总数|余额|排行|排名|最多|总共|total|balance|how\\s+many|sum).*"
                    + "|.*(?:多少|总额|合计|总数|余额|排行|排名|最多|总共|total|balance|how\\s+many|sum).*(?:积分|loyalty\\s+points?|reward\\s+points?|points\\s+balance).*"
    );

    private KnownDataGapGuard() {}

    public static Kind classify(String question) {
        if (question == null || question.isBlank()) return null;
        if (GIFT_CARD.matcher(question).matches()) return Kind.GIFT_CARD;
        if (LOYALTY_POINTS.matcher(question).matches()) return Kind.LOYALTY_POINTS;
        if (PROMOTION.matcher(question).matches()) return Kind.PROMOTION;
        return null;
    }

    public static String fastPathId(Kind kind) {
        return switch (kind) {
            case GIFT_CARD -> "unavailable_gift_card_ledger";
            case PROMOTION -> "unavailable_promotion_attribution";
            case LOYALTY_POINTS -> "unavailable_loyalty_points";
        };
    }

    public static String message(Kind kind, boolean chinese) {
        return switch (kind) {
            case GIFT_CARD -> chinese
                    ? "礼品卡余额、销售额或核销汇总目前不能作为可信财务事实回答：礼品卡结账与核销还没有形成完整闭环，部分记录不会更新余额。可到 Gift Cards 查看单张已记录余额，但不要把它当作未核销负债或销售收入。"
                    : "Gift-card balance, sales or redemption totals are not reliable financial facts yet: checkout/redemption is not a complete ledger and some movements do not update the balance. You can inspect a recorded card balance in Gift Cards, but do not treat it as an outstanding liability or sales revenue.";
            case PROMOTION -> chinese
                    ? "无法可靠判断哪个促销带来销售或哪些促销正在生效：销售行没有稳定的促销编号，促销配置与结账实际使用的 Shopfront 促销快照也不是同一口径。可以查退款/折扣净变动，但不能归因到某个促销。"
                    : "I cannot reliably attribute sales to a promotion or confirm which promotions are active: sale lines have no stable promotion id, and configured promotions differ from the Shopfront snapshots used at checkout. I can report net refund/discount movements, but not attribute them to a specific promotion.";
            case LOYALTY_POINTS -> chinese
                    ? "目前没有可审计的积分总账，结账也没有完整写入积分变动，因此不能可靠回答积分余额、总额或排行。请查看具名客户资料里已记录的积分并核对来源；我不会把积分字段合计当作积分负债。"
                    : "There is no auditable loyalty-points ledger and checkout does not record the full points movement, so I cannot reliably answer points balance, totals or rankings. Check the recorded points on a named customer profile and verify their source; I will not treat summed points as a liability.";
        };
    }
}
