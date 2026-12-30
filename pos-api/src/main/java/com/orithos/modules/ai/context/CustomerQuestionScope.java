package com.orithos.modules.ai.context;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Recognises questions whose subject is the customer rather than the product.
 *
 * <p>Some of these questions are not answerable from the current POS ledger:
 * a sale can be anonymous, so units sold/tickets are not unique customer
 * counts and completed sales cannot establish a customer's feelings or
 * loyalty.  Treating them as product rankings produced confident but wrong
 * answers.  Keep recognition here, independent of the language model, so the
 * assistant can explain the limitation deterministically.</p>
 *
 * <p>Contact-detail requests are a separate boundary: chat must not list or
 * search a customer's phone number, email or address even when the customer
 * analysis itself becomes available later.  Detect the requested field and the
 * customer/buyer subject together, not just one hard-coded noun.  In particular
 * “用户”, “会员”, “消费者”, “买得最多的人” and mixed Chinese/English wording
 * refer to the same subject as “客户”.  The generic customer-analytics pattern
 * deliberately does not include every occurrence of “用户”: “用户购买最多的
 * 商品” is a product question and must remain eligible for product reports.</p>
 */
public final class CustomerQuestionScope {

    public enum Kind { BUYER_HEADCOUNT, CUSTOMER_ANALYTICS, CONTACT_DETAILS }

    private static final Pattern CHINESE_CUSTOMER = Pattern.compile(
            "客户|顾客|买家|客人|会员|熟客|常客|回头客|老客户|老客|新客户|新客");
    /**
     * Phrases where the buyer is the requested subject (“购买最多的用户”).
     * Keep this ordered phrase distinct from the generic noun list so that
     * “用户购买最多的商品” still routes to a product report.
     */
    private static final Pattern CHINESE_BUYER_SUBJECT = Pattern.compile(
            "(?:购买|消费|花钱|买得?)(?:次数|金额)?(?:最多|最高)"
                    + "的?(?:人|用户|消费者|购买者|购买人|买主)");
    private static final Pattern CHINESE_ANALYTICS = Pattern.compile(
            "买|购|消费|花钱|光顾|喜欢|偏好|最爱|忠诚|复购|回购|常来|最常|排行|排名|最多|最高|多少|哪些|哪个|谁");
    private static final Pattern CHINESE_HEADCOUNT = Pattern.compile(
            "(?:多少|几)\\s*(?:个|位|名)?\\s*(?:人|顾客|客户|买家|客人|会员)"
                    + "|(?:最多|多数)\\s*(?:人|顾客|客户|买家)"
                    + "|(?:人|顾客|客户|买家)数(?:最多|最高)?");
    private static final Pattern CHINESE_PEOPLE_BUY = Pattern.compile(
            "买|购|消费|光顾|购物|下单");
    private static final Pattern CHINESE_WHO_BUYS = Pattern.compile(
            "(?:谁|哪位|哪个(?:客户|顾客|用户|会员|买家|客人)|哪些(?:人|客户|顾客|用户|会员|买家|客人))"
                    + ".{0,12}(?:买过|买了|购买|会买|喜欢买|最爱|买得?最多|消费(?:最多|最高)|花钱最多|最常(?:来|买))");

