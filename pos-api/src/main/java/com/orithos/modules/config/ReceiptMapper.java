package com.orithos.modules.config;

import org.apache.ibatis.annotations.*;
import java.util.List;

@Mapper
public interface ReceiptMapper {

    @Select("<script>SELECT * FROM receipt WHERE outlet_id = #{outletId}"
            + "<if test='type != null'> AND type = #{type}</if>"
            + " ORDER BY id DESC</script>")
    List<Receipt> findAll(@Param("type") String type, @Param("outletId") Long outletId);

    @Select("SELECT * FROM receipt WHERE id = #{id} AND outlet_id = #{outletId}")
    Receipt findById(@Param("id") Long id, @Param("outletId") Long outletId);

    @Options(useGeneratedKeys = true, keyProperty = "id")
    @Insert("INSERT INTO receipt (name, type, components, receipt_width, account_receipt, outlet_id) "
            + "VALUES (#{name}, #{type}, #{components}, #{receiptWidth}, #{accountReceipt}, #{outletId})")
    int insert(Receipt r);

    @Update("UPDATE receipt SET name=#{r.name}, type=#{r.type}, components=#{r.components}, "
            + "receipt_width=#{r.receiptWidth}, account_receipt=#{r.accountReceipt} "
            + "WHERE id=#{r.id} AND outlet_id=#{outletId}")
    int update(@Param("r") Receipt r, @Param("outletId") Long outletId);

    @Delete("DELETE FROM receipt WHERE id=#{id} AND outlet_id=#{outletId}")
    int delete(@Param("id") Long id, @Param("outletId") Long outletId);
}
