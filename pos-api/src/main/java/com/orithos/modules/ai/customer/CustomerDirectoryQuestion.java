package com.orithos.modules.ai.customer;

import java.util.EnumSet;

/** A parsed, read-only customer directory request. It never carries SQL. */
public record CustomerDirectoryQuestion(
        EnumSet<CustomerField> fields,
        Mode mode,
        boolean rankBySpend,
        String search,
        EnumSet<CustomerField> presentFields,
        EnumSet<CustomerField> absentFields,
        boolean anyContactPresent,
        boolean anyContactAbsent,
        Period period,
        int limit,
        boolean countOnly
) {
    public enum Mode { ALL, SPECIFIC, RECENT_BUYERS, TOP_BUYERS }

    public enum PeriodKind { TODAY, YESTERDAY, LAST_DAYS, LAST_WEEKS, LAST_MONTHS,
        THIS_MONTH, LAST_MONTH, THIS_YEAR, LAST_YEAR }

    public record Period(PeriodKind kind, int amount) {
        public Period {
            if (kind == null) throw new IllegalArgumentException("period kind is required");
            if (amount < 0) throw new IllegalArgumentException("period amount must not be negative");
        }

        public static Period of(PeriodKind kind) {
            return new Period(kind, 0);
        }
    }

    public CustomerDirectoryQuestion {
        fields = fields == null || fields.isEmpty()
                ? EnumSet.noneOf(CustomerField.class) : EnumSet.copyOf(fields);
        presentFields = presentFields == null || presentFields.isEmpty()
                ? EnumSet.noneOf(CustomerField.class) : EnumSet.copyOf(presentFields);
        absentFields = absentFields == null || absentFields.isEmpty()
                ? EnumSet.noneOf(CustomerField.class) : EnumSet.copyOf(absentFields);
        mode = mode == null ? Mode.ALL : mode;
        search = search == null || search.isBlank() ? null : search.trim();
        limit = Math.max(1, Math.min(50, limit));
    }

    public boolean fullProfile() {
        return fields.size() == CustomerField.values().length;
    }

    public boolean hasContactPresenceFilter() {
        return anyContactPresent || anyContactAbsent || !presentFields.isEmpty() || !absentFields.isEmpty();
    }
}
