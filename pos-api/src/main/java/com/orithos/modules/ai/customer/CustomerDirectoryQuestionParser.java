package com.orithos.modules.ai.customer;

import com.orithos.modules.ai.customer.CustomerDirectoryQuestion.Mode;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic parser for chat questions about customer master data.
 *
 * <p>The model must not turn a whole sentence into a customer search, and a
 * contact-field question must not be routed to a literal search or a product
 * report. This parser only turns recognised customer wording into a typed,
 * allow-listed query; {@link CustomerDirectoryService} executes it with bound
 * SQL parameters and the caller's own outlet scope.</p>
 */
public final class CustomerDirectoryQuestionParser {

    private static final int MAX_LIMIT = 50;
    private static final int DEFAULT_TOP_LIMIT = 10;

    private static final Pattern CUSTOMER_REFERENCE = Pattern.compile(
            "客户|顾客|买家|客人|会员|熟客|常客|回头客|老客户|老客|新客户|新客|用户|消费者|购买者|购买人|买主|"
                    + "\\b(?:customers?|clients?|buyers?|shoppers?|members?|regulars?|patrons?|users?|consumers?|purchasers?)\\b",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern FULL_PROFILE = Pattern.compile(
            "(?is)(?:全部|所有|完整|详细)(?:的)?(?:客户|顾客|用户|会员|买家)?(?:资料|信息|字段|详情)"
                    + "|(?:客户|顾客|用户|会员|买家)(?:的)?(?:资料|详情|档案|全部信息|所有信息|完整信息)"
                    + "|(?:客户|顾客|用户|会员|买家)(?:相关)?信息"
                    + "|\\b(?:all|full|complete|entire|detailed)\\s+(?:customer\\s+)?(?:profile|details|information|info|fields)\\b"
                    + "|\\bcustomer\\s+(?:profile|details|information)\\b"
                    + "|\\b(?:all|every)\\s+(?:field|info(?:rmation)?|details)\\b");

    private static final Pattern TOP_BEFORE = Pattern.compile(
            "(?is)(?:客户|顾客|用户|会员|消费者|买家|客人)(?:们)?.{0,12}(?:购买|消费|买|花).{0,6}(?:最多|最高|排行|排名)"
                    + "(?!\\s*(?:的)?(?:商品|产品|酒|饮料|东西|货品|sku))"
                    + "|(?:客户|顾客|用户|会员|消费者|买家|客人)(?:的)?(?:购买|消费)(?:次数|金额|笔数|数量)?(?:排行|排名)");
    private static final Pattern TOP_AFTER = Pattern.compile(
            "(?is)(?:购买|消费|花费|花钱|买得?)(?:次数|金额|笔数|数量)?(?:最多|最高)的?"
                    + "(?:前\\s*\\d{1,3}\\s*(?:位|个|名)?的?)?"
                    + "(?:客户|顾客|用户|会员|消费者|买家|人|购买者|客人)");
    private static final Pattern TOP_ENGLISH = Pattern.compile(
            "(?is)\\b(?:top|best|highest[- ]spending|most\\s+(?:frequent|active|valuable))\\s+"
                    + "(?:\\d+\\s+)?(?:customers?|clients?|buyers?|shoppers?|members?|spenders?|users?)\\b"
                    + "|\\b(?:customers?|clients?|buyers?|shoppers?|members?|users?)\\s+(?:who\\s+)?"
                    + "(?:spent|spend|bought|buy|purchased?|shop(?:ped)?)\\s+(?:the\\s+)?most"
                    + "(?:\\s+(?:this|last)\\s+\\w+)?(?=\\s*(?:[?.!,;]|$))"
                    + "|\\bwho\\s+(?:bought|buys?|purchased?|spent|spends?)\\s+(?:the\\s+)?most"
                    + "(?:\\s+(?:this|last)\\s+\\w+)?\\s*(?:[?!.,]|$)");

    private static final Pattern RECENT_BEFORE = Pattern.compile(
            "(?is)(?:最近|近期|新近).{0,12}(?:购买|买过|买了|消费|下单|光顾|购物).{0,12}"
                    + "(?:客户|顾客|用户|会员|买家|消费者|客人)");
    private static final Pattern RECENT_AFTER = Pattern.compile(
            "(?is)(?:哪些|哪个|有没有|列出|查看|查询|看看|显示|找出).{0,12}(?:客户|顾客|用户|会员|买家)"
                    + ".{0,12}(?:最近|近期).{0,12}(?:购买|买过|消费|下单|光顾|购物)"
                    + "|(?:客户|顾客|用户|会员|买家).{0,6}(?:最近|近期)(?:购买|买过|消费|下单|光顾)过?");
    private static final Pattern RECENT_ENGLISH = Pattern.compile(
            "(?is)\\b(?:recent|latest|newly)\\s+(?:customers?|buyers?|shoppers?|members?|clients?)"
                    + "|\\b(?:customers?|buyers?|shoppers?|members?|clients?)\\b.{0,30}"
                    + "\\b(?:bought|purchased|shopped|ordered)\\b.{0,12}\\b(?:recently|lately)\\b"
                    + "|\\b(?:recently|lately)\\b.{0,24}\\b(?:bought|purchased|shopped|ordered)\\b"
                    + "|\\b(?:customers?|buyers?|shoppers?|members?)\\s+(?:who\\s+)?"
                    + "(?:bought|purchased|shopped|ordered)\\s+(?:recently|lately)\\b"
                    + "|\\b(?:recent|recently)\\s+(?:purchasing|buying|ordering|shopping|visiting)\\b");

    private static final Pattern RECENT_WORD = Pattern.compile(
            "(?is)最近|近期|新近|recent(?:ly)?|latest|最新|近\\s*[0-9零一二两三四五六七八九十百]+\\s*(?:天|日|周|星期|个月|年)"
                    + "|\\b(?:last|past|recent)\\s+\\d+\\s+(?:days?|weeks?|months?|years?)\\b");

    private static final Pattern DAYS_ZH = Pattern.compile(
            "(?:最近|近|过去|前)\\s*([0-9零一二两三四五六七八九十百]+)\\s*(天|日|周|星期|个月|月|年)");
    private static final Pattern DAYS_EN = Pattern.compile(
            "(?i)\\b(?:last|past|recent)\\s+(\\d+)\\s*(days?|weeks?|months?|years?)\\b");

    private static final Pattern LIMIT_AFTER_TOP = Pattern.compile(
            "(?i)(?:top|first|前)\\s*(\\d{1,3})|(?:top|first|前)\\s*([零一二两三四五六七八九十百]{1,3})");
    private static final Pattern LIMIT_BEFORE_CUSTOMER = Pattern.compile(
            "(?i)(\\d{1,3})\\s*(?:位|个|名)\\s*(?:客户|顾客|用户|会员|买家|消费者|人|客人)"
                    + "|(\\d{1,3})\\s+(?:customers?|clients?|buyers?|shoppers?|members?|users?)");

    private static final Pattern COUNT_PREFIX_ZH = Pattern.compile(
            "^(?:请问|现在|目前|本店|店里|我们|你们)?(?:总共有|一共有|共有|合计有|总计有|有)?\\s*(?:多少|几)\\s*(?:位|个|名)?\\s*(?:客户|顾客|用户|会员|买家)");
    private static final Pattern COUNT_PREFIX_EN = Pattern.compile(
            "(?i)^(?:please\\s+)?(?:how many|number of)\\s+(?:customers?|clients?|users?|members?|buyers?|shoppers?)\\s*");
    private static final Pattern TOTAL_COUNT_ZH = Pattern.compile(
            "(?i)^(?:请问|现在|目前|本店|店里|我们|你们)?\\s*(?:客户|顾客|用户|会员|买家|客人)(?:的)?(?:总数|数量|总数量)(?:是多少|有多少|呢)?$"
                    + "|^(?:请问|现在|目前|本店|店里|我们|你们)?\\s*(?:客户|顾客|用户|会员|买家|客人)(?:总共有|一共有|共有|合计有|总计有|有)?(?:多少|几)(?:个|位|名)?$");
    private static final Pattern TOTAL_COUNT_EN = Pattern.compile(
            "(?i)^(?:what(?:'s|\\s+is)|tell\\s+me)?\\s*(?:the\\s+)?(?:total\\s+)?(?:customer|client|member)\\s+(?:count|number|total)(?:\\s+is)?$"
                    + "|^(?:the\\s+)?total\\s+(?:number\\s+of\\s+)?(?:customers?|clients?|members?)$");
    private static final String PRESENCE_TERM = "(?:手机号码|手机号|手机|电话号码|电话|邮箱地址|邮箱|电子邮箱|地址|住址|联系方式|传真|网站|"
            + "e-?mail(?:\\s+address(?:es)?)?|phone(?:\\s+numbers?)?|mobile(?:\\s+numbers?)?|telephone|address(?:es)?|"
            + "contact\\s+(?:details?|info(?:rmation)?)|fax|website)";
    private static final String PRESENCE_PREFIX = "(?:登记有|登记了|留有|带有|包含|含有?|有|没有|没|无|未登记|未填写|未提供|缺少|缺|"
            + "with|without|having|has|have|no|missing|lacks?|lacking)";
    private static final Pattern COUNT_SUFFIX = Pattern.compile(
            "(?i)^(?:\\s*" + PRESENCE_PREFIX + ")?\\s*(?:有效的?|一个|a|an|the)?\\s*"
                    + PRESENCE_TERM + "(?:\\s*(?:和|及|与|或|、|and|or)\\s*" + PRESENCE_TERM + ")*\\s*$");

    private static final Pattern POSSESSIVE_TAIL = Pattern.compile("(?i)(?:的|嘅|'s|’s)$");
    private static final Pattern LEADING_POLITE_OR_VERB = Pattern.compile(
            "(?i)^(?:你好|您好|请问|麻烦|请|帮我|帮忙|我想|我要|想问|想知道|给我|列出|列一下|显示|展示|告诉我|查一查|查一下|查下|查查|查询|查找|搜索|搜一下|找一下|看看|看一下|看下|只要|只看|只显示|只列出|只列|只保留|仅看|仅显示|仅列|仅要|只给我|只查|"
                    + "please|pls|kindly|can you|could you|would you|i want to|i'd like to|give me|show me|show|tell me|list|find|look up|lookup|search for|search|get|display|check|what is|what's|whats|who is)\\s*");
    private static final Pattern LEADING_ARTICLE = Pattern.compile("(?i)^(?:the|a|an)(?:\\s+|$)");
    /**
     * A terse field-only request after a customer list ("只要邮箱" / "only emails").
     * It lists customers with that field instead of searching for a customer
     * literally named after the field.
     */
    private static final Pattern ONLY_CONTACT_FIELD = Pattern.compile(
            "(?is)^\\s*(?:只要|只看|只显示|只要看|仅要|仅看|仅显示|只保留|只列|只给|only|just)\\s*"
                    + "(?:的)?\\s*(?:邮箱|电子邮箱|手机号|手机号码|电话|电话号码|姓名|联系方式|"
                    + "e-?mails?(?:\\s+only)?|phone(?:\\s+numbers?)?(?:\\s+only)?|names?(?:\\s+only)?)"
                    + "(?:的)?(?:后四位|后4位|最后四位|最后4位|末四位|末4位|"
                    + "last\\s+(?:four|4)\\s+digits?)?"
                    + "\\s*(?:就行|就好|即可|呢|please)?[?.!。！？\\s]*$");
    /**
     * "手机号后四位" asks for a masked projection of the phone field, never for
     * the full number. The projection keeps the previous query's scope.
     */
    private static final Pattern PHONE_LAST4 = Pattern.compile(
            "(?is)(?:手机号码|手机号|手机|联系电话|电话号码|电话|号码|phone(?:\\s+numbers?)?|mobile|cell(?:phone)?|telephone)"
                    + "[^，。.!！?？]{0,12}?(?:后四位|后\\s*4\\s*位|最后四位|最后\\s*4\\s*位|末四位|末\\s*4\\s*位"
                    + "|last\\s+(?:four|4)\\s+digits?)"
                    + "|\\blast\\s+(?:four|4)\\s+digits?\\s+of\\s+(?:the\\s+|their\\s+|your\\s+)?(?:phone|mobile|cell|number)");
    /**
     * A customer list stated by completed-purchase wording ("昨天成交客户").
     * Product "which customers bought X" questions are handled by the customer
     * activity path before this parser, and "which item customers bought most"
     * remains outside the directory.
     */
    private static final Pattern PURCHASE_CUSTOMER = Pattern.compile(
            "(?is)(?:成交|消费|购买|下单|下过单)(?:过|了)?的?(?:客户|顾客|用户|会员|客人|买家)"
                    + "|\\b(?:customers?|buyers?|clients?|members?)\\s+(?:who\\s+)?"
                    + "(?:bought|purchased|shopped|ordered|transacted|completed\\s+(?:a\\s+)?(?:purchase|sale|order))\\b");
    private static final Pattern LEADING_CUSTOMER = Pattern.compile(
            "(?i)^(?:客户|顾客|用户|会员|买家|客人|customers?|clients?|users?|members?|buyers?|shoppers?|patrons?)\\s*[:：]?\\s*");
    private static final Pattern TRAILING_AUXILIARY = Pattern.compile(
            "(?i)(?:有没有|是否有|有无|有|没有|没|无|吗|呢)$");
    private static final Pattern NON_NAME_FRAGMENT = Pattern.compile(
            "(?is)哪些|哪个|哪位|谁|什么|多少|几个|几位|所有|全部|每个|每一位|有没有|是否|"
                    + "\\b(?:all|any|which|who|what|how\\s+many|every|each|list|show|give|customers?|clients?|users?|members?|buyers?|with|without|recent|latest|top|best)\\b");
    private static final Pattern ONLY_PRONOUN = Pattern.compile(
            "(?i)^(?:这|那|这个|那个|这些|那些|他们|她们|它们|谁|哪些|哪个|it|they|them|those|these)$");
    private static final Pattern NON_CUSTOMER_CONTACT = Pattern.compile(
            "(?i)(?:本店|店里|门店|商店|店铺|公司|办公室|前台|总部|仓库|供应商|厂家|厂商|"
                    + "\\b(?:store|shop|business|company|office|warehouse|supplier|vendor)\\b)");

    private static final List<Alias> ALIASES = buildAliases();
    private static final Pattern FIELD_PATTERN;
    private static final Map<String, EnumSet<CustomerField>> ALIAS_FIELDS;

    static {
        List<Alias> ordered = new ArrayList<>(ALIASES);
        ordered.sort(Comparator.comparingInt((Alias alias) -> alias.text.length()).reversed());
        Map<String, EnumSet<CustomerField>> fieldsByAlias = new LinkedHashMap<>();
        StringBuilder regex = new StringBuilder();
        for (Alias alias : ordered) {
            if (!regex.isEmpty()) regex.append('|');
            boolean ascii = alias.text.chars().allMatch(ch -> ch < 128);
            if (ascii) regex.append("(?<![\\p{L}\\p{N}])");
            regex.append(Pattern.quote(alias.text));
            if (ascii) regex.append("(?![\\p{L}\\p{N}])");
            fieldsByAlias.put(normalizeAlias(alias.text), EnumSet.copyOf(alias.fields));
        }
        FIELD_PATTERN = Pattern.compile(regex.toString(), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        ALIAS_FIELDS = Map.copyOf(fieldsByAlias);
    }

    private static final List<PresenceAlias> PRESENCE_ALIASES = List.of(
            new PresenceAlias(CustomerField.EMAIL, "(?:电子邮箱|邮箱地址|邮箱|e-?mail(?:\\s+address(?:es)?)?)"),
            new PresenceAlias(CustomerField.PHONE,
                    "(?:手机(?:号码|号)?|联系电话|电话号码|电话|\\b(?:phone|mobile|telephone|cell(?:phone)?)(?:\\s+(?:numbers?))?\\b)"),
            new PresenceAlias(CustomerField.ADDRESS, "(?:住址|地址|\\baddress(?:es)?\\b)"),
            new PresenceAlias(CustomerField.FAX, "(?:传真|\\bfax\\b)"),
            new PresenceAlias(CustomerField.WEBSITE, "(?:网站|网址|官网|\\bweb\\s*site\\b|\\bwebsite\\b)"),
            new PresenceAlias(CustomerField.TWITTER, "(?:推特|\\btwitter\\b|\\bx\\s+account\\b)"),
            new PresenceAlias(CustomerField.FACEBOOK, "(?:脸书|\\bfacebook\\b)")
    );
    private static final String CONTACT_ANY_TERM =
            "(?:联系方式|联系资料|联系信息|\\bcontact\\s+(?:details?|info(?:rmation)?)\\b)";
    private static final String HAS_PREFIX_ZH = "(?:登记有|登记了|留有|带有|包含|含有|具备|(?<![没无未不])有)";
    private static final String HAS_PREFIX_EN = "\\b(?:with|having|have|has|includes?|contain(?:s|ing)?)\\b";
    private static final String LACKS_PREFIX_ZH = "(?:没有登记|没登记|没有填写|没填写|没有|没|无|未登记|未填写|未提供|缺少|缺|不带|不含)";
    private static final String LACKS_PREFIX_EN = "\\b(?:without|no|missing|lacks?|lacking|doesn'?t\\s+have|does\\s+not\\s+have|don'?t\\s+have|do\\s+not\\s+have|has\\s+no|have\\s+no)\\b";

    private CustomerDirectoryQuestionParser() {}

    static CustomerDirectoryQuestion.Period periodHint(String question) {
        return parsePeriod(question);
    }

    static Integer limitHint(String question) {
        return parseLimit(question);
    }

    static boolean mentionsRecent(String question) {
        return question != null && RECENT_WORD.matcher(question).find();
    }

    public static Optional<CustomerDirectoryQuestion> parse(String question) {
        if (question == null || question.isBlank()) return Optional.empty();
        String q = question.trim().replaceAll("\\s+", " ");
        String lower = q.toLowerCase(Locale.ROOT);

        FieldScan scan = scanFields(q);
        boolean fullProfile = FULL_PROFILE.matcher(q).find();
        String residual = scan.masked;
        boolean phoneLast4 = PHONE_LAST4.matcher(q).find();
        boolean customerReference = CUSTOMER_REFERENCE.matcher(q).find()
                || fullProfile;

        PresenceScan presence = scanPresence(lower);
        // Top-buyer wording contains metric words that are also field aliases
        // (“购买次数最多”, “消费最高”). Detect the ranking on the original
        // question so masking field names cannot hide the ranking.
        boolean top = isTop(q);
        boolean recent = isRecent(residual);
        if (!recent && PURCHASE_CUSTOMER.matcher(residual).find()) recent = true;
        boolean countOnly = isCountOnly(q, lower);
        boolean recentWord = RECENT_WORD.matcher(residual).find();

        boolean onlyField = ONLY_CONTACT_FIELD.matcher(q).matches();
        if (!customerReference && top) customerReference = true;
        if (!customerReference && recent) customerReference = true;
        if (!customerReference && onlyField) customerReference = true;
        if (!customerReference && phoneLast4) customerReference = true;

        Mode mode = top ? Mode.TOP_BUYERS : recent ? Mode.RECENT_BUYERS : Mode.ALL;

        String search = extractSpecificCandidate(q, scan, fullProfile, top || recent || countOnly);
        if (onlyField) search = null;
        if (search != null && !top && !recent && !countOnly) mode = Mode.SPECIFIC;
        if (search != null && !customerReference && NON_CUSTOMER_CONTACT.matcher(q).find()) {
            return Optional.empty();
        }
        if (search != null) customerReference = true;
        boolean rankBySpend = top && q.matches(
                "(?is).*(?:消费|花费|花钱|金额|spent|spend|revenue|sales\\s+value|highest[- ]spending|"
                        + "\\btop\\s+\\d*\\s*customers?\\b|\\bbest\\s+customers?\\b).*");

        boolean explicitInterestingQuestion = !scan.fields.isEmpty() || fullProfile
                || presence.any() || top || recent || countOnly;
        if (!customerReference || !explicitInterestingQuestion) return Optional.empty();

        EnumSet<CustomerField> fields = EnumSet.copyOf(scan.fields);
        if (fullProfile) fields = CustomerField.allFields();
        if (phoneLast4) {
            fields.remove(CustomerField.PHONE);
            fields.add(CustomerField.PHONE_LAST4);
        }
        boolean projectionOnly = onlyField || phoneLast4;

        if (mode == Mode.SPECIFIC && fields.isEmpty()) fields = CustomerField.allFields();
        if (mode == Mode.RECENT_BUYERS && fields.isEmpty()) {
            fields = EnumSet.of(CustomerField.LAST_PURCHASE, CustomerField.ORDER_COUNT, CustomerField.TOTAL_SPENT);
        }
        if (mode == Mode.ALL && fields.isEmpty() && !countOnly) {
            fields = EnumSet.of(CustomerField.PHONE, CustomerField.EMAIL);
        }

        Integer explicitLimit = parseLimit(residual);
        int limit = explicitLimit != null
                ? Math.max(1, Math.min(MAX_LIMIT, explicitLimit))
                : (mode == Mode.TOP_BUYERS || (mode == Mode.ALL && fullProfile)) ? DEFAULT_TOP_LIMIT : MAX_LIMIT;

        CustomerDirectoryQuestion.Period period = parsePeriod(residual);
        if (period == null && mode == Mode.TOP_BUYERS && recentWord) {
            period = new CustomerDirectoryQuestion.Period(CustomerDirectoryQuestion.PeriodKind.LAST_DAYS, 30);
        }
        if (period != null && mode != Mode.TOP_BUYERS && mode != Mode.RECENT_BUYERS
                && !fields.contains(CustomerField.ORDER_COUNT)
                && !fields.contains(CustomerField.TOTAL_SPENT)
                && !fields.contains(CustomerField.LAST_PURCHASE)) {
            period = null;
        }

        return Optional.of(new CustomerDirectoryQuestion(
                fields, mode, rankBySpend, search,
                presence.present, presence.absent,
                presence.anyContactPresent, presence.anyContactAbsent,
                period, limit, countOnly, projectionOnly));
    }

    /**
     * True when the utterance only projects columns on the previous customer
     * list ("只要手机号", "那手机号后四位呢") and carries no scope of its own.
     * The caller decides whether a previous customer query is available.
     */
    static boolean isBareProjection(String question) {
        if (question == null || question.isBlank()) return false;
        String q = question.trim().replaceAll("\\s+", " ");
        if (ONLY_CONTACT_FIELD.matcher(q).matches()) return true;
        if (!PHONE_LAST4.matcher(q).find()) return false;
        if (CUSTOMER_REFERENCE.matcher(q).find()) return false;
        String residual = scanFields(q).masked;
        if (PURCHASE_CUSTOMER.matcher(residual).find()) return false;
        return parsePeriod(q) == null && parseLimit(q) == null;
    }

    private static FieldScan scanFields(String question) {
        Matcher matcher = FIELD_PATTERN.matcher(question);
        EnumSet<CustomerField> fields = EnumSet.noneOf(CustomerField.class);
        StringBuilder masked = new StringBuilder(question);
        int firstStart = -1;
        while (matcher.find()) {
            if (firstStart < 0) firstStart = matcher.start();
            EnumSet<CustomerField> mapped = ALIAS_FIELDS.get(normalizeAlias(matcher.group()));
            if (mapped != null) fields.addAll(mapped);
            for (int i = matcher.start(); i < matcher.end(); i++) masked.setCharAt(i, ' ');
        }
        return new FieldScan(fields, firstStart, masked.toString());
    }

    private static PresenceScan scanPresence(String lower) {
        EnumSet<CustomerField> present = EnumSet.noneOf(CustomerField.class);
        EnumSet<CustomerField> absent = EnumSet.noneOf(CustomerField.class);
        boolean anyPresent = hasPattern(lower, HAS_PREFIX_ZH, CONTACT_ANY_TERM)
                || hasPattern(lower, HAS_PREFIX_EN, CONTACT_ANY_TERM);
        boolean anyAbsent = hasPattern(lower, LACKS_PREFIX_ZH, CONTACT_ANY_TERM)
                || hasPattern(lower, LACKS_PREFIX_EN, CONTACT_ANY_TERM);
        for (PresenceAlias alias : PRESENCE_ALIASES) {
            boolean lacks = hasPattern(lower, LACKS_PREFIX_ZH, alias.term)
                    || hasPattern(lower, LACKS_PREFIX_EN, alias.term);
            boolean has = hasPattern(lower, HAS_PREFIX_ZH, alias.term)
                    || hasPattern(lower, HAS_PREFIX_EN, alias.term);
            if (lacks) absent.add(alias.field);
            else if (has) present.add(alias.field);
        }
        return new PresenceScan(present, absent, anyPresent, anyAbsent);
    }

    private static boolean hasPattern(String text, String prefix, String term) {
        return Pattern.compile("(?is)" + prefix + "\\s*(?:的)?\\s*(?:一个|有效的?|a|an|the)?\\s*" + term)
                .matcher(text).find();
    }

    private static boolean isTop(String residual) {
        return TOP_BEFORE.matcher(residual).find()
                || TOP_AFTER.matcher(residual).find()
                || TOP_ENGLISH.matcher(residual).find();
    }

    private static boolean isRecent(String residual) {
        return RECENT_BEFORE.matcher(residual).find()
                || RECENT_AFTER.matcher(residual).find()
                || RECENT_ENGLISH.matcher(residual).find();
    }

    private static boolean isCountOnly(String q, String lower) {
        String withoutPunctuation = q.replaceAll("[\\s?？!！。.]+$", "");
        if (TOTAL_COUNT_ZH.matcher(withoutPunctuation.trim()).matches()) return true;
        String lowerWithoutPunctuation = lower.replaceAll("[\\s?？!！。.]+$", "").trim();
        if (TOTAL_COUNT_EN.matcher(lowerWithoutPunctuation).matches()) return true;
        String zhRest = withoutPunctuation;
        if (COUNT_PREFIX_ZH.matcher(zhRest).find()) {
            String remainder = COUNT_PREFIX_ZH.matcher(zhRest).replaceFirst("").trim();
            if (remainder.isEmpty() || COUNT_SUFFIX.matcher(remainder).matches()) return true;
        }
        String enRest = lower.replaceAll("[\\s?？!！。.]+$", "");
        Matcher en = COUNT_PREFIX_EN.matcher(enRest);
        if (en.find()) {
            String remainder = enRest.substring(en.end()).trim();
            remainder = remainder.replaceFirst("^(?:do\\s+we\\s+(?:currently\\s+)?have|are\\s+there|in\\s+total|altogether)\\s*", "").trim();
            remainder = remainder.replaceFirst("\\s+(?:in\\s+total|altogether)$", "").trim();
            if (remainder.isEmpty() || COUNT_SUFFIX.matcher(remainder).matches()) return true;
        }
        return false;
    }

    private static Integer parseLimit(String residual) {
        Matcher first = LIMIT_AFTER_TOP.matcher(residual);
        if (first.find()) {
            String token = first.group(1) != null ? first.group(1) : first.group(2);
            Integer value = parseNumber(token);
            if (value != null && value > 0) return value;
        }
        Matcher second = LIMIT_BEFORE_CUSTOMER.matcher(residual);
        if (second.find()) {
            String token = second.group(1) != null ? second.group(1) : second.group(2);
            try {
                int value = Integer.parseInt(token);
                if (value > 0) return value;
            } catch (NumberFormatException ignored) {
                // not a numeric limit
            }
        }
        return null;
    }

    private static CustomerDirectoryQuestion.Period parsePeriod(String residual) {
        if (residual == null || residual.isBlank()) return null;
        Matcher zh = DAYS_ZH.matcher(residual);
        if (zh.find()) {
            Integer amount = parseNumber(zh.group(1));
            if (amount != null && amount > 0) {
                String unit = zh.group(2);
                if (unit.equals("天") || unit.equals("日")) {
                    return new CustomerDirectoryQuestion.Period(CustomerDirectoryQuestion.PeriodKind.LAST_DAYS, amount);
                }
                if (unit.equals("周") || unit.equals("星期")) {
                    return new CustomerDirectoryQuestion.Period(CustomerDirectoryQuestion.PeriodKind.LAST_WEEKS, amount);
                }
                if (unit.equals("年")) {
                    return new CustomerDirectoryQuestion.Period(CustomerDirectoryQuestion.PeriodKind.LAST_MONTHS, amount * 12);
                }
                return new CustomerDirectoryQuestion.Period(CustomerDirectoryQuestion.PeriodKind.LAST_MONTHS, amount);
            }
        }
        Matcher en = DAYS_EN.matcher(residual);
        if (en.find()) {
            try {
                int amount = Integer.parseInt(en.group(1));
                if (amount > 0) {
                    String unit = en.group(2).toLowerCase(Locale.ROOT);
                    if (unit.startsWith("day")) {
                        return new CustomerDirectoryQuestion.Period(CustomerDirectoryQuestion.PeriodKind.LAST_DAYS, amount);
                    }
                    if (unit.startsWith("week")) {
                        return new CustomerDirectoryQuestion.Period(CustomerDirectoryQuestion.PeriodKind.LAST_WEEKS, amount);
                    }
                    if (unit.startsWith("month")) {
                        return new CustomerDirectoryQuestion.Period(CustomerDirectoryQuestion.PeriodKind.LAST_MONTHS, amount);
                    }
                    return new CustomerDirectoryQuestion.Period(CustomerDirectoryQuestion.PeriodKind.LAST_MONTHS, amount * 12);
                }
            } catch (NumberFormatException ignored) {
                // not a numeric period
            }
        }
        String lower = residual.toLowerCase(Locale.ROOT);
        if (lower.matches("(?s).*(?:今天|今日|today).*")) {
            return CustomerDirectoryQuestion.Period.of(CustomerDirectoryQuestion.PeriodKind.TODAY);
        }
        if (lower.matches("(?s).*(?:昨天|昨日|yesterday).*")) {
            return CustomerDirectoryQuestion.Period.of(CustomerDirectoryQuestion.PeriodKind.YESTERDAY);
        }
        if (lower.matches("(?s).*(?:上个月|上月|last\\s+month|previous\\s+month).*")) {
            return CustomerDirectoryQuestion.Period.of(CustomerDirectoryQuestion.PeriodKind.LAST_MONTH);
        }
        if (lower.matches("(?s).*(?:本月|这个月|当月|this\\s+month).*")) {
            return CustomerDirectoryQuestion.Period.of(CustomerDirectoryQuestion.PeriodKind.THIS_MONTH);
        }
        if (lower.matches("(?s).*(?:今年|本年度|本年|this\\s+year).*")) {
            return CustomerDirectoryQuestion.Period.of(CustomerDirectoryQuestion.PeriodKind.THIS_YEAR);
        }
        if (lower.matches("(?s).*(?:去年|上一年|last\\s+year).*")) {
            return CustomerDirectoryQuestion.Period.of(CustomerDirectoryQuestion.PeriodKind.LAST_YEAR);
        }
        if (lower.matches("(?s).*(?:最近|近|过去)?\\s*半年.*")) {
            return new CustomerDirectoryQuestion.Period(CustomerDirectoryQuestion.PeriodKind.LAST_MONTHS, 6);
        }
        if (lower.matches("(?s).*(?:最近|近|过去)?\\s*一年.*")) {
            return new CustomerDirectoryQuestion.Period(CustomerDirectoryQuestion.PeriodKind.LAST_MONTHS, 12);
        }
        if (lower.matches("(?s).*\\blast\\s+week\\b.*")) {
            return new CustomerDirectoryQuestion.Period(CustomerDirectoryQuestion.PeriodKind.LAST_DAYS, 7);
        }
        return null;
    }

    private static String extractSpecificCandidate(String q, FieldScan scan, boolean fullProfile,
                                                   boolean aggregateMode) {
        if (aggregateMode) return null;
        int trigger = scan.firstStart;
        if (fullProfile) {
            Matcher full = FULL_PROFILE.matcher(q);
            if (full.find() && (trigger < 0 || full.start() < trigger)) trigger = full.start();
        }
        if (trigger <= 0) return null;
        return cleanCustomerNameCandidate(q.substring(0, trigger));
    }

    /** Normalise the text before a field/history trigger into a customer search value. */
    static String cleanCustomerNameCandidate(String raw) {
        if (raw == null) return null;
        String candidate = truncateAtClauseBreak(raw).trim();
        candidate = candidate.replaceAll("[，,。.!！？?：:；;\\s]+$", "").trim();
        candidate = POSSESSIVE_TAIL.matcher(candidate).replaceFirst("").trim();
        String previous;
        do {
            previous = candidate;
            candidate = LEADING_POLITE_OR_VERB.matcher(candidate).replaceFirst("").trim();
            candidate = LEADING_ARTICLE.matcher(candidate).replaceFirst("").trim();
            candidate = LEADING_CUSTOMER.matcher(candidate).replaceFirst("").trim();
            candidate = POSSESSIVE_TAIL.matcher(candidate).replaceFirst("").trim();
        } while (!candidate.equals(previous));
        candidate = TRAILING_AUXILIARY.matcher(candidate).replaceFirst("").trim();
        candidate = POSSESSIVE_TAIL.matcher(candidate).replaceFirst("").trim();
        if (candidate.isBlank() || candidate.length() > 60) return null;
        if (ONLY_PRONOUN.matcher(candidate).matches()) return null;
        if (NON_NAME_FRAGMENT.matcher(candidate).find()) return null;
        if (!candidate.matches(".*[\\p{L}\\p{N}].*")) return null;
        return candidate;
    }

    /** "张三，显示他的手机号" — the name is the clause before the first comma. */
    private static String truncateAtClauseBreak(String raw) {
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '，' || c == ',' || c == '。' || c == '；' || c == ';') {
                return i == 0 ? raw : raw.substring(0, i);
            }
        }
        return raw;
    }

