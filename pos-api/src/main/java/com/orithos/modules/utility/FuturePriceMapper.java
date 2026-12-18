package com.orithos.modules.utility;

import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface FuturePriceMapper {

    @Select("""
            <script>
            SELECT * FROM future_price
            WHERE outlet_id = #{outletId}
            <if test="productId != null"> AND product_id = #{productId}</if>
            ORDER BY effective_time DESC LIMIT #{size} OFFSET #{offset}
            </script>
            """)
    List<FuturePrice> page(@Param("productId") Long productId,
                           @Param("outletId") Long outletId,
                           @Param("size") int size,
                           @Param("offset") int offset);

    @Select("""
            <script>
            SELECT COUNT(*) FROM future_price
            WHERE outlet_id = #{outletId}
            <if test="productId != null"> AND product_id = #{productId}</if>
            </script>
            """)
    long count(@Param("productId") Long productId, @Param("outletId") Long outletId);

    @Options(useGeneratedKeys = true, keyProperty = "id")
    @Insert("INSERT INTO future_price (product_id, price_set_id, quantity, price, price_ex, user_id, effective_time) "
            + "VALUES (#{productId}, #{priceSetId}, #{quantity}, #{price}, #{priceEx}, #{userId}, #{effectiveTime})")
    int insert(FuturePrice p);

    @Delete("DELETE FROM future_price WHERE id = #{id}")
    int delete(Long id);
}
