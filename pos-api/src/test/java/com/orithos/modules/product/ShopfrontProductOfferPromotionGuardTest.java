package com.orithos.modules.product;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShopfrontProductOfferPromotionGuardTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Instant NOW = Instant.parse("2026-12-31T00:00:00Z");

    @Test
    void activePromotionIncludesNamedProductsAndRespectsExclusionsAndOutlets() throws Exception {
        JsonNode promotions = JSON.readTree("""
                [
                  {
                    "id": "p1", "name": "Weekend Sale", "active": true,
                    "start": "2026-12-30T00:00:00Z", "end": "2027-01-02T00:00:00Z",
                    "outlets": [{"id": "O1"}],
                    "criteria": [
                      {"items": [{"exclude": false, "item": {"__typename": "Product", "id": "P1"}}]},
                      {"items": [{"exclude": false, "item": {"__typename": "Product", "id": "P3"}},
                                 {"exclude": true, "item": {"__typename": "Product", "id": "P3"}}]}
                    ]
                  },
                  {
                    "id": "p2", "name": "Excluded Product", "active": true,
                    "start": "2026-12-30T00:00:00Z", "end": "2027-01-02T00:00:00Z",
                    "outlets": [{"id": "O1"}],
                    "criteria": [
                      {"items": [{"exclude": true, "item": {"__typename": "Product", "id": "P2"}}]}
                    ]
                  },
                  {
                    "id": "p3", "name": "Inactive Sale", "active": false,
                    "start": "2026-12-30T00:00:00Z", "end": "2027-01-02T00:00:00Z",
                    "outlets": [{"id": "O1"}],
                    "criteria": [
                      {"items": [{"exclude": false, "item": {"__typename": "Product", "id": "P2"}}]}
                    ]
                  },
                  {
                    "id": "p4", "name": "Expired Sale", "active": true,
                    "start": "2026-12-01T00:00:00Z", "end": "2026-12-20T00:00:00Z",
                    "outlets": [{"id": "O1"}],
                    "criteria": [
                      {"items": [{"exclude": false, "item": {"__typename": "Product", "id": "P4"}}]}
                    ]
                  },
                  {
                    "id": "p5", "name": "Other Outlet Sale", "active": true,
                    "start": "2026-12-30T00:00:00Z", "end": "2027-01-02T00:00:00Z",
                    "outlets": [{"id": "O2"}],
                    "criteria": [
                      {"items": [{"exclude": false, "item": {"__typename": "Product", "id": "P4"}}]}
                    ]
                  }
                ]
                """);
        JsonNode mappings = JSON.readTree("""
                [
                  {"id": 1, "source_product_id": "P1", "shopfront_outlet": "O1"},
                  {"id": 2, "source_product_id": "P2", "shopfront_outlet": "O1"},
                  {"id": 3, "source_product_id": "P3", "shopfront_outlet": "O1"},
                  {"id": 4, "source_product_id": "P4", "shopfront_outlet": "O1"}
                ]
                """);

        Map<Long, String> active = ShopfrontProductOfferService.activePromotions(promotions, mappings, NOW);

        assertEquals(Map.of(1L, "Weekend Sale"), active);
        assertFalse(active.containsKey(2L));
        assertFalse(active.containsKey(3L));
        assertFalse(active.containsKey(4L));
    }

    @Test
    void malformedPromotionDateFailsClosedAndNonProductItemsAreIgnored() throws Exception {
        JsonNode malformed = JSON.readTree("""
                [{"id": "bad", "name": "Bad", "active": true, "start": "not-a-date",
                  "outlets": [{"id": "O1"}],
                  "criteria": [{"items": [{"exclude": false,
                    "item": {"__typename": "Product", "id": "P1"}}]}]}]
                """);
        JsonNode mappings = JSON.readTree("""
                [{"id": 1, "source_product_id": "P1", "shopfront_outlet": "O1"}]
                """);
        assertThrows(IllegalStateException.class,
                () -> ShopfrontProductOfferService.activePromotions(malformed, mappings, NOW));

        JsonNode nonProduct = JSON.readTree("""
                [{"id": "p1", "name": "Category Sale", "active": true,
                  "start": "2026-12-30T00:00:00Z", "end": "2027-01-02T00:00:00Z",
                  "outlets": [{"id": "O1"}],
                  "criteria": [{"items": [{"exclude": false,
                    "item": {"__typename": "Category", "id": "P1"}}]}]}]
                """);
        assertTrue(ShopfrontProductOfferService.activePromotions(nonProduct, mappings, NOW).isEmpty());
    }
}
