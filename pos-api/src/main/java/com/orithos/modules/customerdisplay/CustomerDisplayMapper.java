package com.orithos.modules.customerdisplay;

import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface CustomerDisplayMapper {

    @Select("SELECT * FROM customer_display WHERE outlet_id = #{outletId} ORDER BY created_at DESC, id DESC")
    List<CustomerDisplay> findAll(@Param("outletId") Long outletId);

    @Select("SELECT * FROM customer_display WHERE id = #{id} AND outlet_id = #{outletId}")
    CustomerDisplay findById(@Param("id") Long id, @Param("outletId") Long outletId);

    @Options(useGeneratedKeys = true, keyProperty = "id")
    @Insert("INSERT INTO customer_display (name, main_colour, text_colour, idle, sale, outlet_id) "
            + "VALUES (#{name}, #{mainColour}, #{textColour}, #{idle}, #{sale}, #{outletId})")
    int insert(CustomerDisplay c);

    @Update("UPDATE customer_display SET name=#{c.name}, main_colour=#{c.mainColour}, "
            + "text_colour=#{c.textColour}, idle=#{c.idle}, sale=#{c.sale} "
            + "WHERE id=#{c.id} AND outlet_id=#{outletId}")
    int update(@Param("c") CustomerDisplay c, @Param("outletId") Long outletId);

    @Delete("DELETE FROM customer_display WHERE id = #{id} AND outlet_id = #{outletId}")
    int delete(@Param("id") Long id, @Param("outletId") Long outletId);
}