    private static final Pattern ENGLISH_CUSTOMER = Pattern.compile(
            "\\b(?:customers?|clients?|buyers?|shoppers?|members?|regulars?|patrons?)\\b",
            Pattern.CASE_INSENSITIVE);
    /**
     * “Users/consumers” is only a customer-analytics subject when it is the
     * question's subject (“which users spent the most”, “users who bought…”).
     * It must not turn “which products do users buy the most” into a customer
     * question merely because both words occur.
     */
    private static final Pattern ENGLISH_BUYER_SUBJECT = Pattern.compile(
            "(?:^|\\b(?:which|who|top|best)\\s+)(?:users?|consumers?)\\b"
                    + "|\\b(?:users?|consumers?)\\s+who\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern ENGLISH_ANALYTICS = Pattern.compile(
            "\\b(?:which|who|what|how\\s+many|number\\s+of|top|best|most|highest|ranking|rank|"
                    + "analy[sz]e|loyal(?:ty)?|frequent|repeat(?:ed)?|favorite|favourite|prefer(?:s|red)?|"
                    + "likes?|loves?|bought|buys?|buying|purchases?|purchased|spend(?:s|ing)?|spent|"
                    + "shop(?:s|ping)?|visits?|visited|value)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern ENGLISH_HEADCOUNT = Pattern.compile(
            "\\b(?:how\\s+many|number\\s+of)\\s+(?:people|persons|shoppers?|customers?|clients?|buyers?|patrons?|users?|members?|consumers?)"
                    + "|\\bmost\\s+(?:people|shoppers?|customers?|buyers?|users?)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern ENGLISH_PEOPLE_BUY = Pattern.compile(
            "\\b(?:buy|buys|bought|buying|purchase(?:s|d|ing)?|spend(?:s|ing)?|spent|"
                    + "shop(?:s|ping)?|visited|visits?)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern ENGLISH_WHO_BUYS = Pattern.compile(
            "\\bwho(?:m|se)?\\b.{0,24}\\b(?:bought|buys?|buying|purchased?|purchases?|purchasing|"
                    + "spends?|spending|spent|shops?|shopping|visited|visits?)\\b",
            Pattern.CASE_INSENSITIVE);
    /** Plain master-data counts are not sales-to-customer linkage analytics. */
    private static final Pattern TOTAL_CUSTOMER_COUNT = Pattern.compile(
            "(?is)^\\s*(?:总共有|一共有|店里总共有)?\\s*多少(?:个|位)?(?:客户|顾客|会员)(?:呢|啊)?[?？!！。]*\\s*$"
                    + "|^\\s*how\\s+many\\s+(?:customers?|clients?)\\s+(?:do\\s+we\\s+have|are\\s+there|in\\s+total|altogether)"
                    + "[?？!！.。]*\\s*$"
                    + "|^\\s*(?:请问|现在|目前|本店|店里|我们|你们)?\\s*(?:客户|顾客|会员|买家|用户)(?:的)?(?:总数|数量|总数量)(?:是多少|有多少|呢)?[?？!！.。]*\\s*$"
                    + "|^\\s*(?:客户|顾客|会员|买家|用户)(?:总共有|一共有|共有|合计有|总计有|有)?(?:多少|几)(?:个|位|名)?[?？!！.。]*\\s*$"
                    + "|^\\s*(?:what(?:'s|\\s+is)|tell\\s+me)\\s+(?:the\\s+)?(?:total\\s+)?(?:customer|client|member)\\s+(?:count|number|total)(?:\\s+is)?[?？!！.。]*\\s*$"
                    + "|^\\s*(?:the\\s+)?total\\s+(?:number\\s+of\\s+)?(?:customers?|clients?|members?)[?？!！.。]*\\s*$");
    /**
     * Who the question is about.  This is intentionally wider than the
     * analytics-subject pattern: for a contact-detail request, the field is the
     * clear intent and the customer wording can be any common synonym.
     */
    private static final Pattern CUSTOMER_REFERENCE = Pattern.compile(
            "客户|顾客|买家|客人|会员|用户|消费者|购买者|购买人|买主|熟客|常客|回头客|老客户|老客|新客户|新客"
                    + "|\\b(?:customers?|clients?|buyers?|shoppers?|members?|regulars?|patrons?|users?|consumers?|purchasers?|spenders?)\\b",
            Pattern.CASE_INSENSITIVE);
    /**
     * Contact fields are recognised independently of language.  The same
     * question may use an English customer noun with “手机号”, or a Chinese
     * customer noun with “phone number”; coupling the two sides by language was
     * the reason mixed-language requests bypassed the old guard.
     */
    private static final Pattern CONTACT_FIELD = Pattern.compile(
            "手机(?:号码|号)?|电话(?:号码|号)?|联系电话|联系方式|电子邮箱|邮箱(?:地址)?|邮件地址|微信号?|"
                    + "\\b(?:phone|mobile|telephone|cell|whatsapp)(?:\\s+(?:number|numbers|no))?\\b|"
                    + "\\b(?:e-?mail|email)(?:\\s+address(?:es)?)?\\b|"
                    + "\\baddress(?:es)?\\b|\\bcontact\\s+(?:details?|info(?:rmation)?)\\b",
            Pattern.CASE_INSENSITIVE);
    /**
     * A product-recommendation request ("recommend a wine for a customer who
     * likes ...") mentions a customer only as the recipient, not as an
     * analytics subject. Leave it to the sommelier/recommendation flow.
     */
    private static final Pattern PRODUCT_RECOMMENDATION_REQUEST = Pattern.compile(
            "(?is)推荐|recommend(?:ation)?|suggest(?:ion)?|sommelier|帮我挑|挑一[瓶款支]|"
                    + "选一[瓶款支]|搭配|配餐|佐餐|\\b(?:pairing|food\\s+pairing)\\b");

