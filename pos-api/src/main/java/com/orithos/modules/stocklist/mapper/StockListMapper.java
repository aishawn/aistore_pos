package com.orithos.modules.stocklist.mapper;

import com.orithos.modules.stocklist.StockListQuery;
import com.orithos.modules.stocklist.StockListRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;
import java.util.List;

@Mapper
public interface StockListMapper {
    List<StockListRow> page(@Param("q") StockListQuery q);
    long count(@Param("q") StockListQuery q);
    List<StockListRow> export(@Param("q") StockListQuery q);

    @Update("""
            UPDATE product_price pp
            SET price = #{price}, quantity = #{quantity}
            WHERE pp.id = #{priceId}
              AND pp.product_id = #{productId}
              AND pp.outlet_id = #{outletId}
              AND EXISTS (
                  SELECT 1
                  FROM product p
                  INNER JOIN outlet o ON o.id = p.outlet_id
                  WHERE p.id = pp.product_id
                    AND p.outlet_id = pp.outlet_id
                    AND p.deleted_at IS NULL
                    AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                        SELECT 1 FROM product catalogue_scope
                        WHERE catalogue_scope.outlet_id = p.outlet_id
                          AND catalogue_scope.deleted_at IS NULL
                          AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
                    AND o.vendor_id = #{vendorId}
                    AND o.deleted_at IS NULL
              )
            """)
    int updatePrice(@Param("priceId") Long priceId,
                    @Param("productId") Long productId,
                    @Param("vendorId") Long vendorId,
                    @Param("outletId") Long outletId,
                    @Param("price") BigDecimal price,
                    @Param("quantity") BigDecimal quantity);
}
