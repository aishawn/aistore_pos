package com.orithos.modules.ai.customer;

import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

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
        boolean countOnly,
        boolean projectionOnly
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
        return fields.equals(CustomerField.allFields());
    }

    public boolean hasContactPresenceFilter() {
        return anyContactPresent || anyContactAbsent || !presentFields.isEmpty() || !absentFields.isEmpty();
    }

    /**
     * Structured, non-SQL conversation state for the next turn's follow-up.
     * Only allow-listed enum/boolean/number values plus the already-parsed
     * search text leave the turn; stored values are re-validated on read.
     */
    public Map<String, String> toSlots() {
        Map<String, String> slots = new LinkedHashMap<>();
        slots.put("customer_mode", mode.name());
        slots.put("customer_fields", joinFields(fields));
        slots.put("customer_rank_by_spend", Boolean.toString(rankBySpend));
        if (search != null) slots.put("customer_search", search);
        slots.put("customer_present_fields", joinFields(presentFields));
        slots.put("customer_absent_fields", joinFields(absentFields));
        slots.put("customer_any_contact_present", Boolean.toString(anyContactPresent));
        slots.put("customer_any_contact_absent", Boolean.toString(anyContactAbsent));
        if (period != null) {
            slots.put("customer_period_kind", period.kind().name());
            slots.put("customer_period_amount", Integer.toString(period.amount()));
        }
        slots.put("customer_limit", Integer.toString(limit));
        slots.put("customer_count_only", Boolean.toString(countOnly));
        slots.put("customer_projection_only", Boolean.toString(projectionOnly));
        return slots;
    }

    /** Rebuilds the previous customer query; malformed state is ignored (fail closed). */
    public static Optional<CustomerDirectoryQuestion> fromSlots(Map<String, String> slots) {
        if (slots == null || slots.get("customer_mode") == null) return Optional.empty();
        try {
            Mode mode = Mode.valueOf(slots.get("customer_mode"));
            Period period = null;
            String periodKind = slots.get("customer_period_kind");
            if (periodKind != null && !periodKind.isBlank()) {
                int amount = parseInt(slots.get("customer_period_amount"));
                period = new Period(PeriodKind.valueOf(periodKind), Math.max(0, amount));
            }
            int limit = parseInt(slots.get("customer_limit"));
            return Optional.of(new CustomerDirectoryQuestion(
                    parseFields(slots.get("customer_fields")),
                    mode,
                    Boolean.parseBoolean(slots.get("customer_rank_by_spend")),
                    slots.get("customer_search"),
                    parseFields(slots.get("customer_present_fields")),
                    parseFields(slots.get("customer_absent_fields")),
                    Boolean.parseBoolean(slots.get("customer_any_contact_present")),
                    Boolean.parseBoolean(slots.get("customer_any_contact_absent")),
                    period,
                    limit <= 0 ? 50 : limit,
                    Boolean.parseBoolean(slots.get("customer_count_only")),
                    Boolean.parseBoolean(slots.get("customer_projection_only"))));
        } catch (IllegalArgumentException invalid) {
            return Optional.empty();
        }
    }

    private static String joinFields(EnumSet<CustomerField> fields) {
        return fields.stream().map(Enum::name).collect(Collectors.joining(","));
    }

    private static EnumSet<CustomerField> parseFields(String raw) {
        EnumSet<CustomerField> fields = EnumSet.noneOf(CustomerField.class);
        if (raw == null || raw.isBlank()) return fields;
        for (String token : raw.split(",")) {
            String name = token.trim();
            if (name.isEmpty()) continue;
            fields.add(CustomerField.valueOf(name));
        }
        return fields;
    }

    private static int parseInt(String raw) {
        if (raw == null || raw.isBlank()) return 0;
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException invalid) {
            return 0;
        }
    }
}
