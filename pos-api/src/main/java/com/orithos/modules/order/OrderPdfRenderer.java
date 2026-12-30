package com.orithos.modules.order;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/** Renders an order as a printable, downloadable purchase-order PDF. */
public final class OrderPdfRenderer {

    private static final float PAGE_W = PDRectangle.A4.getWidth();
    private static final float PAGE_H = PDRectangle.A4.getHeight();
    private static final float MARGIN = 34f;
    private static final float CONTENT_W = PAGE_W - MARGIN * 2;
    private static final float BOTTOM_LIMIT = 54f;

    private static final float[] INK = {0.11f, 0.14f, 0.19f};
    private static final float[] MUTED = {0.40f, 0.44f, 0.50f};
    private static final float[] BRAND = {0.73f, 0.32f, 0.09f};
    private static final float[] WHITE = {1f, 1f, 1f};
    private static final float[] LINE = {0.84f, 0.86f, 0.89f};
    private static final float[] SOFT = {0.97f, 0.96f, 0.95f};

    private static final float[] COL_WIDTHS = {16f, 166f, 46f, 30f, 58f, 48f, 54f, 50f, 59f};
    private static final String[] COL_HEADERS = {
            "#", "Product", "Supplier code", "Pack", "Ordered", "Unit cost", "Total (inc)", "Total (ex)", "Received"
    };

    private OrderPdfRenderer() {
    }

