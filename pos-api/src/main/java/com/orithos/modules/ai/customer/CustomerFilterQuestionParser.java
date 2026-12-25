package com.orithos.modules.ai.customer;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Deterministic parser for the common, explicitly bounded customer filters. */
public final class CustomerFilterQuestionParser {

    private static final String COMPARE_ZH = "超过|高于|大于|至少|不低于|不高于|不超过|至多|低于|小于|少于|不足";
    private static final String COMPARE_EN = "over|above|more\\s+than|at\\s+least|at\\s+most|less\\s+than|under|below|no\\s+more\\s+than|no\\s+less\\s+than";
    private static final Pattern OWING_THRESHOLD = Pattern.compile(
            "(?is)(?:欠款|欠账|余额|owed|owing|balance).{0,12}?(?:" + COMPARE_ZH + "|" + COMPARE_EN
                    + ")\\s*(?:A\\$|\\$|aud)?\\s*(\\d+(?:\\.\\d+)?)");
    private static final Pattern POINTS_THRESHOLD = Pattern.compile(
            "(?is)(?:积分(?:余额)?|points?|loyalty\\s+points?).{0,12}?(?:" + COMPARE_ZH + "|" + COMPARE_EN
                    + ")\\s*(\\d+(?:\\.\\d+)?)");
    private static final Pattern THRESHOLD_BEFORE = Pattern.compile(
            "(?is)(?:" + COMPARE_ZH + "|" + COMPARE_EN + ")\\s*(\\d+(?:\\.\\d+)?)\\s*(?:元|块|分|积分|points?)?\\s*(?:的)?\\s*"
                    + "(?:欠款|欠账|余额|积分|points?)");
    private static final Pattern OWING_PRESENCE = Pattern.compile(
            "(?is)(?:(?<![所没])有|存在|还欠|尚欠|欠着).{0,4}(?:欠款|欠账|余额)|"
                    + "(?:欠款|欠账|余额)(?:的)?(?:客户|顾客|用户|会员|买家)");
    private static final Pattern POINTS_PRESENCE = Pattern.compile(
            "(?is)(?:(?<![所没])有|还有|存在).{0,4}(?:积分|积分余额|会员积分)|"
                    + "(?:积分)(?:的)?(?:客户|顾客|用户|会员|买家)");

    private static final Pattern BIRTHDAY = Pattern.compile(
            "(?is)(?:生日|出生日期|birthday|date\\s+of\\s+birth)");
    private static final Pattern NEXT_MONTH = Pattern.compile(
            "(?is)(?:下个月|下月|next\\s+month)");
    private static final Pattern THIS_MONTH = Pattern.compile(
            "(?is)(?:本月|这个月|当月|this\\s+month|这个月过生日|本月过生日)");

    private static final Pattern INACTIVE_DAYS = Pattern.compile(
            "(?is)(?:最近|近|过去|last|past|inactive\\s*(?:for)?)\\s*"
                    + "([0-9零一二两三四五六七八九十百]+)\\s*(天|日|周|星期|个月|月|年|days?|weeks?|months?|years?)\\s*"
                    + "(?:内|里)?\\s*(?:没|未|没有|不曾|从未|not|no|without|hasn'?t|haven'?t)\\s*"
                    + ".{0,4}(?:购买|买过|买|消费|下单|光顾|purchas(?:e|ed)|bought|buy|order(?:ed)?|shop(?:ped)?)"
                    + "|(?:inactive|dormant|no\\s+purchase|without\\s+(?:a\\s+)?purchase).{0,20}?"
                    + "([0-9零一二两三四五六七八九十百]+)\\s*(days?|weeks?|months?|years?)");

    private static final Pattern NEVER_PURCHASED = Pattern.compile(
            "(?is)(?:从没|从未|从来没有|从来没有过|不曾|未曾).{0,5}(?:购买过|买过|消费过|下过单|购买|买|消费|下单)"
                    + "|(?:没有|没).{0,3}(?:购买过|买过|消费过|下过单|买过东西|有过购买|购买记录|消费记录)"
                    + "|\\b(?:never|not|hasn'?t|haven'?t|without)\\b.{0,8}\\b(?:bought|purchased|ordered|shopped)\\b"
                    + "|\\b(?:never\\s+purchased|no\\s+purchase\\s+history|never\\s+bought)\\b");
    private static final Pattern AMBIGUOUS_RECENT_NEGATION = Pattern.compile(
            "(?is)(?:最近|近期|本周|本月|上个月|今年|昨天|今天|这么久|很久|好久|长时间|\\d+\\s*(?:天|周|个月|年))"
                    + ".{0,12}(?:没有|没|未).{0,4}(?:购买|买|消费|下单)"
                    + "|\\b(?:recently|lately|in\\s+the\\s+last\\s+\\w+|for\\s+\\w+\\s+(?:days?|weeks?|months?))\\b.{0,20}"
                    + "\\b(?:not|no|hasn'?t|haven'?t)\\b.{0,8}\\b(?:bought|purchased|ordered)\\b");

