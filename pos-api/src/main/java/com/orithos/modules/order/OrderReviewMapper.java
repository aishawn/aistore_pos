package com.orithos.modules.order;

import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface OrderReviewMapper {

    @Select("<script>SELECT r.* FROM order_review r"
            + " JOIN purchase_order po ON po.id = r.order_id"
            + " WHERE po.outlet_id = #{outletId} AND r.outlet_id = #{outletId}"
            + "<if test='orderId != null'> AND r.order_id = #{orderId}</if>"
            + " ORDER BY r.created_at DESC, r.id DESC</script>")
    List<OrderReview> findAll(@Param("outletId") Long outletId, @Param("orderId") Long orderId);

    @Select("SELECT r.* FROM order_review r"
            + " JOIN purchase_order po ON po.id = r.order_id"
            + " WHERE r.id = #{id} AND po.outlet_id = #{outletId} AND r.outlet_id = #{outletId}")
    OrderReview findById(@Param("id") Long id, @Param("outletId") Long outletId);

    @Options(useGeneratedKeys = true, keyProperty = "id")
    @Insert("INSERT INTO order_review (order_id, status, notes, data) "
            + "VALUES (#{orderId}, #{status}, #{notes}, #{data})")
    int insert(OrderReview r);

    @Update("UPDATE order_review SET status=#{status}, notes=#{notes}, data=#{data} WHERE id=#{id}")
    int update(OrderReview r);

    @Delete("DELETE FROM order_review WHERE id = #{id}")
    int delete(Long id);
}
