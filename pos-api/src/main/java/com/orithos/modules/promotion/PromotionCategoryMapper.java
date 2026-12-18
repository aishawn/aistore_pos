package com.orithos.modules.promotion;

import org.apache.ibatis.annotations.*;
import java.util.List;

@Mapper
public interface PromotionCategoryMapper {

    @Select("SELECT pc.* FROM promotion_category pc "
            + "INNER JOIN outlet o ON o.id = pc.outlet_id "
            + "WHERE pc.deleted_at IS NULL AND pc.outlet_id = #{outletId} "
            + "AND o.vendor_id = #{vendorId} AND o.deleted_at IS NULL "
            + "ORDER BY pc.id DESC")
    List<PromotionCategory> findAllForOutlet(@Param("vendorId") Long vendorId,
                                             @Param("outletId") Long outletId);

    @Select("SELECT pc.* FROM promotion_category pc "
            + "INNER JOIN outlet o ON o.id = pc.outlet_id "
            + "WHERE pc.id = #{id} AND pc.outlet_id = #{outletId} "
            + "AND pc.deleted_at IS NULL "
            + "AND o.vendor_id = #{vendorId} AND o.deleted_at IS NULL")
    PromotionCategory findByIdAndOutlet(@Param("id") Long id,
                                        @Param("vendorId") Long vendorId,
                                        @Param("outletId") Long outletId);

    @Options(useGeneratedKeys = true, keyProperty = "id")
    @Insert("INSERT INTO promotion_category (name, mdb_id, show_on_order, include_in_integrations, outlet_id) "
            + "VALUES (#{name}, #{mdbId}, "
            + "CASE WHEN #{showOnOrder} THEN 1 ELSE 0 END, "
            + "CASE WHEN #{includeInIntegrations} THEN 1 ELSE 0 END, #{outletId})")
    int insert(PromotionCategory c);

    @Update("UPDATE promotion_category pc SET name=#{c.name}, "
            + "show_on_order=CASE WHEN #{c.showOnOrder} THEN 1 ELSE 0 END, "
            + "include_in_integrations=CASE WHEN #{c.includeInIntegrations} THEN 1 ELSE 0 END "
            + "WHERE pc.id=#{c.id} AND pc.outlet_id=#{outletId} AND pc.deleted_at IS NULL "
            + "AND EXISTS (SELECT 1 FROM outlet o WHERE o.id=pc.outlet_id "
            + "AND o.vendor_id=#{vendorId} AND o.deleted_at IS NULL)")
    int update(@Param("c") PromotionCategory c,
               @Param("vendorId") Long vendorId,
               @Param("outletId") Long outletId);

    @Update("UPDATE promotion_category pc SET deleted_at = NOW() "
            + "WHERE pc.id=#{id} AND pc.outlet_id=#{outletId} AND pc.deleted_at IS NULL "
            + "AND EXISTS (SELECT 1 FROM outlet o WHERE o.id=pc.outlet_id "
            + "AND o.vendor_id=#{vendorId} AND o.deleted_at IS NULL)")
    int softDelete(@Param("id") Long id,
                   @Param("vendorId") Long vendorId,
                   @Param("outletId") Long outletId);
}