    private static final Pattern CREATED_CUSTOMER = Pattern.compile(
            "(?is)(?:本月|这个月|当月|今年|本周|这周|最近|近期|过去|近)?\\s*"
                    + "(?:新增|新注册|新加入|新创建|注册|加入|创建)(?:的)?\\s*(?:客户|顾客|用户|会员|买家)"
                    + "|(?:new|recently\\s+(?:created|added|registered))\\s+(?:customers?|clients?|members?|users?)"
                    + "|(?:customers?|clients?|members?)\\s+(?:created|added|registered)\\s+(?:this|last)\\s+\\w+");

    private static final Pattern GROUP_CONDITION = Pattern.compile(
            "(?is)(?:会员等级|客户分组|客户组|分组|group|tier)\\s*(?:是|为|等于|属于|=|is|equals)\\s*"
                    + "([^，。！？?]+?)(?:\\s*(?:的)?(?:客户|顾客|用户|会员|买家|clients?|customers?))?[?？。!！]*$"
                    + "|(?:属于|in\\s+group)\\s*[\"“']?([^，。！？?\"”']+?)[\"”']?\\s*(?:组|分组)?(?:的)?(?:客户|顾客|用户|会员|买家)"
                    + "|(?:属于|in\\s+group)\\s*[\"“']?([^，。！？?\"”']+?)[\"”']?\\s*(?:组|group)[?？。!！]*$");

    private static final Pattern MARKETING_OPT_IN = Pattern.compile(
            "(?is)(?:订阅|同意接收|同意|接收|接受|opt(?:ed)?[ -]?in|subscribed).{0,12}(?:营销|市场|促销|推广|marketing)"
                    + "|(?:营销|市场|marketing).{0,8}(?:订阅|opt(?:ed)?[ -]?in|subscribed)");

    private static final Pattern COUNT_QUESTION = Pattern.compile(
            "(?is)(?:有|共有)?多少(?:位|个|名)?|几(?:位|个|名)|how\\s+many|number\\s+of");

    private static final Pattern CUSTOMER_HINT = Pattern.compile(
            "(?is)客户|顾客|用户|会员|消费者|买家|客人|customers?|clients?|buyers?|users?|members?");

    private CustomerFilterQuestionParser() {}

