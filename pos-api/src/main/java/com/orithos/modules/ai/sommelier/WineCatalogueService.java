package com.orithos.modules.ai.sommelier;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.common.BusinessException;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.ai.sommelier.dto.WineCatalogueResponse;
import com.orithos.modules.ai.sommelier.dto.WineCatalogueRow;
import com.orithos.modules.ai.sommelier.mapper.SommelierProductMapper;
import com.orithos.modules.ai.sommelier.mapper.SommelierProductMapper.CatalogueRow;
import com.orithos.modules.ai.sommelier.mapper.SommelierProductMapper.SummaryRow;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

/**
 * Read-only browse of the wine catalogue with the profile coverage an operator
 * needs to tell "no data" apart from "no match".
 */
@Service
public class WineCatalogueService {

    public static final int DEFAULT_LIMIT = 50;
    public static final int MAX_LIMIT = 200;

    static final Set<String> MISSING_FILTERS = Set.of("abv", "region", "vintage", "varietal", "profile");

    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {};

    private final SommelierProductMapper mapper;
    private final ObjectMapper objectMapper;

    public WineCatalogueService(SommelierProductMapper mapper, ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.objectMapper = objectMapper;
    }

    public WineCatalogueResponse browse(TenantContext tenant, String q, String missing, int limit, int offset) {
        Long outletId = tenant == null ? null : tenant.requireOutletId();
        String query = q == null || q.isBlank() ? null : q.trim();
        String filter = missing == null || missing.isBlank() ? null : missing.trim().toLowerCase();
        if (filter != null && !MISSING_FILTERS.contains(filter)) {
            throw new BusinessException(40000, "Unsupported missing filter");
        }
        int safeLimit = Math.max(1, Math.min(limit <= 0 ? DEFAULT_LIMIT : limit, MAX_LIMIT));
        int safeOffset = Math.max(0, offset);

        List<WineCatalogueRow> rows = mapper.listCatalogue(outletId, query, filter, safeLimit, safeOffset)
                .stream()
                .map(this::toRow)
                .toList();
        int total = mapper.countCatalogue(outletId, query, filter);
        return new WineCatalogueResponse(rows, total, safeLimit, safeOffset, summary(mapper.catalogueSummary(outletId)));
    }

    private WineCatalogueRow toRow(CatalogueRow row) {
        boolean track = row.getTrackInventory() == null || row.getTrackInventory();
        BigDecimal stock = row.getStockQuantity();
        boolean inStock = !track || (stock != null && stock.signum() > 0);
        String source = row.getProfileSource();
        return new WineCatalogueRow(
                row.getId() == null ? 0L : row.getId(),
                row.getName(),
                row.getBrandName(),
                row.getCategoryName(),
                row.getWineType(),
                row.getVarietal(),
                row.getRegion(),
                row.getVintage(),
                row.getAbv(),
                row.getDryness(),
                row.getBody(),
                row.getTannin(),
                row.getOak(),
                row.getFruitiness(),
                parseTags(row.getFoodTags()),
                source,
                source == null || !"curated".equalsIgnoreCase(source),
                inStock,
                row.getPrice(),
                row.getUpdatedOn()
        );
    }

    private static WineCatalogueResponse.WineCatalogueSummary summary(SummaryRow row) {
        if (row == null) {
            return new WineCatalogueResponse.WineCatalogueSummary(0, 0, 0, 0, 0, 0);
        }
        return new WineCatalogueResponse.WineCatalogueSummary(
                intOf(row.getWineLike()),
                intOf(row.getWithProfile()),
                intOf(row.getCurated()),
                intOf(row.getWithAbv()),
                intOf(row.getWithOrigin()),
                intOf(row.getGenericOnly())
        );
    }

    private static int intOf(Long value) {
        return value == null ? 0 : (int) Math.min(Integer.MAX_VALUE, Math.max(0L, value));
    }

    private List<String> parseTags(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        try {
            List<String> parsed = objectMapper.readValue(raw, STRING_LIST);
            return parsed == null ? List.of() : parsed;
        } catch (Exception ignored) {
            return List.of();
        }
    }
}
