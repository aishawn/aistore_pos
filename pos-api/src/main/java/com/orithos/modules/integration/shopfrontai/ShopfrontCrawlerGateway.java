package com.orithos.modules.integration.shopfrontai;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.LocalDate;

/** Narrow server-to-server contract with the existing Shopfront crawler. */
public interface ShopfrontCrawlerGateway {
    void ensureAiStore(String storeKey, String timezone, String shopfrontVendor);

    void saveWebSession(String storeKey, String username, String password);

    JsonNode probeWebSession(String storeKey);

    long triggerSourceOnlySync(String storeKey, LocalDate fromDate, LocalDate toDate,
                               boolean fullInventorySnapshot);

    /** Fetch sales facts only for an already-stocked AI store's historical window. */
    default long triggerSalesOnlySync(String storeKey, LocalDate fromDate, LocalDate toDate) {
        return triggerSourceOnlySync(storeKey, fromDate, toDate, false);
    }

    /**
     * Initial AI-only snapshot: fetch the facts the owner report needs first
     * and defer the optional supplier catalog enrichment.
     */
    default long triggerFastInitialSnapshot(String storeKey, LocalDate fromDate, LocalDate toDate) {
        return triggerSourceOnlySync(storeKey, fromDate, toDate, true);
    }

    JsonNode syncStatus(String storeKey);

    JsonNode exportProducts(String storeKey, int page, int size);

    JsonNode exportInventory(String storeKey);

    JsonNode exportSales(String storeKey, LocalDate fromDate, LocalDate toDate, int page, int size);
}
