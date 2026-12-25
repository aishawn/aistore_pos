package com.orithos.modules.ai.sommelier;

import com.orithos.modules.ai.AssistantDisplayText;
import com.orithos.modules.ai.AssistantResponseLanguage;
import com.orithos.modules.ai.dto.AssistantCard;
import com.orithos.modules.ai.dto.AssistantCardCta;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.ai.sommelier.dto.RecommendCard;
import com.orithos.modules.ai.sommelier.dto.RecommendRequest;
import com.orithos.modules.ai.sommelier.dto.RecommendResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Builds an in-chat wine recommendation: catalogue-aware text plus a card whose
 * CTA carries the parsed request into the recommendation workspace, so the
 * cashier lands on the same result instead of an empty form.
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

    public record Brief(String answer, AssistantCard card) {}

    /** Text-only compatibility for callers that do not render cards. */
    public String brief(String question, TenantContext tenant) {
        return result(question, tenant).answer();
    }

    public Brief result(String question, TenantContext tenant) {
        boolean chinese = isChinese(question);
        if (tenant == null) {
            String answer = unavailableMessage(question);
            return new Brief(answer, makeCard(question, "unavailable", List.of(), answer, "/recommend?kind=wine", false));
        }
        try {
            WineSlotExtractor.Interpretation interpretation = WineSlotExtractor.interpret(question);
            if (interpretation.needsClarification()) {
                String answer = interpretation.clarification().text(chinese);
                return new Brief(answer, makeCard(question, "empty", List.of(), answer, "/recommend?kind=wine", false));
            }
            RecommendRequest request = interpretation.request();
            RecommendResponse response = sommelierService.recommend(request, tenant);
            if (response.emptyReason() != null && !response.emptyReason().isBlank()
                    && (response.recommendations() == null || response.recommendations().isEmpty())) {
                String answer = chinese
                        ? "目前没有符合条件的酒款：" + chineseEmptyReason(request) + "打开完整结果调整条件。"
                        : response.emptyReason() + " Tap below to open the same filters.";
                return new Brief(answer, makeCard(question, "empty", List.of(), answer,
                        recommendHref(request), false));
            }
            if (response.recommendations() == null || response.recommendations().isEmpty()) {
                String answer = chinese
                        ? "当前目录中没有匹配的酒款。可以调整类型或预算，或打开完整结果查看。"
                        : "I could not pick wines from this catalogue yet. Tap below to open the same filters.";
                return new Brief(answer, makeCard(question, "empty", List.of(), answer,
                        recommendHref(request), false));
            }
            StringBuilder sb = new StringBuilder(chinese ? "为你推荐以下酒款" : "Here are wine picks");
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
            sb.append(chinese ? "（缺货商品已标注）：\n" : "; out-of-stock items are marked:\n");
            int n = Math.min(3, response.recommendations().size());
            boolean inferredStyle = false;
            List<Map<String, Object>> items = new ArrayList<>();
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
                String outOfStock = card.stockQuantity() != null && card.stockQuantity().signum() <= 0
                        ? (chinese ? "（缺货）" : " (out of stock)")
                        : "";
                if (!outOfStock.isEmpty()) sb.append(outOfStock);
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("productId", card.productId());
                item.put("name", name);
                item.put("badge", badge);
                item.put("price", price);
                item.put("stockQuantity", card.stockQuantity());
                item.put("matchPct", card.matchPct());
                item.put("wineType", card.wineType());
                item.put("varietal", card.varietal());
                item.put("label", badge + " — " + name + (price == null ? "" : " — A$" + AssistantDisplayText.money(price))
                        + outOfStock);
                items.add(item);
            }
            if (request.dryness() != null && explicitTaste && inferredStyle) {
                sb.append(chinese
                        ? "\n\n部分酒款的干甜度资料为推断值，请查看详情确认。"
                        : "\n\nSome dryness details are inferred; check the bottle details to confirm.");
            }
            sb.append(chinese ? "\n\n打开完整结果查看全部酒款。" : "\n\nOpen the full result to see every pick with stock and price.");
            return new Brief(sb.toString(), makeCard(question, "ready", items, null, recommendHref(request), false));
        } catch (Exception e) {
            String answer = unavailableMessage(question);
            return new Brief(answer, makeCard(question, "unavailable", List.of(), answer, "/recommend?kind=wine", true));
        }
    }

    private static AssistantCard makeCard(String question, String status, List<Map<String, Object>> items,
                                          String reason, String href, boolean retryable) {
        boolean chinese = isChinese(question);
        String title = chinese ? "品鉴推荐" : "Wine recommendations";
        String ctaLabel = chinese ? "查看完整结果" : "Open the full result";
        String summary = "ready".equals(status)
                ? (chinese ? "本店有库存的推荐酒款。" : "In-stock wines from this store.")
                : reason == null ? "" : reason;
        return new AssistantCard("sommelier", title, summary, items, "catalogue", Instant.now().toString(), reason,
                status, ctaLabel, href, new AssistantCardCta(ctaLabel, href), retryable);
    }

    /**
     * The workspace URL keys match the filters the cashier can see and edit, so
     * the chat answer and the page cannot drift apart.
     */
    static String recommendHref(RecommendRequest request) {
        StringBuilder href = new StringBuilder("/recommend?kind=wine");
        if (request == null) return href.toString();
        if (request.wineType() != null && !request.wineType().isBlank()
                && !"not_sure".equalsIgnoreCase(request.wineType())) {
            href.append("&type=").append(request.wineType().trim().toLowerCase(Locale.ROOT));
        }
        if (request.budgetMin() != null) {
            href.append("&min=").append(request.budgetMin().stripTrailingZeros().toPlainString());
        }
        if (request.budgetMax() != null) {
            href.append("&max=").append(request.budgetMax().stripTrailingZeros().toPlainString());
        }
        String dry = drynessId(request.dryness());
        if (dry != null) href.append("&dry=").append(dry);
        String body = bodyId(request.body());
        if (body != null) href.append("&body=").append(body);
        if (request.food() != null && !request.food().isEmpty()) {
            href.append("&food=").append(String.join(",", request.food()));
        }
        if (request.occasion() != null && !request.occasion().isBlank()) {
            href.append("&occ=").append(request.occasion().trim().toLowerCase(Locale.ROOT));
        }
        return href.toString();
    }

    private static String drynessId(Double dryness) {
        if (dryness == null) return null;
        if (dryness >= 0.85) return "very";
        if (dryness >= 0.7) return "dry";
        if (dryness >= 0.5) return "crisp";
        if (dryness >= 0.4) return "fruit";
        return "sweet";
    }

    private static String bodyId(Double body) {
        if (body == null) return null;
        if (body >= 0.9) return "very";
        if (body >= 0.7) return "full";
        if (body >= 0.5) return "medium";
        return "light";
    }

    private static String unavailableMessage(String question) {
        return isChinese(question)
                ? "品鉴推荐暂不可用，请打开推荐页面重试。"
                : "Wine recommendations are unavailable right now. Open the recommendation page to retry.";
    }

    private static boolean isChinese(String text) {
        return AssistantResponseLanguage.isChinese(text);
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
            case "out of stock" -> "缺货";
            default -> "推荐";
        };
    }

    static RecommendRequest fromQuestion(String question) {
        return WineSlotExtractor.extract(question);
    }
}
