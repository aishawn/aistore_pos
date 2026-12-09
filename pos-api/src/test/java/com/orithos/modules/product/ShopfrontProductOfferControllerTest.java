package com.orithos.modules.product;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ShopfrontProductOfferControllerTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void ignoresExpiredAndFutureSnapshotsForCheckout() throws Exception {
        var snapshot = json.readTree("""
                [{"name":"No end date","active":true,"customerGroups":[],"outlets":[{"id":"shop"}],
                  "criteria":[{"type":"SELL_TOTAL","quantityType":"EXACT","buyAmountType":"QUANTITY",
                  "buyAmount":1,"discountAmount":6,"items":[{"item":{"__typename":"Product","id":"sku"}}]}]}]
                """);
        var now = Instant.parse("2026-11-23T02:30:00Z");
        var cutoff = now.minusSeconds(7200);
        assertEquals(1, ShopfrontProductOfferService.matchingOffers(snapshot, "sku", "shop", cutoff, now, true).size());
        assertEquals(List.of(), ShopfrontProductOfferService.matchingOffers(snapshot, "sku", "shop", cutoff.minusSeconds(1), now, true));
        assertEquals(List.of(), ShopfrontProductOfferService.matchingOffers(snapshot, "sku", "shop", now.plusSeconds(1), now, true));
        assertEquals(1, ShopfrontProductOfferService.matchingOffers(snapshot, "sku", "shop", cutoff.minusSeconds(1), now).size());
    }

    @Test
    void reportsOnlyApplicableFixedTotalOffersAndHonoursOffsetDates() throws Exception {
        var promotion = (ObjectNode) json.readTree("""
                {"name":"Two for six","active":true,"start":"2026-11-23T13:00:00+1100",
                 "end":"2026-11-23T14:00:00+1100","customerGroups":[],"outlets":[{"id":"shop"}],
                 "criteria":[{"type":"SELL_TOTAL","quantityType":"EXACT","buyAmountType":"QUANTITY",
                 "buyAmount":2,"discountAmount":6,"items":[{"item":{"__typename":"Product","id":"sku"}}]}]}
                """);
        var snapshot = json.createArrayNode().add(promotion);
        snapshot.add(promotion.deepCopy().put("end", "2026-11-23T13:00:00+1100"));
        snapshot.add(promotion.deepCopy().put("start", "2026-11-23T14:00:00+1100"));
        snapshot.add(promotion.deepCopy().put("end", "bad-date"));
        snapshot.add(promotion.deepCopy().put("mixCriteria", true));
        var scheduledOffer = promotion.deepCopy();
        scheduledOffer.putObject("schedule");
        snapshot.add(scheduledOffer);
        var customerOffer = promotion.deepCopy();
        customerOffer.putArray("customerGroups").addObject().put("id", "members");
        snapshot.add(customerOffer);
        var now = Instant.parse("2026-11-23T02:30:00Z");

        assertEquals(List.of(new ShopfrontProductOfferService.Offer("Two for six", new BigDecimal("2"),
                        new BigDecimal("6"), Instant.parse("2026-11-23T02:00:00Z"),
                        Instant.parse("2026-11-23T03:00:00Z"), now)),
                ShopfrontProductOfferService.matchingOffers(snapshot, "sku", "shop", now, now));
        assertEquals(List.of(), ShopfrontProductOfferService.matchingOffers(snapshot, "other-sku", "shop", now, now));
        assertEquals(List.of(), ShopfrontProductOfferService.matchingOffers(snapshot, "sku", "other-shop", now, now));
    }

    @Test
    void singleItemIndexMatchesTheFullPromotionScan() throws Exception {
        var snapshot = json.readTree("""
                [
                  {"name":"Bottle special","active":true,"customerGroups":[],"outlets":[{"id":"shop"}],
                   "criteria":[{"type":"SELL_TOTAL","quantityType":"EXACT","buyAmountType":"QUANTITY",
                   "buyAmount":1,"discountAmount":18,"items":[{"item":{"__typename":"Product","id":"sku"}}]}]},
                  {"name":"Two bottle deal","active":true,"customerGroups":[],"outlets":[{"id":"shop"}],
                   "criteria":[{"type":"SELL_TOTAL","quantityType":"EXACT","buyAmountType":"QUANTITY",
                   "buyAmount":2,"discountAmount":30,"items":[{"item":{"__typename":"Product","id":"sku"}}]}]},
                  {"name":"Other product","active":true,"customerGroups":[],"outlets":[{"id":"shop"}],
                   "criteria":[{"type":"SELL_TOTAL","quantityType":"EXACT","buyAmountType":"QUANTITY",
                   "buyAmount":1,"discountAmount":9,"items":[{"item":{"__typename":"Product","id":"other"}}]}]}
                ]
                """);
        var now = Instant.parse("2026-11-23T02:30:00Z");
        var index = ShopfrontProductOfferService.indexSingleItemPromotions(snapshot);

        assertEquals(
                ShopfrontProductOfferService.matchingOffers(snapshot, "sku", "shop", now, now),
                ShopfrontProductOfferService.matchingOffers(index.getOrDefault("sku", List.of()),
                        "sku", "shop", now, now, false));
    }
}
