package com.orithos.modules.integration.connector;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConnectorAdapterCatalogTest {
    @Test
    void loadsGenericPortalManifest() {
        ConnectorAdapterCatalog catalog = new ConnectorAdapterCatalog(new ObjectMapper());

        JsonNode adapter = catalog.find("generic-portal").orElseThrow();

        assertTrue(catalog.datasetKeys(adapter).containsAll(List.of("products", "inventory", "sales")));
        assertEquals(List.of("http-session", "browser-session"), catalog.strategyKeys(adapter));
        List<Map<String, Object>> manifest = catalog.manifest();
        assertFalse(manifest.isEmpty());
    }
}
