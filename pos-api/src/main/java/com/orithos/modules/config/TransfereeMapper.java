package com.orithos.modules.config;

import org.apache.ibatis.annotations.*;
import java.util.List;

@Mapper
public interface TransfereeMapper {

    @Select("SELECT * FROM transferee WHERE outlet_id = #{outletId} AND deleted_at IS NULL ORDER BY id DESC")
    List<Transferee> findAll(@Param("outletId") Long outletId);

    @Select("SELECT * FROM transferee WHERE id = #{id} AND outlet_id = #{outletId} AND deleted_at IS NULL")
    Transferee findById(@Param("id") Long id, @Param("outletId") Long outletId);

    @Options(useGeneratedKeys = true, keyProperty = "id")
    @Insert("INSERT INTO transferee (name, contact_id, order_automatic_email, email_format, "
            + "send_orders_to_accounts_flow, outlet_id) "
            + "VALUES (#{name}, #{contactId}, #{orderAutomaticEmail}, #{emailFormat}, "
            + "#{sendOrdersToAccountsFlow}, #{outletId})")
    int insert(Transferee t);

    @Update("UPDATE transferee SET name=#{t.name}, contact_id=#{t.contactId}, "
            + "order_automatic_email=#{t.orderAutomaticEmail}, email_format=#{t.emailFormat}, "
            + "send_orders_to_accounts_flow=#{t.sendOrdersToAccountsFlow} "
            + "WHERE id=#{t.id} AND outlet_id=#{outletId} AND deleted_at IS NULL")
    int update(@Param("t") Transferee t, @Param("outletId") Long outletId);

    @Update("UPDATE transferee SET deleted_at = NOW() WHERE id=#{id} AND outlet_id=#{outletId} "
            + "AND deleted_at IS NULL")
    int softDelete(@Param("id") Long id, @Param("outletId") Long outletId);
}
