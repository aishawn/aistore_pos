package com.orithos.modules.ai.agent;

import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Converts an untrusted planner proposal into either a bounded report intent
 * plus whitelisted string slots, a clarification, or an unsupported result.
 *
 * <p>There is no free-form parameter map. A model can only fill the slots
 * declared by the selected capability, and limits/dates are parsed here.
 * The existing report pipeline still performs tenant binding, period
 * resolution, SQL guard and metric-level validation.</p>
 */
@Component
public class QueryAgentPlanValidator {
    private static final Pattern ISO_DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    private static final Pattern RELATIVE_DATE_TOKEN = Pattern.compile(
            "(?i)(?:today|yesterday|tomorrow|this[_ -]?week|last[_ -]?week|next[_ -]?week|"
                    + "this[_ -]?month|last[_ -]?month|next[_ -]?month|"
                    + "今天|今日|昨天|昨日|明天|本周|这周|上周|下周|本月|这个月|上月|上个月|下月|下个月)");
    private static final Pattern TIME_MENTION = Pattern.compile(
            "(?i)(?:\\d{4}\\s*[-/.年]\\s*\\d{1,2}(?:\\s*[-/.月]\\s*\\d{1,2}[日号]?)?"
                    + "|\\d{1,2}\\s*月\\s*\\d{1,2}\\s*[日号]?"
                    + "|(?:\\d{1,2}|[一二三四五六七八九十]{1,3})\\s*月份?"
                    + "|今天|今日|昨天|昨日|昨晚|昨夜|前天|大前天|明天|后天|今晚|今早|明早|明晚|本周|这周|这个星期|本星期|上周|上星期|上个星期|下周|下星期|下个星期"
                    + "|本月|这个月|这月|上月|上个月|下个月|下月|今年|本年|去年|上年|前年|明年|最近|近期|过去"
                    + "|(?:上|本|这|下)?(?:个)?(?:周|星期|礼拜)[一二三四五六日天]?"
                    + "|(?:\\d+|[一二两三四五六七八九十百]+)\\s*(?:天|日|周|个月|月)前|前\\s*(?:\\d+|[一二两三四五六七八九十百]+)\\s*(?:天|日|周|个月|月)"
                    + "|近\\s*(?:\\d+|[一二两三四五六七八九十百]+)\\s*(?:天|日|周|个月|月)|过去\\s*(?:\\d+|[一二两三四五六七八九十百]+)\\s*(?:天|日|周|个月|月)"
                    + "|\\b(?:today|yesterday|tomorrow|tonight|this\\s+(?:week|month|quarter|year)"
                    + "|last\\s+(?:week|month|quarter|year)|next\\s+(?:week|month|quarter|year)"
                    + "|(?:last\\s+night|this\\s+morning|yesterday\\s+(?:morning|afternoon|evening))"
                    + "|(?:past|last)\\s+(?:\\d+|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen|eighteen|nineteen|twenty|thirty)\\s+(?:days?|weeks?|months?)"
                    + "|(?:\\d+|one|two|three|four|five|six|seven|eight|nine|ten)\\s+(?:days?|weeks?|months?)\\s+ago|(?:mon|tues|wednes|thurs|fri|satur|sun)day"
                    + "|(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*)\\b"
                    + ")");
    private final CapabilityRegistry registry;

    public QueryAgentPlanValidator(CapabilityRegistry registry) {
        this.registry = registry;
    }

    public Validation validate(QueryAgentDecision decision) {
        if (decision == null) return Validation.invalid("INVALID_PLAN");
        String capabilityId = lower(decision.capability());
        if (capabilityId.isEmpty()) return Validation.invalid("CAPABILITY_NOT_REGISTERED");
        CapabilityDefinition definition = registry.find(capabilityId)
                .filter(CapabilityDefinition::agentExposed)
                .orElse(null);
        if (definition == null) return Validation.invalid("CAPABILITY_NOT_REGISTERED");

        Map<String, String> supplied = new LinkedHashMap<>();
        putIfText(supplied, "from", decision.from());
        putIfText(supplied, "to", decision.to());
        putIfText(supplied, "category", decision.category());
        putIfText(supplied, "query", decision.query());
        putIfText(supplied, "days", decision.days());
        putIfText(supplied, "limit", decision.limit());

        boolean redundantEchoedDays = supplied.containsKey("days")
                && supplied.containsKey("from") && supplied.containsKey("to")
                && !definition.allowedSlots().contains("days");
        for (String key : supplied.keySet()) {
            if (!definition.allowedSlots().contains(key)) {
                if ("days".equals(key) && redundantEchoedDays) continue;
                // Dropping a filter would silently answer a different question
                // (for example storewide average ticket when the user asked for
                // a category). Fail explicit instead.
                return Validation.invalid("FILTER_NOT_SUPPORTED");
            }
        }

        Map<String, String> slots = new LinkedHashMap<>();
        if (supplied.containsKey("from")) {
            String raw = supplied.get("from");
            if (!isRelativeDateToken(raw)) {
                String normalized = normalizeDate(raw);
                if (normalized == null) return Validation.clarify("time");
                slots.put("from", normalized);
            }
        }
        if (supplied.containsKey("to")) {
            String raw = supplied.get("to");
            if (!isRelativeDateToken(raw)) {
                String normalized = normalizeDate(raw);
                if (normalized == null) return Validation.clarify("time");
                slots.put("to", normalized);
            }
        }
        if (slots.containsKey("from") && slots.containsKey("to")) {
            try {
                if (LocalDate.parse(slots.get("from")).isAfter(LocalDate.parse(slots.get("to")))) {
                    return Validation.clarify("time");
                }
            } catch (DateTimeParseException invalid) {
                return Validation.clarify("time");
            }
        }

        if (supplied.containsKey("days") && !redundantEchoedDays) {
            Integer days = parseBoundedInteger(supplied.get("days"), 1, 365);
            if (days == null) return Validation.clarify("time");
            slots.put("days", String.valueOf(days));
        }
        if (supplied.containsKey("limit")) {
            int max = definition.maxLimit() == null ? 50 : definition.maxLimit();
            Integer limit = parseBoundedInteger(supplied.get("limit"), 1, 50);
            if (limit != null) slots.put("limit", String.valueOf(Math.min(limit, max)));
            // A non-numeric hint is ignored; the existing deterministic limit
            // resolver still reads the original question. Numeric hints are
            // clamped to the declared maximum.
        }
        if (supplied.containsKey("category")) {
            slots.put("category", bound(supplied.get("category"), 100));
        }
        if (supplied.containsKey("query")) {
            slots.put("query", bound(supplied.get("query"), 160));
        }

        for (String required : definition.requiredSlots()) {
            String value = slots.get(required);
            if (value == null || value.isBlank()) {
                // Preserve the other fields the model already supplied and we
                // validated. They are not executable until the missing field
                // is filled, but are needed to resume the question faithfully.
                return new Validation(false, definition.id(), slots,
                        missingKind(required), "", definition.requiresPeriod());
            }
        }

        return Validation.valid(definition.id(), slots, definition.requiresPeriod());
    }