    public static Optional<CustomerFilterQuestion> parse(String raw) {
        if (raw == null || raw.isBlank()) return Optional.empty();
        String question = raw.trim().replaceAll("\\s+", " ");
        boolean hasInactive = INACTIVE_DAYS.matcher(question).find();
        boolean hasNever = !hasInactive && !AMBIGUOUS_RECENT_NEGATION.matcher(question).find()
                && NEVER_PURCHASED.matcher(question).find() && CUSTOMER_HINT.matcher(question).find();
        boolean hasBirthday = BIRTHDAY.matcher(question).find()
                && (NEXT_MONTH.matcher(question).find() || THIS_MONTH.matcher(question).find());
        boolean hasGroup = GROUP_CONDITION.matcher(question).find();
        boolean hasMarketing = MARKETING_OPT_IN.matcher(question).find() && CUSTOMER_HINT.matcher(question).find();
        boolean hasCreated = CREATED_CUSTOMER.matcher(question).find()
                && (CustomerDirectoryQuestionParser.periodHint(question) != null
                || question.matches("(?is).*(?:本月|这个月|当月|今年|最近|近期|recent|this\\s+(?:month|year)).*"));
        Matcher owingProbe = OWING_THRESHOLD.matcher(question);
        Matcher pointsProbe = POINTS_THRESHOLD.matcher(question);
        boolean hasOwing = owingProbe.find();
        boolean hasPoints = pointsProbe.find();
        boolean owingPresence = OWING_PRESENCE.matcher(question).find();
        boolean pointsPresence = POINTS_PRESENCE.matcher(question).find();
        if (!hasOwing && !hasPoints) {
            Matcher before = THRESHOLD_BEFORE.matcher(question);
            if (before.find()) {
                String all = before.group().toLowerCase(Locale.ROOT);
                hasOwing = all.contains("欠款") || all.contains("余额") || all.contains("欠账");
                hasPoints = all.contains("积分") || all.contains("point");
            }
        }
        hasOwing = hasOwing || owingPresence;
        hasPoints = hasPoints || pointsPresence;
        int conditionCount = (hasInactive ? 1 : 0) + (hasNever ? 1 : 0) + (hasBirthday ? 1 : 0)
                + (hasGroup ? 1 : 0) + (hasMarketing ? 1 : 0) + (hasCreated ? 1 : 0)
                + (hasOwing ? 1 : 0) + (hasPoints ? 1 : 0);
        // Compound conditions need an AND/OR query contract; never silently
        // return a list filtered by only the first condition.
        if (conditionCount > 1) return Optional.empty();

        if (hasInactive) {
            Optional<CustomerFilterQuestion> inactive = parseInactive(question);
            if (inactive.isPresent()) return inactive;
        }
        if (AMBIGUOUS_RECENT_NEGATION.matcher(question).find()) return Optional.empty();

        if (NEVER_PURCHASED.matcher(question).find() && CUSTOMER_HINT.matcher(question).find()) {
            return Optional.of(filter(CustomerFilterQuestion.Kind.NEVER_PURCHASED, question,
                    null, false, 0, null, null));
        }

        if (GROUP_CONDITION.matcher(question).find()) {
            Matcher group = GROUP_CONDITION.matcher(question);
            if (group.find()) {
                String value = group.group(1) != null ? group.group(1)
                        : group.group(2) != null ? group.group(2) : group.group(3);
                value = cleanGroupName(value);
                if (value != null && !value.isBlank()) {
                    return Optional.of(filter(CustomerFilterQuestion.Kind.GROUP_NAME, question,
                            null, false, 0, value, null));
                }
            }
        }

        if (BIRTHDAY.matcher(question).find() && (NEXT_MONTH.matcher(question).find() || THIS_MONTH.matcher(question).find())) {
            return Optional.of(filter(NEXT_MONTH.matcher(question).find()
                    ? CustomerFilterQuestion.Kind.BIRTHDAY_NEXT_MONTH
                    : CustomerFilterQuestion.Kind.BIRTHDAY_THIS_MONTH, question,
                    null, false, 0, null, null));
        }

        Optional<CustomerFilterQuestion> threshold = parseThreshold(question);
        if (threshold.isPresent()) return threshold;
        if (owingPresence) {
            return Optional.of(filter(CustomerFilterQuestion.Kind.OWING_ABOVE, question,
                    BigDecimal.ZERO, false, 0, null, null));
        }
        if (pointsPresence) {
            return Optional.of(filter(CustomerFilterQuestion.Kind.POINTS_ABOVE, question,
                    BigDecimal.ZERO, false, 0, null, null));
        }

        if (MARKETING_OPT_IN.matcher(question).find() && CUSTOMER_HINT.matcher(question).find()) {
            return Optional.of(filter(CustomerFilterQuestion.Kind.MARKETING_OPTED_IN, question,
                    null, false, 0, null, null));
        }

        if (CREATED_CUSTOMER.matcher(question).find()) {
            CustomerDirectoryQuestion.Period period = CustomerDirectoryQuestionParser.periodHint(question);
            if (period == null) {
                if (question.matches("(?is).*(?:本月|这个月|当月|this\\s+month).*")) {
                    period = CustomerDirectoryQuestion.Period.of(CustomerDirectoryQuestion.PeriodKind.THIS_MONTH);
                } else if (question.matches("(?is).*(?:今年|this\\s+year).*")) {
                    period = CustomerDirectoryQuestion.Period.of(CustomerDirectoryQuestion.PeriodKind.THIS_YEAR);
                } else if (question.matches("(?is).*(?:最近|近期|recent).*")) {
                    period = new CustomerDirectoryQuestion.Period(CustomerDirectoryQuestion.PeriodKind.LAST_DAYS, 30);
                }
            }
            if (period != null) {
                return Optional.of(filter(CustomerFilterQuestion.Kind.CREATED_IN_PERIOD, question,
                        null, false, 0, null, period));
            }
        }
        return Optional.empty();
    }

