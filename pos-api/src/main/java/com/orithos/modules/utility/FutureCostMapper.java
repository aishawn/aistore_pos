package com.orithos.modules.utility;

import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface FutureCostMapper {

    @Select("""
            <script>
            SELECT * FROM future_cost
            WHERE outlet_id = #{outletId}
            <if test="productId != null"> AND product_id = #{productId}</if>
            ORDER BY effective_time DESC LIMIT #{size} OFFSET #{offset}
            </script>
            """)
    List<FutureCost> page(@Param("productId") Long productId,
                          @Param("outletId") Long outletId,
                          @Param("size") int size,
                          @Param("offset") int offset);

    @Select("""
            <script>
            SELECT COUNT(*) FROM future_cost
            WHERE outlet_id = #{outletId}
            <if test="productId != null"> AND product_id = #{productId}</if>
            </script>
            """)
    long count(@Param("productId") Long productId, @Param("outletId") Long outletId);

    @Options(useGeneratedKeys = true, keyProperty = "id")
    @Insert("INSERT INTO future_cost (product_id, supplier_id, quantity, cost, cost_ex, user_id, effective_time) "
            + "VALUES (#{productId}, #{supplierId}, #{quantity}, #{cost}, #{costEx}, #{userId}, #{effectiveTime})")
    int insert(FutureCost c);

    @Delete("DELETE FROM future_cost WHERE id = #{id}")
    int delete(Long id);
}
