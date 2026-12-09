package com.orithos.modules.ai.sommelier;

import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

class SommelierProductMapperScopeTest {

    private static final String RESOURCE = "mapper/SommelierProductMapper.xml";
    private static final String NAMESPACE = "com.orithos.modules.ai.sommelier.mapper.SommelierProductMapper.";

    @Test
    void everyCatalogReadIsRestrictedToTheCurrentOutletAndPriceList() throws Exception {
        Configuration configuration = new Configuration();
        try (var input = Resources.getResourceAsStream(RESOURCE)) {
            new XMLMapperBuilder(input, configuration, RESOURCE, configuration.getSqlFragments()).parse();
        }

        assertScoped(configuration, "listCatalog", Map.of("outletId", 41L));
        assertScoped(configuration, "searchCatalog", Map.of("outletId", 41L, "q", "Prosecco"));
        assertScoped(configuration, "findById", Map.of("outletId", 41L, "id", 10377L));

        Map<String, Object> missingOutlet = new HashMap<>();
        missingOutlet.put("outletId", null);
        assertScoped(configuration, "listCatalog", missingOutlet);
    }

    @Test
    void catalogueBrowseAndSummaryStayInsideTheOutlet() throws Exception {
        Configuration configuration = new Configuration();
        try (var input = Resources.getResourceAsStream(RESOURCE)) {
            new XMLMapperBuilder(input, configuration, RESOURCE, configuration.getSqlFragments()).parse();
        }

        String list = sql(configuration, "listCatalogue",
                Map.of("outletId", 87L, "q", "Prosecco", "missing", "abv", "source", "curated",
                        "limit", 50, "offset", 0));
        assertTrue(list.contains("p.outlet_id = ?"), "catalogue browse must stay inside the outlet");
        assertTrue(list.contains("p.name ilike concat("), "search must be bound, never concatenated into SQL");
        assertTrue(list.contains("coalesce(wp.abv, p.abv) is null"), "missing-ABV filter must be applied");
        assertTrue(list.contains("wp.source = 'curated'"), "curated filter must be applied");

        String count = sql(configuration, "countCatalogue",
                Map.of("outletId", 87L, "missing", "", "source", "parsed"));
        assertTrue(count.contains("p.outlet_id = ?"), "catalogue count must stay inside the outlet");
        assertTrue(count.contains("wp.source <> 'curated'"), "parsed filter must exclude curated rows");

        String summary = sql(configuration, "catalogueSummary", Map.of("outletId", 87L));
        assertTrue(summary.contains("p.outlet_id = ?"), "coverage summary must stay inside the outlet");
    }

    private static String sql(Configuration configuration, String statement, Map<String, Object> parameters) {
        return configuration.getMappedStatement(NAMESPACE + statement)
                .getBoundSql(parameters)
                .getSql()
                .replaceAll("\\s+", " ")
                .toLowerCase();
    }

    private static void assertScoped(Configuration configuration, String statement, Map<String, Object> parameters) {
        String sql = sql(configuration, statement, parameters);
        assertTrue(sql.contains("and p.outlet_id = ?"), statement + " must not return another outlet's products");
        assertTrue(sql.contains("and pp.outlet_id = ?"), statement + " must price from the current outlet");
    }
}
