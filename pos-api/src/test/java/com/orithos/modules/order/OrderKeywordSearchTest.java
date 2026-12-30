package com.orithos.modules.order;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrderKeywordSearchTest {

    @Test
    void normalizesKeywordIntoTrimmedTerms() {
        OrderListQuery query = new OrderListQuery();
        query.setKeyword("  Coles   milk\t2L  ");

        query.normalize();

        assertEquals("Coles   milk\t2L", query.getKeyword());
        assertEquals(List.of("Coles", "milk", "2L"), query.getKeywordTerms());
    }

    @Test
    void blankKeywordProducesNoTermsAndWildcardCharactersStayLiteral() {
        OrderListQuery blank = new OrderListQuery();
        blank.setKeyword("   ");
        blank.normalize();
        assertNull(blank.getKeyword());
        assertTrue(blank.getKeywordTerms().isEmpty());

        OrderListQuery wildcard = new OrderListQuery();
        wildcard.setKeyword("50%_off");
        wildcard.normalize();
        assertEquals(List.of("50%_off"), wildcard.getKeywordTerms());
    }

    @Test
    void boundsKeywordLengthAndTermCount() {
        OrderListQuery longKeyword = new OrderListQuery();
        longKeyword.setKeyword("a".repeat(OrderListQuery.MAX_KEYWORD_LENGTH + 50));
        longKeyword.normalize();
        assertEquals(OrderListQuery.MAX_KEYWORD_LENGTH, longKeyword.getKeyword().length());
        assertEquals(1, longKeyword.getKeywordTerms().size());

        OrderListQuery manyTerms = new OrderListQuery();
        manyTerms.setKeyword("t1 t2 t3 t4 t5 t6 t7 t8 t9 t10");
        manyTerms.normalize();
        assertEquals(List.of("t1", "t2", "t3", "t4", "t5", "t6", "t7", "t8"), manyTerms.getKeywordTerms());
    }

    @Test
    void outstandingStatusStillExpandsToTheOutstandingFlag() {
        OrderListQuery query = new OrderListQuery();
        query.setStatus("OUTSTANDING");
        query.normalize();

        assertTrue(query.isOutstanding());
        assertNull(query.getStatus());
    }

    @Test
    void keywordFilterIsParameterizedAndMatchesEveryTermAcrossSearchableFields() throws IOException {
        String mapperXml;
        try (var stream = getClass().getClassLoader().getResourceAsStream("mapper/OrderMapper.xml")) {
            if (stream == null) throw new IOException("OrderMapper.xml not found on classpath");
            mapperXml = new String(stream.readAllBytes(), StandardCharsets.UTF_8)
                    .replaceAll("\\s+", " ")
                    .replace("&gt;", ">")
                    .replace("&lt;", "<");
        }

        int filtersStart = mapperXml.indexOf("<sql id=\"filters\">");
        int filtersEnd = mapperXml.indexOf("</sql>", filtersStart);
        assertTrue(filtersStart >= 0 && filtersEnd > filtersStart, "filters fragment must exist");
        String filters = mapperXml.substring(filtersStart, filtersEnd);

        assertTrue(filters.contains("<foreach collection=\"q.keywordTerms\" item=\"term\">"),
                "each search term must be applied separately");
        assertTrue(filters.contains("AND ( "), "terms must be combined with AND");
        assertFalse(filters.contains("${"), "keyword input must only use bound parameters");
        assertTrue(filters.contains("CAST(po.id AS TEXT) = #{term}"));
        assertTrue(filters.contains("strpos(lower(po.invoice_number), lower(#{term})) > 0"));
        assertTrue(filters.contains("strpos(lower(po.reference), lower(#{term})) > 0"));
        assertTrue(filters.contains("strpos(lower(po.notes), lower(#{term})) > 0"));
        assertTrue(filters.contains("strpos(lower(po.internal_notes), lower(#{term})) > 0"));
        assertTrue(filters.contains("strpos(lower(COALESCE(sup.name, from_outlet.name)), lower(#{term})) > 0"));
        assertTrue(filters.contains("strpos(lower(kw_p.name), lower(#{term})) > 0"));
        assertTrue(filters.contains("strpos(lower(kw_op.supplier_code), lower(#{term})) > 0"));

        // Count and page must both apply the same keyword predicate and expose the joined
        // partner names that the keyword predicate reads.
        int countStart = mapperXml.indexOf("<select id=\"count\"");
        int countEnd = mapperXml.indexOf("</select>", countStart);
        String countQuery = mapperXml.substring(countStart, countEnd);
        assertTrue(countQuery.contains("<include refid=\"listJoins\"/>"));
        assertTrue(countQuery.contains("<include refid=\"filters\"/>"));

        int pageStart = mapperXml.indexOf("<select id=\"page\"");
        int pageEnd = mapperXml.indexOf("</select>", pageStart);
        String pageQuery = mapperXml.substring(pageStart, pageEnd);
        assertTrue(pageQuery.contains("<include refid=\"listSelect\"/>"));
        assertTrue(pageQuery.contains("<include refid=\"filters\"/>"));

        assertTrue(mapperXml.contains("<sql id=\"listJoins\"> FROM purchase_order po"));
        assertTrue(mapperXml.contains("<sql id=\"listSelect\">"));
        String listSelect = mapperXml.substring(
                mapperXml.indexOf("<sql id=\"listSelect\">"), mapperXml.indexOf("</sql>", mapperXml.indexOf("<sql id=\"listSelect\">")));
        assertTrue(listSelect.contains("<include refid=\"listJoins\"/>"));
        assertFalse(listSelect.contains("FROM purchase_order po"), "joins must exist only in listJoins");
    }
}
