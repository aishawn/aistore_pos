package com.orithos.modules.ai.customer;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/** Small deterministic parser for aggregate customer-value questions. */
public final class CustomerValueQuestionParser {

    private static final Pattern AVERAGE_SPEND = Pattern.compile(
            "(?is)(?:各位|每位|每个|每名)?(?:客户|顾客|用户|会员|消费者|买家)(?:的)?(?:平均|人均|户均).{0,12}"
                    + "(?:消费|花费|支出|购买金额|消费金额|消费额|贡献)|"
                    + "(?:平均|人均|户均)(?:每位|每个|每名)?(?:客户|顾客|用户|会员|消费者|买家).{0,12}"
                    + "(?:消费|花费|支出|购买金额|消费金额|贡献)|人均消费|户均消费|"
                    + "average\\s+(?:customer\\s+)?(?:spend|spending|revenue|sales|value)|average\\s+spend\\s+per\\s+customer|"
                    + "per[- ]customer\\s+average|average\\s+customer\\s+(?:value|spend)");

    private static final Pattern REPEAT_RATE = Pattern.compile(
            "(?is)复购率|复购比例|重复购买率|重复消费率|回头客(?:比例|率|占比)|回头率|"
                    + "repeat\\s+(?:purchase\\s+)?rate|repeat\\s+customers?\\s+(?:rate|ratio|share)|repeat\\s+rate");

    private static final Pattern PURCHASE_FREQUENCY = Pattern.compile(
            "(?is)(?:平均|人均|户均).{0,12}(?:购买|消费|下单|买).{0,4}(?:次数|频次|频率|几次|多少次)|"
                    + "(?:购买频率|消费频率|下单频率|购买频次)|"
                    + "(?:customer|purchase|order)\\s+frequency|average\\s+(?:orders?|purchases?)\\s+per\\s+customer|"
                    + "average\\s+purchase\\s+frequency");

    private CustomerValueQuestionParser() {}

    public static Optional<CustomerValueQuestion> parse(String question) {
        if (question == null || question.isBlank()) return Optional.empty();
        String q = question.trim();
        if (AVERAGE_SPEND.matcher(q).find()) {
            return Optional.of(new CustomerValueQuestion(CustomerValueQuestion.Focus.AVERAGE_SPEND,
                    CustomerDirectoryQuestionParser.periodHint(q)));
        }
        if (REPEAT_RATE.matcher(q).find()) {
            return Optional.of(new CustomerValueQuestion(CustomerValueQuestion.Focus.REPEAT_RATE,
                    CustomerDirectoryQuestionParser.periodHint(q)));
        }
        if (PURCHASE_FREQUENCY.matcher(q).find()) {
            return Optional.of(new CustomerValueQuestion(CustomerValueQuestion.Focus.PURCHASE_FREQUENCY,
                    CustomerDirectoryQuestionParser.periodHint(q)));
        }
        return Optional.empty();
    }
}
