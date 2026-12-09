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
import java.util.Locale;
import java.util.Set;

/**
 * Read-only browse of the wine catalogue with the profile coverage an operator
 * needs to tell "no data" apart from "no match".
 */
@Service
public class WineCatalogueService {

    public static final int DEFAULT_LIMIT = 50;
    public static final int MAX_LIMIT = 200;
    /** Bounds a CSV export so one request cannot pull the whole catalogue. */
    public static final int EXPORT_LIMIT = 5000;

    static final Set<String> MISSING_FILTERS = Set.of("abv", "region", "vintage", "varietal", "profile");
    static final Set<String> SOURCE_FILTERS = Set.of("curated", "parsed", "none");

    static final String CSV_HEADER = String.join(",",
            "product_id", "name", "brand", "category", "wine_type", "varietal", "region", "vintage", "abv",
            "dryness", "body", "tannin", "oak", "fruitiness", "food_tags", "profile_source",
            "in_stock", "price", "updated_on");

    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {};

    private final SommelierProductMapper mapper;
    private final ObjectMapper objectMapper;

    public WineCatalogueService(SommelierProductMapper mapper, ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.objectMapper = objectMapper;
    }

    public WineCatalogueResponse browse(TenantContext tenant, String q, String missing, String source,
                                        int limit, int offset) {
        Long outletId = tenant == null ? null : tenant.requireOutletId();
        String query = blankToNull(q);
        String missingFilter = normalizeFilter(missing, MISSING_FILTERS, "Unsupported missing filter");
        String sourceFilter = normalizeFilter(source, SOURCE_FILTERS, "Unsupported source filter");
        int safeLimit = Math.max(1, Math.min(limit <= 0 ? DEFAULT_LIMIT : limit, MAX_LIMIT));
        int safeOffset = Math.max(0, offset);

        List<WineCatalogueRow> rows = mapper
                .listCatalogue(outletId, query, missingFilter, sourceFilter, safeLimit, safeOffset)
                .stream()
                .map(this::toRow)
                .toList();
        int total = mapper.countCatalogue(outletId, query, missingFilter, sourceFilter);
        return new WineCatalogueResponse(rows, total, safeLimit, safeOffset, summary(mapper.catalogueSummary(outletId)));
    }

    /**
     * Same filters as {@link #browse}, but as a spreadsheet-ready checklist for
     * filling gaps (for example "every wine missing ABV").
     */
    public String exportCsv(TenantContext tenant, String q, String missing, String source) {
        Long outletId = tenant == null ? null : tenant.requireOutletId();
        String query = blankToNull(q);
        String missingFilter = normalizeFilter(missing, MISSING_FILTERS, "Unsupported missing filter");
        String sourceFilter = normalizeFilter(source, SOURCE_FILTERS, "Unsupported source filter");
        List<WineCatalogueRow> rows = mapper
                .listCatalogue(outletId, query, missingFilter, sourceFilter, EXPORT_LIMIT, 0)
                .stream()
                .map(this::toRow)
                .toList();
        StringBuilder csv = new StringBuilder(CSV_HEADER).append('\n');
        for (WineCatalogueRow row : rows) {
            csv.append(String.join(",",
                    String.valueOf(row.productId()),
                    cell(row.name()),
                    cell(row.brandName()),
                    cell(row.categoryName()),
                    cell(row.wineType()),
                    cell(row.varietal()),
                    cell(row.region()),
                    cell(row.vintage()),
                    number(row.abv()),
                    number(row.dryness()),
                    number(row.body()),
                    number(row.tannin()),
                    number(row.oak()),
                    number(row.fruitiness()),
                    cell(String.join("|", row.foodTags())),
                    cell(row.profileSource()),
                    row.inStock() ? "yes" : "no",
                    row.price() == null ? "" : row.price().toPlainString(),
                    cell(row.updatedOn())
            )).append('\n');
        }
        return csv.toString();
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

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String normalizeFilter(String value, Set<String> allowed, String message) {
        String filter = blankToNull(value);
        if (filter == null) return null;
        filter = filter.toLowerCase(Locale.ROOT);
        if (!allowed.contains(filter)) {
            throw new BusinessException(40000, message);
        }
        return filter;
    }

    /** Quotes a CSV cell only when needed; doubles embedded quotes. */
    private static String cell(String value) {
        if (value == null || value.isEmpty()) return "";
        if (value.indexOf(',') < 0 && value.indexOf('"') < 0 && value.indexOf('\n') < 0 && value.indexOf('\r') < 0) {
            return value;
        }
        return '"' + value.replace("\"", "\"\"") + '"';
    }

    private static String number(Double value) {
        return value == null ? "" : String.format(Locale.ROOT, "%.4f", value).replaceAll("0+$", "").replaceAll("\\.$", "");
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
