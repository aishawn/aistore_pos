package com.orithos.modules.ticket;

import org.apache.ibatis.annotations.*;
import java.util.List;

@Mapper
public interface ShelfTicketMapper {

    @Select("SELECT * FROM shelf_ticket WHERE outlet_id = #{outletId} ORDER BY created_at DESC, id DESC")
    List<ShelfTicket> findAll(@Param("outletId") Long outletId);

    @Select("SELECT * FROM shelf_ticket WHERE id = #{id} AND outlet_id = #{outletId}")
    ShelfTicket findById(@Param("id") Long id, @Param("outletId") Long outletId);

    @Options(useGeneratedKeys = true, keyProperty = "id")
    @Insert("INSERT INTO shelf_ticket (product_id, outlet_id, user_id) "
            + "VALUES (#{productId}, #{outletId}, #{userId})")
    int insert(ShelfTicket t);

    @Delete("DELETE FROM shelf_ticket WHERE id = #{id}")
    int delete(Long id);
}
