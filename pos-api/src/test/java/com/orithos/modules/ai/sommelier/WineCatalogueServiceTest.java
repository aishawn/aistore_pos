package com.orithos.modules.ai.sommelier;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.common.BusinessException;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.ai.sommelier.dto.WineCatalogueResponse;
import com.orithos.modules.ai.sommelier.mapper.SommelierProductMapper;
import com.orithos.modules.ai.sommelier.mapper.SommelierProductMapper.CatalogueRow;
import com.orithos.modules.ai.sommelier.mapper.SommelierProductMapper.SummaryRow;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WineCatalogueServiceTest {

    private final SommelierProductMapper mapper = mock(SommelierProductMapper.class);
    private final WineCatalogueService service = new WineCatalogueService(mapper, new ObjectMapper());
    private final TenantContext tenant = new TenantContext(55L, 7L, 87L, List.of(87L), Set.of(TenantContext.PERM_QUERY));

    @Test
    void browseMapsProfileCoverageForTheCurrentOutlet() {
        CatalogueRow row = new CatalogueRow();
        row.setId(1914L);
        row.setName("DE BORTOLI K/V PROSECCO 200ML");
        row.setWineType("sparkling");
        row.setVarietal("Prosecco");
        row.setRegion("King Valley");
        row.setAbv(11.5);
        row.setFoodTags("[\"seafood\",\"party\"]");
        row.setProfileSource("parsed");
        row.setUpdatedOn("2026-12-09");
        row.setPrice(new BigDecimal("7.50"));
        row.setStockQuantity(BigDecimal.ONE);
        row.setTrackInventory(true);
        when(mapper.listCatalogue(87L, null, null, null, 50, 0)).thenReturn(List.of(row));
        when(mapper.countCatalogue(87L, null, null, null)).thenReturn(1);
        SummaryRow summary = new SummaryRow();
        summary.setWineLike(2294L);
        summary.setWithProfile(1663L);
        summary.setCurated(0L);
        summary.setWithAbv(5L);
        summary.setWithOrigin(95L);
        summary.setGenericOnly(631L);
        when(mapper.catalogueSummary(87L)).thenReturn(summary);

        WineCatalogueResponse response = service.browse(tenant, null, null, null, 0, 0);

        assertEquals(1, response.total());
        assertEquals(50, response.limit());
        assertEquals(1, response.items().size());
        var item = response.items().getFirst();
        assertEquals("Prosecco", item.varietal());
        assertEquals(11.5, item.abv());
        assertEquals(List.of("seafood", "party"), item.foodTags());
        assertTrue(item.inferred(), "parsed profiles must stay marked as inferred");
        assertTrue(item.inStock());
        assertEquals(new WineCatalogueResponse.WineCatalogueSummary(2294, 1663, 0, 5, 95, 631), response.summary());
    }

    @Test
    void curatedProfilesAreNotInferredAndUnknownStockIsTreatedAsInStock() {
        CatalogueRow row = new CatalogueRow();
        row.setId(7L);
        row.setName("House Shiraz");
        row.setProfileSource("curated");
        row.setTrackInventory(false);
        when(mapper.listCatalogue(eq(87L), isNull(), eq("abv"), eq("curated"), eq(200), eq(0))).thenReturn(List.of(row));
        when(mapper.countCatalogue(87L, null, "abv", "curated")).thenReturn(1);

        WineCatalogueResponse response = service.browse(tenant, "   ", "ABV", " CURATED ", 999, -5);

        assertFalse(response.items().getFirst().inferred());
        assertTrue(response.items().getFirst().inStock());
        assertEquals(200, response.limit(), "limit must be clamped to MAX_LIMIT");
        assertEquals(0, response.offset(), "offset must never go negative");
    }

    @Test
    void unsupportedFiltersAreRejectedBeforeQuerying() {
        assertThrows(BusinessException.class, () -> service.browse(tenant, null, "colour", null, 50, 0));
        assertThrows(BusinessException.class, () -> service.browse(tenant, null, null, "guessed", 50, 0));
        assertThrows(BusinessException.class, () -> service.exportCsv(tenant, null, "nope", null));
        verify(mapper, never()).listCatalogue(any(), any(), any(), any(), anyInt(), anyInt());
    }

    @Test
    void missingSummaryFallsBackToZeroes() {
        when(mapper.listCatalogue(87L, null, null, null, 50, 0)).thenReturn(List.of());
        when(mapper.countCatalogue(87L, null, null, null)).thenReturn(0);
        when(mapper.catalogueSummary(87L)).thenReturn(null);

        WineCatalogueResponse response = service.browse(tenant, null, null, null, 50, 0);

        assertEquals(new WineCatalogueResponse.WineCatalogueSummary(0, 0, 0, 0, 0, 0), response.summary());
        assertTrue(response.items().isEmpty());
    }

    @Test
    void exportWritesAQuotedChecklistForTheSameFilters() {
        CatalogueRow row = new CatalogueRow();
        row.setId(523L);
        row.setName("YELLOWTAIL, \"RESERVE\" SHIRAZ 187ML");
        row.setWineType("red");
        row.setVarietal("Shiraz");
        row.setAbv(13.5);
        row.setDryness(0.85);
        row.setFoodTags("[\"steak\",\"lamb\"]");
        row.setProfileSource("parsed");
        row.setUpdatedOn("2026-12-09");
        row.setPrice(new BigDecimal("6.50"));
        row.setStockQuantity(BigDecimal.ZERO);
        row.setTrackInventory(true);
        when(mapper.listCatalogue(87L, null, "abv", "parsed", WineCatalogueService.EXPORT_LIMIT, 0))
                .thenReturn(List.of(row));

        String csv = service.exportCsv(tenant, null, "abv", "parsed");

        String[] lines = csv.split("\n");
        assertEquals(2, lines.length);
        assertTrue(lines[0].startsWith("product_id,name,brand,category,wine_type"));
        assertTrue(lines[1].startsWith("523,\"YELLOWTAIL, \"\"RESERVE\"\" SHIRAZ 187ML\","));
        assertTrue(lines[1].contains(",Shiraz,"));
        assertTrue(lines[1].contains(",13.5,"));
        assertTrue(lines[1].contains(",steak|lamb,"));
        assertTrue(lines[1].contains(",parsed,"));
        assertTrue(lines[1].contains(",no,"), "out-of-stock rows must be flagged");
        assertTrue(lines[1].endsWith(",2026-12-09"));
    }
}
