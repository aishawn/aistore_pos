package com.orithos.modules.ai.sommelier.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.util.List;

@Mapper
public interface SommelierProductMapper {

    List<CatalogRow> listCatalog(@Param("outletId") Long outletId);

    List<CatalogRow> searchCatalog(@Param("outletId") Long outletId, @Param("q") String q);

    CatalogRow findById(@Param("id") Long id, @Param("outletId") Long outletId);

    /**
     * Operator-facing catalogue browse. {@code missing} is one of
     * {@code abv|region|vintage|varietal|profile} and {@code source} is one of
     * {@code curated|parsed|none}; both only narrow the result set.
     */
    List<CatalogueRow> listCatalogue(@Param("outletId") Long outletId,
                                     @Param("q") String q,
                                     @Param("missing") String missing,
                                     @Param("source") String source,
                                     @Param("limit") int limit,
                                     @Param("offset") int offset);

    int countCatalogue(@Param("outletId") Long outletId,
                       @Param("q") String q,
                       @Param("missing") String missing,
                       @Param("source") String source);

    SummaryRow catalogueSummary(@Param("outletId") Long outletId);

    @Insert("""
            INSERT INTO ai_sommelier_feedback
              (outlet_id, user_id, product_id, reaction, profile_json)
            VALUES (#{outletId}, #{userId}, #{productId}, #{reaction}, #{profileJson})
            """)
    int insertFeedback(@Param("outletId") Long outletId,
                       @Param("userId") Long userId,
                       @Param("productId") Long productId,
                       @Param("reaction") String reaction,
                       @Param("profileJson") String profileJson);

    @Data
    class CatalogueRow {
        private Long id;
        private String name;
        private String brandName;
        private String categoryName;
        private String wineType;
        private String varietal;
        private String region;
        private String vintage;
        private Double abv;
        private Double dryness;
        private Double body;
        private Double tannin;
        private Double oak;
        private Double fruitiness;
        private String foodTags;
        private String profileSource;
        private String updatedOn;
        private java.math.BigDecimal price;
        private java.math.BigDecimal stockQuantity;
        private Boolean trackInventory;
    }

    @Data
    class SummaryRow {
        private Long wineLike;
        private Long withProfile;
        private Long curated;
        private Long withAbv;
        private Long withOrigin;
        private Long genericOnly;
    }

    @Data
    class CatalogRow {
        private Long id;
        private String name;
        private String barcode;
        private String description;
        private String image;
        private Double productAbv;
        private String productRegion;
        private String productVintage;
        private String categoryName;
        private String familyName;
        private String brandName;
        private BigDecimal price;
        private BigDecimal promoPrice;
        private BigDecimal stockQuantity;
        private Boolean trackInventory;
        private BigDecimal caseQuantity;
        private String storedWineType;
        private String storedProfileSource;
        private Double storedDryness;
        private Double storedBody;
        private Double storedFruitiness;
        private Double storedOak;
        private Double storedTannin;
        private String storedVarietal;
        private String storedRegion;
        private String storedVintage;
        private String storedAromaTags;
        private String storedPalateTags;
        private String storedFoodTags;
        private String storedFinishNote;
    }
}