    private static Optional<CustomerFilterQuestion> parseThreshold(String question) {
        Matcher owing = OWING_THRESHOLD.matcher(question);
        if (owing.find()) {
            String opText = owing.group().toLowerCase(Locale.ROOT);
            boolean below = opText.matches("(?s).*(?:低于|小于|少于|不足|不高于|不超过|至多|under|below|less\\s+than|at\\s+most|no\\s+more\\s+than).*");
            boolean inclusive = opText.matches("(?s).*(?:至少|不低于|不高于|不超过|至多以上|以下|at\\s+least|at\\s+most|no\\s+more|no\\s+less).*");
            BigDecimal threshold = new BigDecimal(owing.group(1));
            return Optional.of(filter(below ? CustomerFilterQuestion.Kind.OWING_BELOW
                            : CustomerFilterQuestion.Kind.OWING_ABOVE, question, threshold, inclusive, 0, null, null));
        }
        Matcher points = POINTS_THRESHOLD.matcher(question);
        if (points.find()) {
            String opText = points.group().toLowerCase(Locale.ROOT);
            boolean below = opText.matches("(?s).*(?:低于|小于|少于|不足|不高于|不超过|至多|under|below|less\\s+than|at\\s+most|no\\s+more\\s+than).*");
            boolean inclusive = opText.matches("(?s).*(?:至少|不低于|不高于|不超过|至多以上|以下|at\\s+least|at\\s+most|no\\s+more|no\\s+less).*");
            BigDecimal threshold = new BigDecimal(points.group(1));
            return Optional.of(filter(below ? CustomerFilterQuestion.Kind.POINTS_BELOW
                            : CustomerFilterQuestion.Kind.POINTS_ABOVE, question, threshold, inclusive, 0, null, null));
        }
        Matcher before = THRESHOLD_BEFORE.matcher(question);
        if (before.find()) {
            String all = before.group().toLowerCase(Locale.ROOT);
            if (all.contains("欠款") || all.contains("余额") || all.contains("欠账")) {
                boolean below = all.matches("(?s).*(?:低于|小于|少于|不足|不高于|不超过|至多|under|below|less\\s+than|at\\s+most|no\\s+more).*");
                BigDecimal threshold = new BigDecimal(before.group(1));
                return Optional.of(filter(below ? CustomerFilterQuestion.Kind.OWING_BELOW
                                : CustomerFilterQuestion.Kind.OWING_ABOVE, question, threshold, false, 0, null, null));
            }
            if (all.contains("积分") || all.contains("point")) {
                boolean below = all.matches("(?s).*(?:低于|小于|少于|不足|不高于|不超过|至多|under|below|less\\s+than|at\\s+most|no\\s+more).*");
                BigDecimal threshold = new BigDecimal(before.group(1));
                return Optional.of(filter(below ? CustomerFilterQuestion.Kind.POINTS_BELOW
                                : CustomerFilterQuestion.Kind.POINTS_ABOVE, question, threshold, false, 0, null, null));
            }
        }
        return Optional.empty();
    }

    private static Optional<CustomerFilterQuestion> parseInactive(String question) {
        Matcher inactive = INACTIVE_DAYS.matcher(question);
        if (!inactive.find()) return Optional.empty();
        String number = inactive.group(1) != null ? inactive.group(1) : inactive.group(3);
        String unit = inactive.group(2) != null ? inactive.group(2) : inactive.group(4);
        Integer amount = CustomerDirectoryQuestionParser.parseNumber(number);
        if (amount == null || amount <= 0) return Optional.empty();
        int days = switch (unit.toLowerCase(Locale.ROOT)) {
            case "周", "星期", "week", "weeks" -> amount * 7;
            case "个月", "月", "month", "months" -> amount * 30;
            case "年", "year", "years" -> amount * 365;
            default -> amount;
        };
        return Optional.of(filter(CustomerFilterQuestion.Kind.INACTIVE_DAYS, question,
                null, false, days, null, null));
    }

    private static CustomerFilterQuestion filter(CustomerFilterQuestion.Kind kind, String question,
                                                 BigDecimal threshold, boolean inclusive, int days,
                                                 String value, CustomerDirectoryQuestion.Period period) {
        int limit = CustomerDirectoryQuestionParser.limitHint(question) == null
                ? 50 : Math.max(1, Math.min(50, CustomerDirectoryQuestionParser.limitHint(question)));
        boolean countOnly = COUNT_QUESTION.matcher(question).find()
                && !question.matches("(?is).*(?:前\\s*\\d+|top\\s+\\d+|列出|list|show|哪些|哪个|which).*");
        return new CustomerFilterQuestion(kind, threshold, inclusive, days, value, period, limit, countOnly);
    }

    private static String cleanGroupName(String value) {
        if (value == null) return null;
        String cleaned = value.trim();
        cleaned = cleaned.replaceAll("(?is)[\\s?？。!！]*(?:的)?(?:客户|顾客|用户|会员|买家)(?:有哪些|是谁|是哪些|有多少(?:位|个)?|有几位|有多少个)?[\\s?？。!！]*$", "");
        cleaned = cleaned.replaceAll("(?is)[\\s?？。!！]*(?:有哪些|是谁|是哪些|有多少(?:位|个)?|有几位|有多少个|吗|呢)?[\\s?？。!！]*$", "");
        cleaned = cleaned.replaceAll("(?is)\\s*(?:组|分组|等级)$", "");
        cleaned = cleaned.replaceAll("^[\\s\"“”'‘’]+|[\\s\"“”'‘’]+$", "").trim();
        return cleaned.isBlank() ? null : cleaned;
    }
}
