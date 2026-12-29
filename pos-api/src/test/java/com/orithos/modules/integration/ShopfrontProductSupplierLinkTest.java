package com.orithos.modules.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class ShopfrontProductSupplierLinkTest {
    @Test
    void linksOnlySupplierListEntriesButStillTracksCoreSupplier() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        var controller = new ShopfrontIntegrationController(mock(JdbcTemplate.class), mapper, "token", true, true);
        Object batch = newBatch();
        @SuppressWarnings("unchecked")
        Map<String, Long> mappings = (Map<String, Long>) readField(batch, "supplierMappings");
        mappings.putAll(Map.of("supplier-core", 101L, "supplier-last", 202L));

        JsonNode item = mapper.readTree("""
                {
                  "suppliers": [{"id": "supplier-core", "code": "CORE-1", "minimumOrderQuantity": 2}],
                  "coreSupplier": {"id": "supplier-core"},
                  "lastSupplier": {"id": "supplier-last"}
                }
                """);
        invokeCollect(controller, batch, item, 42L, "skr", 87L);

        @SuppressWarnings("unchecked")
        Map<String, Object[]> links = (Map<String, Object[]>) readField(batch, "supplierLinks");
        @SuppressWarnings("unchecked")
        Map<Long, Long> coreByProduct = (Map<Long, Long>) readField(batch, "coreSupplierByProduct");

        assertEquals(1, links.size());
        assertTrue(links.containsKey("42:101"));
        assertFalse(links.containsKey("42:202"));
        assertEquals(101L, coreByProduct.get(42L));
    }

    @Test
    void fallsBackCoreSupplierToLastSupplierWithoutCreatingSupplierLink() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        var controller = new ShopfrontIntegrationController(mock(JdbcTemplate.class), mapper, "token", true, true);
        Object batch = newBatch();
        @SuppressWarnings("unchecked")
        Map<String, Long> mappings = (Map<String, Long>) readField(batch, "supplierMappings");
        mappings.put("supplier-last", 202L);

        JsonNode item = mapper.readTree("""
                {
                  "suppliers": [],
                  "lastSupplier": {"id": "supplier-last"}
                }
                """);
        invokeCollect(controller, batch, item, 43L, "skr", 87L);

        @SuppressWarnings("unchecked")
        Map<String, Object[]> links = (Map<String, Object[]>) readField(batch, "supplierLinks");
        @SuppressWarnings("unchecked")
        Map<Long, Long> coreByProduct = (Map<Long, Long>) readField(batch, "coreSupplierByProduct");

        assertTrue(links.isEmpty());
        assertEquals(202L, coreByProduct.get(43L));
    }

    private static Object newBatch() throws Exception {
        Class<?> batchType = Class.forName(
                "com.orithos.modules.integration.ShopfrontIntegrationController$ProductImportBatch");
        Constructor<?> constructor = batchType.getDeclaredConstructor();
        constructor.setAccessible(true);
        return constructor.newInstance();
    }

    private static Object readField(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static void invokeCollect(ShopfrontIntegrationController controller, Object batch, JsonNode item,
                                      long productId, String store, long outletId) throws Exception {
        Class<?> batchType = batch.getClass();
        Method collect = ShopfrontIntegrationController.class.getDeclaredMethod(
                "collectProductSuppliers", long.class, JsonNode.class, String.class, long.class, batchType);
        collect.setAccessible(true);
        collect.invoke(controller, productId, item, store, outletId, batch);
    }
}
