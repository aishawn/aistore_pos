package com.orithos.modules.product;

import com.orithos.modules.product.mapper.ProductMapper;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * PostgreSQL {@code CAST(id AS CHAR)} is {@code character(1)} and truncates multi-digit ids
 * (e.g. category 13 → "1"), which breaks Manage Categories / product filters.
 */
class ProductFilterOptionsMapperTest {

    private Configuration configuration;

    @BeforeEach
    void setUp() {
        configuration = new Configuration();
        configuration.addMapper(ProductMapper.class);
    }

    @Test
    void filterOptionQueriesCastIdsAsTextAndScopeToOutlet() {
        for (String method : List.of(
                "listBrandFilterOptions",
                "listCategoryFilterOptions",
                "listFamilyFilterOptions",
                "listTagFilterOptions",
                "listSupplierFilterOptions",
                "listTaxRateFilterOptions",
                "listCostTaxRateFilterOptions")) {
            String sql = boundSql(method).toLowerCase();
            assertFalse(sql.contains("as char"), method + " must not use CAST(... AS CHAR)");
            assertTrue(sql.contains("as text"), method + " must CAST ids AS TEXT for PostgreSQL");
            assertTrue(sql.contains("vendor_id"), method + " must scope by vendor");
            assertTrue(sql.contains("outlet_id") || sql.contains("o.id = #{outletid}"),
                    method + " must scope by outlet");
        }
        String typeSql = boundSql("listTypeFilterOptions").toLowerCase();
        assertTrue(typeSql.contains("vendor_id"));
        assertTrue(typeSql.contains("outlet_id") || typeSql.contains("o.id = #{outletid}"));

        assertTrue(boundSql("listCategoryFilterOptions").toLowerCase().contains("c.outlet_id = p.outlet_id"));
        assertTrue(boundSql("listFamilyFilterOptions").toLowerCase().contains("f.outlet_id = p.outlet_id"));
        assertTrue(boundSql("listTagFilterOptions").toLowerCase().contains("t.outlet_id = p.outlet_id"));
        assertTrue(boundSql("listSupplierFilterOptions").toLowerCase().contains("s.outlet_id = p.outlet_id"));
    }

    @Test
    void productSearchUsesCaseInsensitiveMatching() throws Exception {
        Configuration config = new Configuration();
        try (InputStream xml = Resources.getResourceAsStream("mapper/ProductMapper.xml")) {
            new XMLMapperBuilder(xml, config, "mapper/ProductMapper.xml", config.getSqlFragments()).parse();
        }
        ProductQuery query = new ProductQuery();
        query.setName("beer");
        String sql = config
                .getMappedStatement(ProductMapper.class.getName() + ".page")
                .getBoundSql(Map.of("q", query))
                .getSql()
                .toLowerCase();
        // Product names are whitespace-normalised before matching so a
        // double space in the source name ("148  PINOT NOIR 750ML") cannot
        // hide a product from a normal single-space search.
        assertTrue(sql.contains("regexp_replace(p.name, '[[:space:]]+', ' ', 'g') ilike"));
        assertTrue(sql.contains("pb.code ilike"));
        assertTrue(sql.contains("psk.code ilike"));
        assertTrue(sql.contains("p.region ilike"));
        assertTrue(sql.contains("p.vintage ilike"));
    }

    private String boundSql(String method) {
        MappedStatement mapped = configuration.getMappedStatement(
                ProductMapper.class.getName() + "." + method);
        return mapped.getBoundSql(Map.of("vendorId", 1L, "outletId", 1L)).getSql();
    }
}