    private CustomerQuestionScope() {}

    /**
     * A contact-detail request needs both a contact field and a customer/buyer
     * subject.  This broader check is shared by the pre-classifier guard and the
     * refusal text so they can never disagree about the same sentence.
     */
    public static boolean isContactDetailsRequest(String question) {
        if (question == null || question.isBlank()) {
            return false;
        }
        if (!CONTACT_FIELD.matcher(question).find()) {
            return false;
        }
        return CUSTOMER_REFERENCE.matcher(question).find()
                || CHINESE_BUYER_SUBJECT.matcher(question).find()
                || CHINESE_WHO_BUYS.matcher(question).find()
                || ENGLISH_WHO_BUYS.matcher(question).find();
    }

    /** Null means the question is not a linked-customer analytics question. */
    public static Kind classify(String question) {
        if (question == null || question.isBlank()) {
            return null;
        }
        // Check the requested field before analytics: a ranking of customers
        // plus a phone-number request is still a contact-detail request.
        if (isContactDetailsRequest(question)) {
            return Kind.CONTACT_DETAILS;
        }
        if (PRODUCT_RECOMMENDATION_REQUEST.matcher(question).find()) {
            return null;
        }
        if (TOTAL_CUSTOMER_COUNT.matcher(question.trim()).matches()) {
            return null;
        }
        if (CHINESE_HEADCOUNT.matcher(question).find() && CHINESE_PEOPLE_BUY.matcher(question).find()) {
            return Kind.BUYER_HEADCOUNT;
        }
        if (CHINESE_BUYER_SUBJECT.matcher(question).find()) {
            return Kind.CUSTOMER_ANALYTICS;
        }
        if (CHINESE_CUSTOMER.matcher(question).find() && CHINESE_ANALYTICS.matcher(question).find()) {
            return Kind.CUSTOMER_ANALYTICS;
        }
        if (CHINESE_WHO_BUYS.matcher(question).find()) {
            return Kind.CUSTOMER_ANALYTICS;
        }
        if (ENGLISH_HEADCOUNT.matcher(question).find() && ENGLISH_PEOPLE_BUY.matcher(question).find()) {
            return Kind.BUYER_HEADCOUNT;
        }
        if (ENGLISH_BUYER_SUBJECT.matcher(question).find()) {
            return Kind.CUSTOMER_ANALYTICS;
        }
        String lower = question.toLowerCase(Locale.ROOT);
        if (ENGLISH_CUSTOMER.matcher(lower).find() && ENGLISH_ANALYTICS.matcher(lower).find()) {
            return Kind.CUSTOMER_ANALYTICS;
        }
        if (ENGLISH_WHO_BUYS.matcher(lower).find()) {
            return Kind.CUSTOMER_ANALYTICS;
        }
        return null;
    }
}
