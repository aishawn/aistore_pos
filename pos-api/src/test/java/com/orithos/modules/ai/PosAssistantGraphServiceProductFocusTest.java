package com.orithos.modules.ai;

import com.orithos.modules.ai.dto.ReportTable;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PosAssistantGraphServiceProductFocusTest {

    @Test
    void rankingWithSeveralRowsFocusesTheTopProduct() {
        ReportTable table = new ReportTable(List.of("id", "name", "units_sold"), List.of(
                Map.of("id", 2375L, "name", "STONE&WOOD PACIFIC ALE 330ML", "units_sold", 48L),
                Map.of("id", 5084L, "name", "K/B H/H SCISSORS", "units_sold", 30L)));

        Map<String, String> focused = PosAssistantGraphService.withProductFocus(
                "report_top_product", Map.of("days", "1"), table);

        assertEquals("2375", focused.get("focus_product_id"));
        assertEquals("STONE&WOOD PACIFIC ALE 330ML", focused.get("focus_product_name"));
        assertEquals("48", focused.get("focus_product_units"));
        assertEquals("1", focused.get("days"));
    }

    @Test
    void singleRowRevenueRankingKeepsWorkingAndOtherIntentsAreUnchanged() {
        ReportTable table = new ReportTable(List.of("id", "name", "units_sold"), List.of(
                Map.of("id", 5084L, "name", "K/B H/H SCISSORS", "units_sold", 3L)));
        Map<String, String> slots = Map.of("days", "1");

        assertEquals("5084", PosAssistantGraphService.withProductFocus("report_top_product_revenue", slots, table)
                .get("focus_product_id"));
        assertEquals(slots, PosAssistantGraphService.withProductFocus("sales_summary", slots, table));
        assertEquals(slots, PosAssistantGraphService.withProductFocus("report_top_product", slots,
                new ReportTable(List.of(), List.of())));
        assertEquals(slots, PosAssistantGraphService.withProductFocus("report_top_product", slots, null));
    }
}
