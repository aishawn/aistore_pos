package com.orithos.modules.pricing;

import org.apache.ibatis.annotations.*;
import java.util.List;

@Mapper
public interface PriceSetMapper {

    @Select("SELECT * FROM price_set WHERE outlet_id = #{outletId} ORDER BY id DESC")
    List<PriceSet> findAll(@Param("outletId") Long outletId);

    @Select("SELECT * FROM price_set WHERE id = #{id} AND outlet_id = #{outletId}")
    PriceSet findById(@Param("id") Long id, @Param("outletId") Long outletId);

    @Options(useGeneratedKeys = true, keyProperty = "id")
    @Insert("INSERT INTO price_set (name, parent_id, outlet_id) VALUES (#{name}, #{parentId}, #{outletId})")
    int insert(PriceSet p);

    @Update("UPDATE price_set SET name=#{p.name}, parent_id=#{p.parentId} "
            + "WHERE id=#{p.id} AND outlet_id=#{outletId}")
    int update(@Param("p") PriceSet p, @Param("outletId") Long outletId);

    @Delete("DELETE FROM price_set WHERE id=#{id} AND outlet_id=#{outletId}")
    int delete(@Param("id") Long id, @Param("outletId") Long outletId);
}
