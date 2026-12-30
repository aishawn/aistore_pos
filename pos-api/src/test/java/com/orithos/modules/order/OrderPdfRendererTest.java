package com.orithos.modules.order;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

class OrderPdfRendererTest {

    @Test
    void rendersOrderHeaderLinesTotalsAndNotes() throws Exception {
        Order order = order("45796", "C-STORE DISTRIBUTION", "Cellarbrations at St Kilda Road");
        order.setReference("Invoice scan #1234");
        order.setNotes("Deliver to the rear dock before 10am.");
        order.setExpectedTotal(new BigDecimal("649.12"));
        order.setTotalCost(new BigDecimal("649.12"));
        OrderProduct line = new OrderProduct();
        line.setId(1L);
        line.setProductId(81L);
        line.setProductName("ALLENS PARTY MIX 190GM");
        line.setSupplierCode("1005161");
        line.setCaseQuantity(new BigDecimal("12"));
        line.setOrderedQuantity(new BigDecimal("12"));
        line.setReceivedQuantity(new BigDecimal("12"));
        line.setBaseCost(new BigDecimal("29.83"));
        line.setOrderedCost(new BigDecimal("29.83"));
        line.setCostTaxRate(new BigDecimal("10"));
        OrderLineAmounts.apply(line, true);
        order.setProducts(List.of(line));

        byte[] pdf = OrderPdfRenderer.render(order);

        assertTrue(pdf.length > 1000);
        assertTrue(new String(pdf, 0, 5).startsWith("%PDF"));
        try (PDDocument document = Loader.loadPDF(pdf)) {
            String text = new PDFTextStripper().getText(document);
            assertTrue(text.contains("PURCHASE ORDER"));
            assertTrue(text.contains("Order 45796"));
            assertTrue(text.contains("C-STORE DISTRIBUTION"));
            assertTrue(text.contains("ALLENS PARTY MIX 190GM"));
            assertTrue(text.contains("$29.83"));
            assertTrue(text.contains("Deliver to the rear dock before 10am."));
            assertTrue(text.contains("Page 1"));
        }
    }

    @Test
    void paginatesLongOrders() throws Exception {
        Order order = order("PO-LONG", "Supplier", "Outlet");
        List<OrderProduct> lines = new ArrayList<>();
        for (int i = 1; i <= 90; i++) {
            OrderProduct line = new OrderProduct();
            line.setId((long) i);
            line.setProductId(100L + i);
            line.setProductName("LONG PRODUCT NAME THAT WRAPS ACROSS SEVERAL LINES " + i);
            line.setSupplierCode("SUP-" + i);
            line.setCaseQuantity(new BigDecimal("12"));
            line.setOrderedQuantity(new BigDecimal("2"));
            line.setReceivedQuantity(BigDecimal.ZERO);
            line.setBaseCost(new BigDecimal("10.00"));
            line.setOrderedCost(new BigDecimal("10.00"));
            line.setCostTaxRate(new BigDecimal("10"));
            OrderLineAmounts.apply(line, false);
            lines.add(line);
        }
        order.setProducts(lines);

        byte[] pdf = OrderPdfRenderer.render(order);

        try (PDDocument document = Loader.loadPDF(pdf)) {
            assertTrue(document.getNumberOfPages() > 1);
            String text = new PDFTextStripper().getText(document);
            assertTrue(text.contains("Page 2"));
            assertTrue(text.contains("LONG PRODUCT NAME THAT WRAPS"));
        }
    }

    private static Order order(String invoiceNumber, String supplier, String outlet) {
        Order order = new Order();
        order.setId(12L);
        order.setType("ORDER");
        order.setStatus("SENT");
        order.setEnteredAs("SHOPFRONT");
        order.setInvoiceNumber(invoiceNumber);
        order.setFromName(supplier);
        order.setToName(outlet);
        order.setOrderDate(LocalDate.parse("2026-12-30"));
        order.setDueDate(LocalDate.parse("2026-12-31"));
        return order;
    }
}
