package com.orithos.modules.ai.customer;

/** A customer-level metric summary question. */
public record CustomerValueQuestion(Focus focus, CustomerDirectoryQuestion.Period period) {
    public enum Focus { AVERAGE_SPEND, REPEAT_RATE, PURCHASE_FREQUENCY }

    public CustomerValueQuestion {
        if (focus == null) throw new IllegalArgumentException("focus is required");
    }
}