    public static byte[] render(Order order) {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDFont regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            PDFont bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
            List<OrderProduct> lines = order.getProducts() == null ? List.of() : order.getProducts();
            boolean shopfront = "SHOPFRONT".equalsIgnoreCase(order.getEnteredAs());
            PdfWriter writer = new PdfWriter(document, regular, bold, order);
            writer.startPage();
            writer.drawTitle();
            writer.drawParties(order);
            writer.drawMeta(order);
            writer.drawTable(lines, shopfront);
            writer.drawTotals(order, lines, shopfront);
            writer.drawNotes(order);
            writer.finish();
            document.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Could not generate the order PDF.", e);
        }
    }

    private static final class PdfWriter {
        private final PDDocument document;
        private final PDFont regular;
        private final PDFont bold;
        private final Order order;
        private PDPageContentStream stream;
        private float y;
        private int pageNumber;

        private PdfWriter(PDDocument document, PDFont regular, PDFont bold, Order order) {
            this.document = document;
            this.regular = regular;
            this.bold = bold;
            this.order = order;
        }

        private void startPage() throws IOException {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            stream = new PDPageContentStream(document, page);
            pageNumber++;
            y = PAGE_H - MARGIN;
        }

        private void finishPage() throws IOException {
            drawText(MARGIN, 28f, "Orithos POS - Purchase order " + orderNumber(order), regular, 7f, MUTED);
            String pageLabel = "Page " + pageNumber;
            drawText(PAGE_W - MARGIN - textWidth(pageLabel, regular, 7f), 28f, pageLabel, regular, 7f, MUTED);
            stream.close();
            stream = null;
        }

        private void ensureSpace(float needed) throws IOException {
            if (y - needed < BOTTOM_LIMIT) {
                finishPage();
                startPage();
                drawContinuationHeader();
            }
        }

        private void finish() throws IOException {
            if (stream != null) finishPage();
        }

        private void drawContinuationHeader() throws IOException {
            fillRect(MARGIN, y - 24f, CONTENT_W, 24f, BRAND);
            drawText(MARGIN + 10f, y - 16f, "PURCHASE ORDER - " + orderNumber(order), bold, 10f, WHITE);
            y -= 34f;
        }

        private void drawTitle() throws IOException {
            fillRect(MARGIN, y - 44f, CONTENT_W, 44f, BRAND);
            drawText(MARGIN + 14f, y - 29f, "PURCHASE ORDER", bold, 19f, WHITE);
            String label = "Order " + orderNumber(order);
            drawText(PAGE_W - MARGIN - 14f - textWidth(label, bold, 12f), y - 28f, label, bold, 12f, WHITE);
            y -= 58f;
        }

        private void drawParties(Order order) throws IOException {
            float half = (CONTENT_W - 10f) / 2f;
            drawPartyBox(MARGIN, half, "SUPPLIER", order.getFromName(), order.getFromId());
            drawPartyBox(MARGIN + half + 10f, half, "DELIVER TO", order.getToName(), order.getToId());
            y -= 52f;
        }

        private void drawPartyBox(float x, float width, String label, String name, Object id) throws IOException {
            float boxHeight = 40f;
            stream.setStrokingColor(LINE[0], LINE[1], LINE[2]);
            stream.setLineWidth(0.6f);
            stream.addRect(x, y - boxHeight, width, boxHeight);
            stream.stroke();
            drawText(x + 10f, y - 14f, label, bold, 7f, MUTED);
            String value = name == null || name.isBlank() ? (id == null ? "-" : String.valueOf(id)) : name;
            drawText(x + 10f, y - 30f, truncate(value, bold, 11f, width - 20f), bold, 11f, INK);
        }

        private void drawMeta(Order order) throws IOException {
            String[][] fields = {
                    {"Order date", date(order.getOrderDate())},
                    {"Due date", date(order.getDueDate())},
                    {"Status", order.getStatus() == null ? "-" : order.getStatus()},
                    {"Reference", blankToDash(order.getReference())},
                    {"Expected total", money(order.getExpectedTotal())},
                    {"Total cost", money(order.getTotalCost())},
            };
            float colWidth = CONTENT_W / 3f;
            for (int i = 0; i < fields.length; i++) {
                int col = i % 3;
                int row = i / 3;
                float x = MARGIN + col * colWidth;
                float labelY = y - row * 30f;
                drawText(x, labelY, fields[i][0].toUpperCase(), bold, 7f, MUTED);
                String value = truncate(fields[i][1], regular, 9.5f, colWidth - 10f);
                drawText(x, labelY - 13f, value, regular, 9.5f, INK);
            }
            y -= 68f;
        }

        private void drawTable(List<OrderProduct> lines, boolean shopfront) throws IOException {
            drawTableHeader();
            if (lines.isEmpty()) {
                ensureSpace(30f);
                drawText(MARGIN + 8f, y - 18f, "No line items on this order.", regular, 9f, MUTED);
                y -= 30f;
                return;
            }
            int index = 1;
            for (OrderProduct line : lines) {
                drawLineRow(index++, line, shopfront);
            }
        }

        private void drawTableHeader() throws IOException {
            ensureSpace(22f);
            fillRect(MARGIN, y - 22f, CONTENT_W, 22f, SOFT);
            float x = MARGIN;
            for (int i = 0; i < COL_HEADERS.length; i++) {
                boolean numeric = i >= 3;
                float width = COL_WIDTHS[i];
                String header = truncate(COL_HEADERS[i], bold, 7.2f, width - 6f);
                float tx = numeric ? x + width - 4f - textWidth(header, bold, 7.2f) : x + 4f;
                drawText(tx, y - 14f, header, bold, 7.2f, INK);
                x += width;
            }
            y -= 22f;
        }

        private void drawLineRow(int index, OrderProduct line, boolean shopfront) throws IOException {
            float pack = line.getCaseQuantity() == null ? 1f : line.getCaseQuantity().floatValue();
            if (pack <= 0) pack = 1f;
            String productName = line.getProductName() == null || line.getProductName().isBlank()
                    ? "Product " + line.getProductId() : line.getProductName();
            List<String> productLines = wrap(productName, regular, 8f, COL_WIDTHS[1] - 8f, 3);
            float rowHeight = Math.max(22f, productLines.size() * 9.5f + 9f);
            ensureSpace(rowHeight);
            BigDecimal unitCost = line.getBaseCost() != null ? line.getBaseCost() : line.getOrderedCost();
            BigDecimal orderedInc = line.getOrderedTotalIncTax() != null
                    ? line.getOrderedTotalIncTax() : moneyValue(unitCost).multiply(nz(line.getOrderedQuantity()));
            String[] cells = {
                    String.valueOf(index),
                    null,
                    blankToDash(line.getSupplierCode()),
                    number(line.getCaseQuantity() == null ? BigDecimal.ONE : line.getCaseQuantity()),
                    quantity(line.getOrderedQuantity(), pack, shopfront),
                    money(unitCost),
                    money(orderedInc),
                    line.getOrderedTotalExTax() == null ? "-" : money(line.getOrderedTotalExTax()),
                    quantity(line.getReceivedQuantity(), pack, shopfront),
            };
            float x = MARGIN;
            for (int i = 0; i < cells.length; i++) {
                float width = COL_WIDTHS[i];
                if (i == 1) {
                    for (int row = 0; row < productLines.size(); row++) {
                        drawText(x + 4f, y - 12f - row * 9.5f, productLines.get(row), regular, 8f, INK);
                    }
                } else {
                    boolean numeric = i >= 3;
                    String cell = truncate(cells[i], regular, 8f, width - 6f);
                    float tx = numeric ? x + width - 4f - textWidth(cell, regular, 8f) : x + 4f;
                    drawText(tx, y - 13f, cell, regular, 8f, INK);
                }
                x += width;
            }
            stream.setStrokingColor(LINE[0], LINE[1], LINE[2]);
            stream.setLineWidth(0.4f);
            stream.moveTo(MARGIN, y - rowHeight);
            stream.lineTo(MARGIN + CONTENT_W, y - rowHeight);
            stream.stroke();
            y -= rowHeight;
        }

        private void drawTotals(Order order, List<OrderProduct> lines, boolean shopfront) throws IOException {
            BigDecimal totalInc = BigDecimal.ZERO;
            BigDecimal totalEx = BigDecimal.ZERO;
            boolean hasEx = false;
            for (OrderProduct line : lines) {
                BigDecimal unitCost = line.getBaseCost() != null ? line.getBaseCost() : line.getOrderedCost();
                BigDecimal inc = line.getOrderedTotalIncTax() != null
                        ? line.getOrderedTotalIncTax() : moneyValue(unitCost).multiply(nz(line.getOrderedQuantity()));
                totalInc = totalInc.add(inc);
                if (line.getOrderedTotalExTax() != null) {
                    totalEx = totalEx.add(line.getOrderedTotalExTax());
                    hasEx = true;
                }
            }
            totalInc = totalInc.setScale(2, RoundingMode.HALF_UP);
            totalEx = totalEx.setScale(2, RoundingMode.HALF_UP);
            ensureSpace(58f);
            float boxWidth = 240f;
            float x = PAGE_W - MARGIN - boxWidth;
            fillRect(x, y - 50f, boxWidth, 50f, SOFT);
            drawStat(x + 8f, y - 17f, "Line total (inc)", money(totalInc));
            drawStat(x + 8f, y - 31f, "Total (ex)", hasEx ? money(totalEx) : "-");
            drawStat(x + boxWidth / 2f + 4f, y - 17f, "Lines", String.valueOf(lines.size()));
            drawStat(x + boxWidth / 2f + 4f, y - 31f, "Expected total",
                    order.getExpectedTotal() == null ? money(totalInc) : money(order.getExpectedTotal()));
            y -= 62f;
        }

        private void drawStat(float x, float baseline, String label, String value) throws IOException {
            drawText(x, baseline, label, regular, 7.5f, MUTED);
            float labelWidth = textWidth(label, regular, 7.5f);
            drawText(x + labelWidth + 4f, baseline, value, bold, 8.5f, INK);
        }

        private void drawNotes(Order order) throws IOException {
            if (order.getNotes() != null && !order.getNotes().isBlank()) {
                drawWrapped("Public notes: " + order.getNotes(), regular, 8f, MUTED, 4);
            }
            if (order.getInternalNotes() != null && !order.getInternalNotes().isBlank()) {
                drawWrapped("Internal notes: " + order.getInternalNotes(), regular, 8f, MUTED, 1);
            }
        }

        private void drawWrapped(String text, PDFont font, float size, float[] color, int maxLines) throws IOException {
            List<String> wrapped = wrap(text, font, size, CONTENT_W, maxLines);
            float lineHeight = size * 1.45f;
            ensureSpace(wrapped.size() * lineHeight + 4f);
            for (String row : wrapped) {
                drawText(MARGIN, y - size, row, font, size, color);
                y -= lineHeight;
            }
            y -= 4f;
        }

        private void drawText(float x, float baseline, String value, PDFont font, float size, float[] color) throws IOException {
            String safe = safe(value);
            if (safe.isEmpty()) return;
            stream.beginText();
            stream.setNonStrokingColor(color[0], color[1], color[2]);
            stream.setFont(font, size);
            stream.newLineAtOffset(x, baseline);
            stream.showText(safe);
            stream.endText();
        }

        private void fillRect(float x, float yBottom, float width, float height, float[] color) throws IOException {
            stream.setNonStrokingColor(color[0], color[1], color[2]);
            stream.addRect(x, yBottom, width, height);
            stream.fill();
        }
    }

    private static float textWidth(String value, PDFont font, float size) {
        try {
            return font.getStringWidth(safe(value)) / 1000f * size;
        } catch (IOException e) {
            return safe(value).length() * size * 0.5f;
        }
    }

    private static String truncate(String value, PDFont font, float size, float maxWidth) {
        String safeValue = safe(value);
        if (textWidth(safeValue, font, size) <= maxWidth) return safeValue;
        String ellipsis = "...";
        float ellipsisWidth = textWidth(ellipsis, font, size);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < safeValue.length(); i++) {
            String candidate = out.toString() + safeValue.charAt(i);
            if (textWidth(candidate, font, size) + ellipsisWidth > maxWidth) break;
            out.append(safeValue.charAt(i));
        }
        return out + ellipsis;
    }

    private static List<String> wrap(String value, PDFont font, float size, float maxWidth, int maxLines) {
        String text = safe(value).trim();
        List<String> result = new ArrayList<>();
        if (text.isEmpty()) {
            result.add("");
            return result;
        }
        for (String paragraph : text.split("\\s+")) {
            if (paragraph.isEmpty()) continue;
            if (result.isEmpty()) {
                result.add("");
            }
            String current = result.get(result.size() - 1);
            String candidate = current.isEmpty() ? paragraph : current + " " + paragraph;
            if (textWidth(candidate, font, size) <= maxWidth) {
                result.set(result.size() - 1, candidate);
                continue;
            }
            if (!current.isEmpty()) {
                if (result.size() >= maxLines) break;
                result.add("");
                current = "";
            }
            String word = paragraph;
            while (textWidth(word, font, size) > maxWidth) {
                int fit = word.length();
                while (fit > 1 && textWidth(word.substring(0, fit), font, size) > maxWidth) fit--;
                if (result.size() > 0 && result.get(result.size() - 1).isEmpty()) {
                    result.set(result.size() - 1, word.substring(0, fit));
                } else if (result.size() < maxLines) {
                    result.add(word.substring(0, fit));
                } else {
                    break;
                }
                word = word.substring(fit);
                if (result.size() >= maxLines) break;
            }
            if (!word.isEmpty() && result.size() < maxLines) {
                if (result.get(result.size() - 1).isEmpty()) {
                    result.set(result.size() - 1, word);
                } else {
                    result.add(word);
                }
            }
        }
        if (result.size() > maxLines) result = new ArrayList<>(result.subList(0, maxLines));
        return result;
    }

    private static BigDecimal nz(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static BigDecimal moneyValue(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static String money(BigDecimal value) {
        if (value == null) return "-";
        return "$" + value.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static String number(BigDecimal value) {
        if (value == null) return "-";
        return value.stripTrailingZeros().toPlainString();
    }

    private static String quantity(BigDecimal storedQuantity, float pack, boolean shopfront) {
        if (storedQuantity == null) return "-";
        BigDecimal value = storedQuantity;
        if (shopfront) {
            BigDecimal packValue = BigDecimal.valueOf(pack);
            BigDecimal cases = value.divide(packValue, 0, RoundingMode.DOWN);
            BigDecimal items = value.subtract(cases.multiply(packValue));
            if (cases.signum() > 0 && items.signum() > 0) {
                return number(cases) + "cs+" + number(items) + "un";
            }
            if (cases.signum() > 0) return number(cases) + "cs";
            return number(items) + "un";
        }
        return number(value) + "cs";
    }

    private static String orderNumber(Order order) {
        return order.getInvoiceNumber() == null || order.getInvoiceNumber().isBlank()
                ? String.valueOf(order.getId()) : order.getInvoiceNumber();
    }

    private static String date(java.time.LocalDate value) {
        if (value == null) return "-";
        return value.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"));
    }

    private static String blankToDash(String value) {
        return value == null || value.isBlank() ? "-" : value;
    }

    /** PDF core fonts use WinAnsi; map common typographic characters and replace anything else. */
    private static String safe(String value) {
        if (value == null) return "";
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '\n', '\r', '\t' -> out.append(' ');
                case '\u2013', '\u2014' -> out.append('-');
                case '\u2018', '\u2019' -> out.append('\'');
                case '\u201c', '\u201d' -> out.append('"');
                case '\u2026' -> out.append("...");
                case '\u00a0' -> out.append(' ');
                default -> {
                    if (c >= 32 && c <= 126) out.append(c);
                    else if (c >= 160 && c <= 255) out.append(c);
                    else if (c > 255) out.append('?');
                }
            }
        }
        return out.toString();
    }
}
