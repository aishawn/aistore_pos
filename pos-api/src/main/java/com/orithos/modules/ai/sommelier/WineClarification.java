package com.orithos.modules.ai.sommelier;

/**
 * A question the assistant must not answer with a recommendation.
 *
 * <p>When extraction cannot tell what the customer means (for example "白酒",
 * which is baijiu in Chinese but is also used loosely for white wine), the chat
 * reply asks one clarifying question instead of silently picking a type. The
 * customer's reply is a fresh question, so no session state is required.
 */
public record WineClarification(String code, String questionZh, String questionEn) {

    /** "白酒" with no wine context: baijiu or white wine? */
    public static WineClarification baijiuOrWhiteWine() {
        return new WineClarification(
                "BAIJIU_OR_WHITE_WINE",
                "想确认一下：你说的是白葡萄酒（white wine），还是白酒（baijiu/烈酒）？"
                        + "如果是白葡萄酒，回我\"白葡萄酒\"，比如长相思、霞多丽；如果是烈酒，本店的品鉴推荐只做葡萄酒。",
                "Just to check: do you mean white wine, or baijiu (a Chinese spirit)? "
                        + "Reply \"white wine\" for Chardonnay/Sauvignon Blanc; the sommelier only recommends wine.");
    }

    /** A spirit was named: the sommelier cannot recommend it. */
    public static WineClarification spiritsNotSupported() {
        return new WineClarification(
                "SPIRITS_NOT_SUPPORTED",
                "品鉴推荐只覆盖葡萄酒，烈酒（白酒/威士忌/伏特加等）请用商品搜索或普通酒类推荐。",
                "The sommelier only covers wine. For spirits (baijiu, whisky, vodka) use product search or the "
                        + "general drinks recommendation.");
    }

    public String text(boolean chinese) {
        return chinese ? questionZh : questionEn;
    }
}
