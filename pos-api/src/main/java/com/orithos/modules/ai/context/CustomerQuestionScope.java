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
 */
public final class CustomerQuestionScope {

    public enum Kind { BUYER_HEADCOUNT, CUSTOMER_ANALYTICS }

    private static final Pattern CHINESE_CUSTOMER = Pattern.compile(
            "客户|顾客|买家|客人|会员|熟客|常客|回头客|老客户|老客|新客户|新客");
    private static final Pattern CHINESE_ANALYTICS = Pattern.compile(
            "买|购|消费|花钱|光顾|喜欢|偏好|最爱|忠诚|复购|回购|常来|最常|排行|排名|最多|最高|多少|哪些|哪个|谁");
    private static final Pattern CHINESE_HEADCOUNT = Pattern.compile(
            "(?:多少|几)\\s*(?:个|位|名)?\\s*(?:人|顾客|客户|买家|客人|会员)"
                    + "|(?:最多|多数)\\s*(?:人|顾客|客户|买家)"
                    + "|(?:人|顾客|客户|买家)数(?:最多|最高)?");
    private static final Pattern CHINESE_PEOPLE_BUY = Pattern.compile(
            "买|购|消费|光顾|购物|下单");
    private static final Pattern CHINESE_WHO_BUYS = Pattern.compile(
            "(?:谁|哪位|哪个客户|哪个顾客|哪些人).{0,10}(?:买过|买了|购买|会买|喜欢买|最爱)");

    private static final Pattern ENGLISH_CUSTOMER = Pattern.compile(
            "\\b(?:customers?|clients?|buyers?|shoppers?|members?|regulars?|patrons?)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern ENGLISH_ANALYTICS = Pattern.compile(
            "\\b(?:which|who|what|how\\s+many|number\\s+of|top|best|most|highest|ranking|rank|"
                    + "analy[sz]e|loyal(?:ty)?|frequent|repeat(?:ed)?|favorite|favourite|prefer(?:s|red)?|"
                    + "likes?|loves?|bought|buys?|buying|purchases?|purchased|spend(?:s|ing)?|spent|"
                    + "shop(?:s|ping)?|visits?|visited|value)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern ENGLISH_HEADCOUNT = Pattern.compile(
            "\\b(?:how\\s+many|number\\s+of)\\s+(?:people|persons|shoppers?|customers?|clients?|buyers?|patrons?)"
                    + "|\\bmost\\s+(?:people|shoppers?|customers?|buyers?)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern ENGLISH_PEOPLE_BUY = Pattern.compile(
            "\\b(?:buy|buys|bought|buying|purchase(?:s|d|ing)?|spend(?:s|ing)?|spent|"
                    + "shop(?:s|ping)?|visited|visits?)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern ENGLISH_WHO_BUYS = Pattern.compile(
            "\\bwho\\b.{0,24}\\b(?:bought|buys?|purchased?|purchases?|shops?)\\b",
            Pattern.CASE_INSENSITIVE);
    /** Plain master-data counts are not sales-to-customer linkage analytics. */
    private static final Pattern TOTAL_CUSTOMER_COUNT = Pattern.compile(
            "(?is)^\\s*(?:总共有|一共有|店里总共有)?\\s*多少(?:个|位)?(?:客户|顾客|会员)(?:呢|啊)?[?？!！。]*\\s*$"
                    + "|^\\s*how\\s+many\\s+(?:customers?|clients?)\\s+(?:do\\s+we\\s+have|are\\s+there|in\\s+total|altogether)"
                    + "[?？!！.。]*\\s*$");
    private static final Pattern CONTACT_DETAILS = Pattern.compile(
            "(?is).*(?:(?:顾客|客户).{0,16}(?:电话|手机|地址|邮箱|联系方式)"
                    + "|(?:电话|手机|地址|邮箱|联系方式).{0,16}(?:顾客|客户)"
                    + "|\\b(?:customer|customers)\\b.{0,30}\\b(?:phone|mobile|address|email|contact details)\\b"
                    + "|\\b(?:phone|mobile|address|email|contact details)\\b.{0,30}\\b(?:customer|customers)\\b).*");

    private CustomerQuestionScope() {}

    /** Null means the question is not a linked-customer analytics question. */
    public static Kind classify(String question) {
        if (question == null || question.isBlank() || TOTAL_CUSTOMER_COUNT.matcher(question.trim()).matches()
                || CONTACT_DETAILS.matcher(question).matches()) {
            return null;
        }
        if (CHINESE_HEADCOUNT.matcher(question).find() && CHINESE_PEOPLE_BUY.matcher(question).find()) {
            return Kind.BUYER_HEADCOUNT;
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
