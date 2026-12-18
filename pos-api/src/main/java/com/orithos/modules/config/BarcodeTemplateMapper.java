package com.orithos.modules.config;

import org.apache.ibatis.annotations.*;
import java.util.List;

@Mapper
public interface BarcodeTemplateMapper {

    @Select("SELECT * FROM barcode_template WHERE outlet_id = #{outletId} ORDER BY id DESC")
    List<BarcodeTemplate> findAll(@Param("outletId") Long outletId);

    @Select("SELECT * FROM barcode_template WHERE id = #{id} AND outlet_id = #{outletId}")
    BarcodeTemplate findById(@Param("id") Long id, @Param("outletId") Long outletId);

    @Options(useGeneratedKeys = true, keyProperty = "id")
    @Insert("INSERT INTO barcode_template (name, template, recalculate_quantity, outlet_id) "
            + "VALUES (#{name}, #{template}, #{recalculateQuantity}, #{outletId})")
    int insert(BarcodeTemplate b);

    @Update("UPDATE barcode_template SET name=#{b.name}, template=#{b.template}, "
            + "recalculate_quantity=#{b.recalculateQuantity} WHERE id=#{b.id} AND outlet_id=#{outletId}")
    int update(@Param("b") BarcodeTemplate b, @Param("outletId") Long outletId);

    @Delete("DELETE FROM barcode_template WHERE id=#{id} AND outlet_id=#{outletId}")
    int delete(@Param("id") Long id, @Param("outletId") Long outletId);
}