    /** Known exposed capability for continuity only; never executable by itself. */
    String tentativeIntent(String capability) {
        return registry.find(capability)
                .filter(CapabilityDefinition::agentExposed)
                .map(CapabilityDefinition::id)
                .orElse("");
    }

    private static final Pattern VAGUE_RECENCY = Pattern.compile(
            "(?i)(?:最近|近期|过去|\\brecent(?:ly)?\\b|\\blately\\b|\\bpast\\b)");
    private static final Pattern EXPLICIT_RECENT_PERIOD = Pattern.compile(
            "(?i)(?:最近|近期|过去|近|前)\\s*的?\\s*(?:\\d+|[一二两三四五六七八九十百半]+)\\s*个?\\s*(?:天|日|周|星期|礼拜|月|季度|年)"
                    + "|(?:recent(?:ly)?|lately|past|last)\\s+(?:\\d+|one|two|three|four|five|six|seven|eight|nine|ten|a|an|few|several)\\s+(?:days?|weeks?|months?|quarters?|years?)"
                    + "|(?:recent(?:ly)?|lately|past|last)\\s+(?:week|month|quarter|year)");

    /**
     * True when the utterance asks for a recent period without stating how far
     * back it reaches (for example "最近" or "recently" on its own). Such
     * wording is vague for a period-bound report: the model must not silently
     * turn it into today's date. "最近 7 天", "过去两周" and "last 7 days" name
     * a period and are not vague.
     */
    public static boolean vagueRecentPeriod(String question) {
        if (question == null || question.isBlank()) return false;
        return VAGUE_RECENCY.matcher(question).find()
                && !EXPLICIT_RECENT_PERIOD.matcher(question).find();
    }

    /** Whether the utterance names any time scope; used only to prevent a silent today default. */
    public static boolean mentionsPeriod(String question, Map<String, String> slots) {
        if (slots != null && (!slots.getOrDefault("from", "").isBlank()
                || !slots.getOrDefault("to", "").isBlank())) {
            return true;
        }
        return question != null && TIME_MENTION.matcher(question).find();
    }

    private static void putIfText(Map<String, String> target, String key, String raw) {
        if (raw == null) return;
        String value = raw.trim();
        if (!value.isEmpty()) target.put(key, value);
    }

    private static String lower(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private static String normalizeDate(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (!ISO_DATE.matcher(value).matches()) return null;
        try {
            return LocalDate.parse(value).toString();
        } catch (DateTimeParseException invalid) {
            return null;
        }
    }

    private static boolean isRelativeDateToken(String raw) {
        // Relative words are resolved from the original question in store time
        // by ReportPeriodResolver. Do not ask the model to do calendar
        // arithmetic or pretend a relative token is an ISO date.
        return raw != null && RELATIVE_DATE_TOKEN.matcher(raw.trim()).matches();
    }

    private static Integer parseBoundedInteger(String raw, int min, int max) {
        if (raw == null) return null;
        String value = raw.trim();
        if (!value.matches("\\d{1,3}")) return null;
        try {
            int parsed = Integer.parseInt(value);
            return Math.max(min, Math.min(max, parsed));
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    private static String bound(String raw, int maxChars) {
        String value = raw == null ? "" : raw.trim();
        return value.length() <= maxChars ? value : value.substring(0, maxChars);
    }

    private static String missingKind(String required) {
        return Map.of(
                "query", "product",
                "from", "time",
                "to", "time",
                "days", "time",
                "category", "category",
                "limit", "general"
        ).getOrDefault(required, "general");
    }

    public record Validation(
            boolean ok,
            String capability,
            Map<String, String> slots,
            String missing,
            String reasonCode,
            boolean requiresPeriod
    ) {
        public Validation {
            capability = capability == null ? "" : capability;
            slots = slots == null ? Map.of() : Map.copyOf(slots);
            missing = missing == null ? "" : missing;
            reasonCode = reasonCode == null ? "" : reasonCode;
        }

        public static Validation valid(String capability, Map<String, String> slots, boolean requiresPeriod) {
            return new Validation(true, capability, slots, "", "", requiresPeriod);
        }

        public static Validation clarify(String missing) {
            return new Validation(false, "", Map.of(), missing, "", false);
        }

        public static Validation invalid(String reasonCode) {
            return new Validation(false, "", Map.of(), "", reasonCode, false);
        }
    }
}
