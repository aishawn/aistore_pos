package com.orithos.modules.ai.customer;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parses payment/revision history for a specific customer; never a generic ledger dump. */
public final class CustomerHistoryQuestionParser {

    private static final Pattern LOYALTY_LEDGER = Pattern.compile(
            "(?is)(?:积分|会员分).{0,5}(?:流水|变动|变动记录|记录|明细|历史)|"
                    + "\\b(?:points?|loyalty)\\b.{0,12}\\b(?:history|ledger|transactions?|activity)\\b");

    private static final Pattern REVISION_TRIGGER = Pattern.compile(
            "(?is)(?:最近|近期|历史|所有)?\\s*(?:客户)?(?:资料|信息)?\\s*"
                    + "(?:变更|修改|编辑|更改)(?:历史|记录|明细|日志)?|"
                    + "\\b(?:change|modification|audit|revision)\\s+(?:history|log|records?)\\b|"
                    + "\\b(?:recent|latest)?\\s*(?:changes|revisions|modifications)\\b");

    private static final Pattern PAYMENT_TRIGGER = Pattern.compile(
            "(?is)(?:最近|近期|历史|所有)?\\s*(?:付款|支付|收款)(?:记录|明细|历史)|"
                    + "\\b(?:recent\\s+|latest\\s+)?(?:payment\\s+history|payments?|transactions?)\\b");

    private static final Pattern REVISION_DIRECT = Pattern.compile(
            "(?is)(?:谁|who)\\s*(?:改过|修改过|更改过|编辑过|changed)\\s*(?:客户|顾客|用户)?\\s*"
                    + "([^，。！？?的]+?)(?:的|资料|信息|记录)");

    private static final Pattern HISTORY_FOR = Pattern.compile(
            "(?is)\\b(?:payment\\s+history|payments?|change\\s+history|revisions?)\\s+(?:for|of)\\s+(.+?)[?.!]*$");

    private static final Pattern LIMIT = Pattern.compile(
            "(?is)(?:最近|最新|近|latest|last|recent)\\s*(\\d{1,2})\\s*"
                    + "(?:笔|条|单|次|payments?|records?|transactions?|changes?|revisions?)");

    private CustomerHistoryQuestionParser() {}

    public static Optional<CustomerHistoryQuestion> parse(String raw) {
        if (raw == null || raw.isBlank()) return Optional.empty();
        String question = raw.trim().replaceAll("\\s+", " ");
        if (LOYALTY_LEDGER.matcher(question).find()) {
            return Optional.of(new CustomerHistoryQuestion(
                    CustomerHistoryQuestion.Kind.LOYALTY_LEDGER_UNAVAILABLE, null, 20));
        }

        Matcher direct = REVISION_DIRECT.matcher(question);
        if (direct.find()) {
            String customer = CustomerDirectoryQuestionParser.cleanCustomerNameCandidate(direct.group(1));
            if (customer != null) {
                return Optional.of(new CustomerHistoryQuestion(
                        CustomerHistoryQuestion.Kind.REVISIONS, customer, limit(question)));
            }
        }

        int revisionStart = firstStart(REVISION_TRIGGER, question);
        int paymentStart = firstStart(PAYMENT_TRIGGER, question);
        CustomerHistoryQuestion.Kind kind;
        int triggerStart;
        if (revisionStart >= 0 && (paymentStart < 0 || revisionStart <= paymentStart)) {
            kind = CustomerHistoryQuestion.Kind.REVISIONS;
            triggerStart = revisionStart;
        } else if (paymentStart >= 0) {
            kind = CustomerHistoryQuestion.Kind.PAYMENTS;
            triggerStart = paymentStart;
        } else {
            return Optional.empty();
        }

        String candidate = null;
        if (triggerStart > 0) {
            candidate = CustomerDirectoryQuestionParser.cleanCustomerNameCandidate(
                    question.substring(0, triggerStart));
        }
        if (candidate == null) {
            Matcher forMatch = HISTORY_FOR.matcher(question);
            if (forMatch.find()) {
                candidate = CustomerDirectoryQuestionParser.cleanCustomerNameCandidate(forMatch.group(1));
            }
        }
        if (candidate == null || candidate.isBlank()) return Optional.empty();
        String lower = candidate.toLowerCase(Locale.ROOT);
        if (lower.matches(".*\\b(?:customers?|clients?|buyers?|users?|members?|who|which|what|all)\\b.*")) {
            return Optional.empty();
        }
        if (candidate.matches("(?s).*(?:哪些|哪个|哪些客户|所有客户|全部客户|最近客户|客户资料|最近的客户|最近的).*")) {
            return Optional.empty();
        }
        return Optional.of(new CustomerHistoryQuestion(kind, candidate, limit(question)));
    }

    private static int firstStart(Pattern pattern, String question) {
        Matcher matcher = pattern.matcher(question);
        return matcher.find() ? matcher.start() : -1;
    }

    private static int limit(String question) {
        Matcher matcher = LIMIT.matcher(question);
        if (matcher.find()) {
            try {
                return Math.max(1, Math.min(50, Integer.parseInt(matcher.group(1))));
            } catch (NumberFormatException ignored) {
                // default below
            }
        }
        return 20;
    }
}
