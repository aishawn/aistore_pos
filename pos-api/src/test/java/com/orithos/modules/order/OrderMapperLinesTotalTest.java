package com.orithos.modules.order;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrderMapperLinesTotalTest {

    @Test
    void shopfrontLineTotalsUseReceivedQuantityAndBaseCostInCases() throws IOException {
        String mapperXml;
        try (var stream = getClass().getClassLoader().getResourceAsStream("mapper/OrderMapper.xml")) {
            if (stream == null) throw new IOException("OrderMapper.xml not found on classpath");
            mapperXml = new String(stream.readAllBytes(), StandardCharsets.UTF_8).replaceAll("\\s+", " ");
        }

        // Shopfront's "Total (inc)" line column is received_quantity / case_quantity
        // multiplied by base_cost. It can differ from the ordered cost: source orders
        // often arrive with ordered_quantity = 0 and the received quantity populated.
        // Native purchase orders keep their existing case-based math.
        assertTrue(mapperXml.contains("WHEN po.entered_as = 'SHOPFRONT' AND COALESCE(op.case_quantity, 0) > 0"));
        assertTrue(mapperXml.contains("THEN ROUND(COALESCE(op.base_cost, 0) * COALESCE(op.received_quantity, 0) / op.case_quantity, 4)"));
        assertTrue(mapperXml.contains("ELSE COALESCE(op.ordered_cost, 0) * COALESCE(op.ordered_quantity, 0)"));
        assertFalse(mapperXml.contains("SUM(COALESCE(op.ordered_cost, 0) * COALESCE(op.ordered_quantity, 0)), 0)"));
    }

    @Test
    void legacyShopfrontDuplicateFilterUsesTheDurableMappingNotBusinessFields() throws IOException {
        String mapperXml;
        try (var stream = getClass().getClassLoader().getResourceAsStream("mapper/OrderMapper.xml")) {
            if (stream == null) throw new IOException("OrderMapper.xml not found on classpath");
            mapperXml = new String(stream.readAllBytes(), StandardCharsets.UTF_8).replaceAll("\\s+", " ");
        }
        int start = mapperXml.indexOf("A pre-mapping import can leave");
        int end = mapperXml.indexOf("<if test=\"q.outstanding\">", start);
        String duplicateFilter = mapperXml.substring(start, end);

        // Shopfront invoice/reference are optional and may be corrected by a
        // re-import. The filter must not stop recognising an old duplicate when
        // those values change; the mapping table is the durable source identity.
        assertTrue(duplicateFilter.contains("canonical.id = mapped.purchase_order_id"));
        assertTrue(duplicateFilter.contains("mapped.source_id = po.reference"));
        assertTrue(duplicateFilter.contains("canonical.id &lt;&gt; po.id"));
        assertFalse(duplicateFilter.contains("canonical.reference = mapped.source_id"));
        assertFalse(duplicateFilter.contains("canonical.invoice_number = po.invoice_number"));
        assertFalse(duplicateFilter.contains("canonical.status = 'RECEIVED'"));
    }
}
