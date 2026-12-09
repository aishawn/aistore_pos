package com.orithos.modules.ai.sommelier;

import com.orithos.modules.ai.AssistantDisplayText;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.ai.sommelier.dto.RecommendCard;
import com.orithos.modules.ai.sommelier.dto.RecommendRequest;
import com.orithos.modules.ai.sommelier.dto.RecommendResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Builds a short in-chat wine recommendation summary so navigate intents can
 * return catalogue-aware text plus a CTA instead of a bare page jump.
 */
@Component
@ConditionalOnProperty(name = "app.ai.enabled", havingValue = "true")
public class SommelierChatBrief {

    /** A varietal prior must not be reported as the customer's stated taste. */
    private static final Pattern EXPLICIT_TASTE = Pattern.compile(
            "\\b(?:dry|sweet|off[- ]dry|not too sweet|less sweet|semi[- ]sweet)\\b|干|甜",
            Pattern.CASE_INSENSITIVE);

    private final SommelierService sommelierService;

    public SommelierChatBrief(SommelierService sommelierService) {
        this.sommelierService = sommelierService;
    }

    public String brief(String question, TenantContext tenant) {
        boolean chinese = isChinese(question);
        if (tenant == null) {
            return unavailableMessage(question);
        }
        try {
            WineSlotExtractor.Interpretation interpretation = WineSlotExtractor.interpret(question);
            if (interpretation.needsClarification()) {
                return interpretation.clarification().text(chinese);
            }
            RecommendRequest request = interpretation.request();
            RecommendResponse response = sommelierService.recommend(request, tenant);
            if (response.emptyReason() != null && !response.emptyReason().isBlank()
                    && (response.recommendations() == null || response.recommendations().isEmpty())) {
                return chinese
                        ? "目前没有符合条件的酒款：" + chineseEmptyReason(request) + "打开品鉴推荐页面调整条件。"
                        : response.emptyReason() + " Tap below to open the wine assistant.";
            }
            if (response.recommendations() == null || response.recommendations().isEmpty()) {
                return chinese
                        ? "当前目录中没有匹配的酒款。可以调整类型或预算，或打开品鉴推荐页面查看。"
                        : "I could not pick wines from this catalogue yet. Tap below to open wine recommendations.";
            }
            StringBuilder sb = new StringBuilder(chinese ? "为你推荐以下有库存的酒款" : "Here are in-stock picks");
            if (request.wineType() != null && !request.wineType().isBlank()) {
                sb.append(chinese ? "（" : " (").append(chinese ? wineTypeLabel(request.wineType()) : request.wineType())
                        .append(chinese ? '）' : ')');
            }
            if (request.budgetMax() != null) {
                sb.append(chinese ? "，预算不超过 A$" : " under A$")
                        .append(AssistantDisplayText.money(request.budgetMax()));
            }
            boolean explicitTaste = EXPLICIT_TASTE.matcher(question).find();
            if (request.dryness() != null && explicitTaste) {
                sb.append(chinese
                        ? (request.dryness() >= 0.7 ? "，口味偏好：少甜/偏干" : "，口味偏好：偏甜")
                        : (request.dryness() >= 0.7 ? ", taste preference: less sweet/drier" : ", taste preference: sweeter"));
            }
            sb.append(chinese ? "：\n" : ":\n");
            int n = Math.min(3, response.recommendations().size());
            boolean inferredStyle = false;
            for (int i = 0; i < n; i++) {
                RecommendCard card = response.recommendations().get(i);
                inferredStyle |= card.inferred();
                String badge = card.badge() == null || card.badge().isBlank()
                        ? (chinese ? "推荐" : "Pick") : chinese ? wineBadgeLabel(card.badge()) : card.badge();
                String name = AssistantDisplayText.productName(card.name());
                sb.append("\n• ").append(badge).append(" — ").append(name);
                BigDecimal price = card.sellPrice() != null ? card.sellPrice() : card.listPrice();
                if (price != null) {
                    sb.append(" — A$").append(AssistantDisplayText.money(price))
                            .append(chinese ? "（澳元，含 GST）" : " (AUD, GST included)");
                    if (card.onPromotion()) {
                        if (card.promotionEndsAt() == null) {
                            sb.append("NO_END_DATE".equals(card.promotionEndDateStatus())
                                    ? (chinese ? "；Shopfront 未列出促销截止日期" : "; no end date listed by Shopfront")
                                    : (chinese ? "；促销截止日期未核实" : "; promotion end date unverified"));
                        } else {
                            sb.append(chinese ? "；促销截止 " : "; offer ends ").append(card.promotionEndsAt());
                        }
                    }
                }
            }
            if (request.dryness() != null && explicitTaste && inferredStyle) {
                sb.append(chinese
                        ? "\n\n部分酒款的干甜度资料为推断值，请查看详情确认。"
                        : "\n\nSome dryness details are inferred; check the bottle details to confirm.");
            }
            sb.append(chinese ? "\n\n打开品鉴推荐页面查看全部酒款。" : "\n\nTap below to open the full wine assistant.");
            return sb.toString();
        } catch (Exception e) {
            return unavailableMessage(question);
        }
    }

    private static String unavailableMessage(String question) {
        return isChinese(question)
                ? "品鉴推荐暂不可用，请打开品鉴页面重试。"
                : "Wine recommendations are unavailable right now. Open Sommelier to retry.";
    }

    private static boolean isChinese(String text) {
        return text != null && text.matches("(?s).*[\\u3400-\\u9fff].*");
    }

    private static String wineTypeLabel(String wineType) {
        return switch (wineType) {
            case "red" -> "红葡萄酒";
            case "white" -> "白葡萄酒";
            case "sparkling" -> "起泡酒";
            case "champagne" -> "香槟";
            case "rose" -> "桃红";
            case "fortified" -> "加强酒";
            default -> wineType;
        };
    }

    /** The matcher's reason is English; keep the Chinese answer in one language. */
    private static String chineseEmptyReason(RecommendRequest request) {
        if (request.abvMax() != null) {
            return "没有符合该酒精度范围的在售酒款，很多商品尚未录入酒精度。";
        }
        return "没有符合该类型和预算的在售酒款，可以放宽价格范围。";
    }

    private static String wineBadgeLabel(String badge) {
        return switch (badge.toLowerCase(Locale.ROOT)) {
            case "great value", "best value", "lowest price" -> "高性价比";
            case "best match", "top pick" -> "优选";
            case "premium", "premium choice", "higher price" -> "升级之选";
            case "similar, cheaper" -> "相似更便宜";
            case "upgrade" -> "升级款";
            case "mid-range" -> "中档";
            default -> "推荐";
        };
    }

    static RecommendRequest fromQuestion(String question) {
        return WineSlotExtractor.extract(question);
    }
}
