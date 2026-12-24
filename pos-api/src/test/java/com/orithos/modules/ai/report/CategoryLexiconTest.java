package com.orithos.modules.ai.report;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CategoryLexiconTest {

    @Test
    void beerClassExpandsToEnglish() {
        List<String> terms = CategoryLexicon.searchTerms("啤酒类");
        assertTrue(terms.contains("啤酒"));
        assertTrue(terms.stream().anyMatch(t -> t.equalsIgnoreCase("beer")));
    }

    @Test
    void expandLikeAddsEnglishToken() {
        String sql = "SELECT 1 FROM ai_rpt_product p WHERE p.category_name LIKE '%啤酒%' LIMIT 1";
        String expanded = CategoryLexicon.expandLikePredicates(sql);
        assertTrue(expanded.contains("Beer") || expanded.toLowerCase().contains("beer"));
        assertTrue(expanded.contains("啤酒"));
        assertTrue(expanded.contains(" OR "));
    }

    @Test
    void unknownCategoryStaysSingleTerm() {
        assertEquals(List.of("Furniture"), CategoryLexicon.searchTerms("Furniture"));
        String sql = "SELECT 1 FROM ai_rpt_product p WHERE p.name LIKE '%Furniture%' LIMIT 1";
        assertEquals(sql, CategoryLexicon.expandLikePredicates(sql));
    }

    @Test
    void cashierCategoriesExpandAcrossRealCatalogueAliases() {
        assertTrue(CategoryLexicon.searchTerms("红酒").contains("red wine"));
        assertTrue(CategoryLexicon.searchTerms("葡萄酒").contains("white wine"));
        assertTrue(CategoryLexicon.searchTerms("wine").contains("sparkling wine"));
        assertTrue(CategoryLexicon.searchTerms("苹果酒").contains("cider"));
        assertTrue(CategoryLexicon.searchTerms("零食").contains("chips"));
        assertTrue(CategoryLexicon.searchTerms("饮料").contains("sprites"));
        assertTrue(CategoryLexicon.searchTerms("威士忌").contains("whisky"));
        List<String> redWine = CategoryLexicon.searchTerms("红酒");
        assertEquals(4, redWine.size());
        assertTrue(redWine.containsAll(List.of("红酒", "红葡萄酒", "red wine", "red wines")));
    }
}
