package com.orithos.modules.ai.retail;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class AiReplenishmentDraftServiceTest {

    @Test
    void selectsOnlyLandedDraftableUnmarkedLinesWithPosMappings() {
        List<RetailShadowDtos.Line> lines = List.of(
                line("OK", "REORDER", true, "40", "LANDED", "10", "SUP-1", 101L),
                line("CATALOGUE", "REORDER", true, "50", "CATALOGUE_AS_CASE", "10", "SUP-1", 102L),
                line("MARKED", "REORDER", true, "60", "LANDED_EX_GST", "10", "SUP-1", 103L),
                line("UNMAPPED", "REORDER", true, "70", "LANDED_EX_GST", "10", "SUP-X", 104L),
                line("NOTDRAFT", "REORDER", false, "80", "LANDED_EX_GST", "10", "SUP-1", 105L),
                line("SUFFICIENT", "STOCK_SUFFICIENT", true, "90", "LANDED_EX_GST", "10", "SUP-1", 106L),
                line("NOCOST", "REORDER", true, "95", "LANDED_EX_GST", null, "SUP-1", 107L)
        );

        AiReplenishmentDraftService.Selection selection = AiReplenishmentDraftService.select(
                lines, Map.of("SUP-1", 501L), Set.of("MARKED"));

        assertThat(selection.selected()).extracting(candidate -> candidate.line().skuId())
                .containsExactly("OK");
        assertThat(selection.skippedNonLanded()).isEqualTo(2);
        assertThat(selection.skippedUnmapped()).isEqualTo(1);
        assertThat(selection.skippedMarked()).isEqualTo(1);
        assertThat(selection.skippedNotDraftable()).isEqualTo(1);
        assertThat(selection.skippedByLimit()).isZero();
        assertThat(selection.selected().getFirst().supplierId()).isEqualTo(501L);
    }

    @Test
    void capsTheBatchAtTheTopHundredEligibleLinesByValue() {
        List<RetailShadowDtos.Line> lines = new ArrayList<>();
        for (int index = 1; index <= 101; index++) {
            lines.add(line("SKU-" + index, "REORDER", true, String.valueOf(index),
                    "LANDED_EX_GST", "1", "SUP-1", 1000L + index));
        }

        AiReplenishmentDraftService.Selection selection = AiReplenishmentDraftService.select(
                lines, Map.of("SUP-1", 501L), Set.of());

        assertThat(selection.selected()).hasSize(AiReplenishmentDraftService.MAX_LINES);
        assertThat(selection.skippedByLimit()).isEqualTo(1);
        assertThat(selection.selected().getFirst().line().skuId()).isEqualTo("SKU-101");
        assertThat(selection.selected().getLast().line().skuId()).isEqualTo("SKU-2");
        assertThat(selection.selected()).noneMatch(candidate -> candidate.line().skuId().equals("SKU-1"));
    }

    private static RetailShadowDtos.Line line(
            String skuId,
            String status,
            boolean draftAllowed,
            String value,
            String costSource,
            String unitCost,
            String supplierSourceId,
            Long posProductId) {
        return new RetailShadowDtos.Line(
                skuId, "Product " + skuId, status, "HIGH", 12.0, value, 2.0, 1.0,
                "Supplier", "HIGH", "OK", List.of(), draftAllowed, posProductId, 1.0, 0.0, 7,
                "Supplier", supplierSourceId, costSource, unitCost);
    }
}
