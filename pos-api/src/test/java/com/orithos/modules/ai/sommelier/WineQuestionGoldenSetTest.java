package com.orithos.modules.ai.sommelier;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * L1 evaluation: every question category that staff and customers actually use,
 * asserted against the deterministic slot extractor.
 *
 * <p>The golden set is a JSON resource so non-Java reviewers can add cases. A key
 * that is absent means "not asserted"; an explicit null means "must be null",
 * which keeps the file honest about the cases that should stay unconstrained.
 */
class WineQuestionGoldenSetTest {

    private static final Set<String> ALLOWED_KEYS = Set.of(
            "wineType", "budgetMin", "budgetMax", "dryness", "body", "fruitiness", "oak", "tannin",
            "abvMax", "food", "occasion", "clarification");

    @Test
    @SuppressWarnings("unchecked")
    void goldenQuestionsExtractAsDesigned() throws Exception {
        List<Map<String, Object>> cases;
        try (InputStream in = getClass().getResourceAsStream("/sommelier/question-slots.json")) {
            if (in == null) fail("missing resource /sommelier/question-slots.json");
            cases = new ObjectMapper().readValue(in, new TypeReference<>() {});
        }
        assertTrue(cases.size() >= 30, "golden set should cover every question category");

        List<String> failures = new ArrayList<>();
        for (Map<String, Object> item : cases) {
            String id = String.valueOf(item.get("id"));
            String question = item.get("question") == null ? "" : String.valueOf(item.get("question"));
            Map<String, Object> expect = (Map<String, Object>) item.get("expect");
            if (expect == null) {
                failures.add(id + ": missing expect block");
                continue;
            }
            for (String key : expect.keySet()) {
                if (!ALLOWED_KEYS.contains(key)) failures.add(id + ": unknown expectation key " + key);
            }

            WineSlotExtractor.Interpretation interpretation = WineSlotExtractor.interpret(question);
            String gotClarification = interpretation.clarification() == null
                    ? null : interpretation.clarification().code();
            if (expect.containsKey("clarification")
                    && !Objects.equals(expect.get("clarification"), gotClarification)) {
                failures.add(id + ": clarification want=" + expect.get("clarification")
                        + " got=" + gotClarification);
                continue;
            }

            var request = interpretation.request();
            if (expect.containsKey("wineType")) {
                checkText(failures, id, "wineType", expect.get("wineType"), request.wineType());
            }
            checkNumber(failures, id, "dryness", expect, request.dryness());
            checkNumber(failures, id, "body", expect, request.body());
            checkNumber(failures, id, "fruitiness", expect, request.fruitiness());
            checkNumber(failures, id, "oak", expect, request.oak());
            checkNumber(failures, id, "tannin", expect, request.tannin());
            checkNumber(failures, id, "abvMax", expect, request.abvMax());
            checkMoney(failures, id, "budgetMin", expect, request.budgetMin());
            checkMoney(failures, id, "budgetMax", expect, request.budgetMax());
            if (expect.containsKey("food")) {
                List<String> want = ((List<Object>) expect.get("food")).stream().map(String::valueOf).toList();
                if (!want.equals(request.food())) {
                    failures.add(id + ": food want=" + want + " got=" + request.food());
                }
            }
            if (expect.containsKey("occasion")) {
                checkText(failures, id, "occasion", expect.get("occasion"), request.occasion());
            }
        }
        assertTrue(failures.isEmpty(), "golden set mismatches:\n" + String.join("\n", failures));
    }

    private static void checkText(List<String> failures, String id, String field, Object want, String got) {
        String expected = want == null ? null : String.valueOf(want);
        if (!Objects.equals(expected, got)) {
            failures.add(id + ": " + field + " want=" + expected + " got=" + got);
        }
    }

    private static void checkNumber(List<String> failures, String id, String field,
                                    Map<String, Object> expect, Double got) {
        if (!expect.containsKey(field)) return;
        Object raw = expect.get(field);
        Double expected = raw == null ? null : ((Number) raw).doubleValue();
        if (!Objects.equals(expected, got)) {
            failures.add(id + ": " + field + " want=" + expected + " got=" + got);
        }
    }

    private static void checkMoney(List<String> failures, String id, String field,
                                   Map<String, Object> expect, BigDecimal got) {
        if (!expect.containsKey(field)) return;
        Object raw = expect.get(field);
        if (raw == null) {
            if (got != null) failures.add(id + ": " + field + " want=null got=" + got);
            return;
        }
        BigDecimal expected = new BigDecimal(String.valueOf(raw));
        if (got == null || expected.compareTo(got) != 0) {
            failures.add(id + ": " + field + " want=" + expected + " got=" + got);
        }
    }
}
