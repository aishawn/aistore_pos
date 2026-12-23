package com.orithos.modules.order;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrderMapperLinesTotalTest {

    @Test
    void shopfrontLineTotalsConvertUnitQuantityToCasesBeforeApplyingCaseCost() throws IOException {
        String mapperXml;
        try (var stream = getClass().getClassLoader().getResourceAsStream("mapper/OrderMapper.xml")) {
            if (stream == null) throw new IOException("OrderMapper.xml not found on classpath");
            mapperXml = new String(stream.readAllBytes(), StandardCharsets.UTF_8).replaceAll("\\s+", " ");
        }

        // Shopfront imports ordered_quantity in units (for example 24 cans) with
        // ordered_cost per case. Multiplying them directly inflated the "line total"
        // warning by the pack size. Native purchase orders keep their existing case-based math.
        assertTrue(mapperXml.contains("WHEN po.entered_as = 'SHOPFRONT' AND COALESCE(op.case_quantity, 0) > 0"));
        assertTrue(mapperXml.contains("THEN ROUND(COALESCE(op.ordered_cost, 0) * COALESCE(op.ordered_quantity, 0) / op.case_quantity, 4)"));
        assertTrue(mapperXml.contains("ELSE COALESCE(op.ordered_cost, 0) * COALESCE(op.ordered_quantity, 0)"));
        assertFalse(mapperXml.contains("SUM(COALESCE(op.ordered_cost, 0) * COALESCE(op.ordered_quantity, 0)), 0)"));
    }
}