    static Integer parseNumber(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String value = raw.trim();
        if (value.chars().allMatch(Character::isDigit)) {
            try {
                return Integer.parseInt(value);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        int total = 0;
        int current = 0;
        boolean any = false;
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            int digit = switch (ch) {
                case '零' -> 0;
                case '一' -> 1;
                case '二', '两' -> 2;
                case '三' -> 3;
                case '四' -> 4;
                case '五' -> 5;
                case '六' -> 6;
                case '七' -> 7;
                case '八' -> 8;
                case '九' -> 9;
                default -> -1;
            };
            if (digit >= 0) {
                current = digit;
                any = true;
                continue;
            }
            if (ch == '十' || ch == '百') {
                int unit = ch == '十' ? 10 : 100;
                total += (current == 0 ? 1 : current) * unit;
                current = 0;
                any = true;
                continue;
            }
            return null;
        }
        return any ? total + current : null;
    }

    private static String normalizeAlias(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    private static List<Alias> buildAliases() {
        List<Alias> list = new ArrayList<>();
        add(list, new String[]{"联系方式", "联系资料", "联系信息", "contact details", "contact detail",
                "contact information", "contact info"}, CustomerField.PHONE, CustomerField.EMAIL,
                CustomerField.ADDRESS, CustomerField.FAX, CustomerField.WEBSITE, CustomerField.TWITTER,
                CustomerField.FACEBOOK);
        add(list, new String[]{"电子邮箱", "电子邮箱地址", "邮箱地址", "邮箱", "邮件地址", "e-mail address",
                "email addresses", "email address", "e-mails", "emails", "e-mail", "email"}, CustomerField.EMAIL);
        add(list, new String[]{"手机号码", "手机号", "联系电话", "电话号码", "电话", "手机", "mobile numbers",
                "mobile number", "phone numbers", "phone number", "phone", "mobile", "telephone",
                "cell phone", "cellphone", "contact number", "contact numbers"}, CustomerField.PHONE);
        add(list, new String[]{"收货地址", "送货地址", "配送地址", "账单地址", "通讯地址", "联系地址", "住址", "地址",
                "delivery addresses", "delivery address", "billing addresses", "billing address",
                "shipping addresses", "shipping address", "addresses", "address"}, CustomerField.ADDRESS);
        add(list, new String[]{"传真号码", "传真", "fax"}, CustomerField.FAX);
        add(list, new String[]{"website", "web site", "网站", "网址", "官网"}, CustomerField.WEBSITE);
        add(list, new String[]{"twitter", "推特"}, CustomerField.TWITTER);
        add(list, new String[]{"facebook", "脸书"}, CustomerField.FACEBOOK);
        add(list, new String[]{"客户编号", "客户代码", "客户号", "customer code", "customer number", "编号", "代码", "code"},
                CustomerField.CODE);
        add(list, new String[]{"公司名称", "公司名", "公司", "company name", "company"}, CustomerField.COMPANY);
        add(list, new String[]{"商业编号", "商业号码", "business number", "abn", "acn"}, CustomerField.BUSINESS_NUMBER);
        add(list, new String[]{"出生日期", "生日", "birthday", "date of birth", "dob"}, CustomerField.BIRTHDAY);
        add(list, new String[]{"性别", "gender"}, CustomerField.GENDER);
        add(list, new String[]{"客户分组", "会员等级", "会员级别", "客户组", "分组", "customer group",
                "membership level", "membership tier", "group", "tier"}, CustomerField.CUSTOMER_GROUP);
        add(list, new String[]{"价目表", "价格表", "price list", "pricing tier"}, CustomerField.PRICE_LIST);
        add(list, new String[]{"启用积分", "积分功能", "loyalty enabled"}, CustomerField.LOYALTY_ENABLED);
        add(list, new String[]{"积分比例", "积分率", "积分倍率", "loyalty rate"}, CustomerField.LOYALTY_RATE);
        add(list, new String[]{"积分余额", "会员积分", "积分", "loyalty points", "points balance", "points"},
                CustomerField.LOYALTY_POINTS);
        add(list, new String[]{"信用额度", "账户额度", "account limit", "credit limit"}, CustomerField.ACCOUNT_LIMIT);
        add(list, new String[]{"当前欠款", "欠款金额", "账户余额", "当前余额", "余额", "欠款", "欠账",
                "outstanding balance", "account balance", "current owing", "amount owing", "owing", "balance"},
                CustomerField.CURRENT_OWING);
        add(list, new String[]{"营销邮件订阅", "营销邮件", "市场邮件", "allow marketing emails", "marketing emails",
                "marketing email", "marketing opt in"}, CustomerField.ALLOW_MARKETING_EMAILS);
        add(list, new String[]{"发票留言", "发票说明", "invoice message", "invoice note"}, CustomerField.INVOICE_MESSAGE);
        add(list, new String[]{"备注信息", "备注", "注释", "notes", "note", "comments", "comment"}, CustomerField.COMMENTS);
        add(list, new String[]{"覆盖客户分组", "覆盖分组设置", "override customer group"}, CustomerField.OVERRIDE_CUSTOMER_GROUP);
        add(list, new String[]{"停用促销", "禁用促销", "disable promotions"}, CustomerField.DISABLE_PROMOTIONS);
        add(list, new String[]{"要求订单参考", "要求订单号", "require order reference"}, CustomerField.REQUIRE_ORDER_REFERENCE);
        add(list, new String[]{"创建时间", "注册时间", "加入时间", "created at", "created date", "created"},
                CustomerField.CREATED_AT);
        add(list, new String[]{"更新时间", "最后更新", "last updated", "updated at", "updated"}, CustomerField.UPDATED_AT);
        add(list, new String[]{"购买笔数", "购买次数", "买了几次", "买过几次", "订单数量", "订单数", "order count",
                "number of orders", "number of purchases", "purchase count", "completed orders", "orders"},
                CustomerField.ORDER_COUNT);
        add(list, new String[]{"消费金额", "消费总额", "总消费", "总花费", "累计消费", "花了多少钱", "花费金额",
                "购买金额", "total spent", "total spend", "lifetime value", "total purchase amount", "spend amount"},
                CustomerField.TOTAL_SPENT);
        add(list, new String[]{"最近购买时间", "最后购买时间", "上次购买时间", "最近一次购买", "上次购买", "最后购买",
                "最近购买日期", "most recent purchase", "last purchase date", "last purchased", "last purchase",
                "last bought", "latest purchase"}, CustomerField.LAST_PURCHASE);
        add(list, new String[]{"客户名称", "customer name", "姓名", "名字", "name"}, CustomerField.NAME);
        add(list, new String[]{"first name", "given name"}, CustomerField.FIRST_NAME);
        add(list, new String[]{"last name", "surname", "family name"}, CustomerField.LAST_NAME);
        return List.copyOf(list);
    }

    private static void add(List<Alias> list, String[] aliases, CustomerField... fields) {
        EnumSet<CustomerField> mapped = EnumSet.noneOf(CustomerField.class);
        mapped.addAll(List.of(fields));
        for (String alias : aliases) list.add(new Alias(alias, EnumSet.copyOf(mapped)));
    }

    private record Alias(String text, EnumSet<CustomerField> fields) {}
    private record FieldScan(EnumSet<CustomerField> fields, int firstStart, String masked) {}
    private record PresenceAlias(CustomerField field, String term) {}
    private record PresenceScan(EnumSet<CustomerField> present, EnumSet<CustomerField> absent,
                                boolean anyContactPresent, boolean anyContactAbsent) {
        boolean any() {
            return anyContactPresent || anyContactAbsent || !present.isEmpty() || !absent.isEmpty();
        }
    }
}
