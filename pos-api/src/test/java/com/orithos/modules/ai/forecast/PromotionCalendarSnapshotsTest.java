package com.orithos.modules.ai.forecast;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PromotionCalendarSnapshotsTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void retainsOnlyModellingMechanicsAndNormalisesOffsets() throws Exception {
        JsonNode source = MAPPER.readTree("""
                [{
                  "id":"promo-1","name":"Summer promotion","active":true,
                  "start":"2026-12-01T14:00:00+0000","end":"2027-01-31T12:59:59+0000",
                  "clientId":"do-not-copy","customerGroups":[{"id":"secret-customer-group"}],
                  "criteria":[
                    {"items":[{"item":{"id":"p1"}},{"item":{"id":"p2"}}],"customerGroups":["ignored"]},
                    {"items":[{"item":{"id":"p3"}}]}
                  ]
                },{
                  "id":"promo-2","name":"Undated promo","active":false
                }]
                """);

        var rows = PromotionCalendarSnapshots.normalize(source);

        assertEquals(2, rows.size());
        var first = rows.get(0);
        assertEquals("promo-1", first.promotionId());
        assertEquals("Summer promotion", first.name());
        assertTrue(first.active());
        assertEquals(Instant.parse("2026-12-01T14:00:00Z"), first.startsAt());
        assertEquals(Instant.parse("2027-01-31T12:59:59Z"), first.endsAt());
        assertEquals(2, first.criteriaCount());
        assertEquals(3, first.itemCount());
        assertFalse(rows.get(1).active());
        assertNull(rows.get(1).startsAt());
        assertNull(rows.get(1).endsAt());
        assertEquals(0, rows.get(1).criteriaCount());
        assertEquals(0, rows.get(1).itemCount());
        // The record deliberately has no raw payload, client or customer field.
        assertEquals(7, PromotionCalendarSnapshots.Row.class.getRecordComponents().length);
    }

    @Test
    void skipsMissingIdentitiesDeduplicatesLastRowAndTreatsBadDatesAsUnknown() throws Exception {
        JsonNode source = MAPPER.readTree("""
                [
                  {"id":"","name":"No id"},
                  {"id":"p1","name":"First","active":false,"start":"not-a-date"},
                  {"id":"p1","name":"Second","active":true,"start":"2026-12-22T00:00:00+10:00","end":null}
                ]
                """);

        var rows = PromotionCalendarSnapshots.normalize(source);

        assertEquals(1, rows.size());
        assertEquals("Second", rows.getFirst().name());
        assertTrue(rows.getFirst().active());
        assertEquals(Instant.parse("2026-12-21T14:00:00Z"), rows.getFirst().startsAt());
        assertNull(rows.getFirst().endsAt());
        assertTrue(PromotionCalendarSnapshots.normalize(null).isEmpty());
    }
}
