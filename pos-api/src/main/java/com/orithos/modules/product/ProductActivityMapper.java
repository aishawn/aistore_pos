package com.orithos.modules.product;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface ProductActivityMapper {

    @Select("""
            SELECT CAST(EXTRACT(MONTH FROM COALESCE(s.business_date, DATE(s.local_sold_at), DATE(s.created_at))) AS INTEGER) AS month,
                   COALESCE(SUM(si.total_price), 0) AS amount
            FROM sale_item si
            JOIN sale s ON s.id = si.sale_id
            WHERE s.status NOT IN ('VOIDED', 'PARKED')
              AND (si.product_id = #{productId}
                   OR (si.product_id IS NULL AND si.note = (SELECT name FROM product WHERE id = #{productId} LIMIT 1)))
              AND COALESCE(s.business_date, DATE(s.local_sold_at), DATE(s.created_at)) >= CAST(#{from} AS DATE)
              AND COALESCE(s.business_date, DATE(s.local_sold_at), DATE(s.created_at)) < CAST(#{to} AS DATE)
            GROUP BY CAST(EXTRACT(MONTH FROM COALESCE(s.business_date, DATE(s.local_sold_at), DATE(s.created_at))) AS INTEGER)
            """)
    List<MonthAmount> salesByMonth(@Param("productId") Long productId,
                                   @Param("from") String from,
                                   @Param("to") String to);

    @Select("""
            SELECT CAST(EXTRACT(MONTH FROM COALESCE(DATE(po.received_at), po.order_date)) AS INTEGER) AS month,
                   COALESCE(SUM(COALESCE(op.received_quantity, op.ordered_quantity, 0) * COALESCE(op.base_cost, 0)), 0) AS amount
            FROM order_product op
            JOIN purchase_order po ON po.id = op.order_id
            WHERE op.product_id = #{productId}
              AND po.status = 'RECEIVED'
              AND (po.type IS NULL OR po.type <> 'TRANSFER')
              AND COALESCE(DATE(po.received_at), po.order_date) >= CAST(#{from} AS DATE)
              AND COALESCE(DATE(po.received_at), po.order_date) < CAST(#{to} AS DATE)
            GROUP BY CAST(EXTRACT(MONTH FROM COALESCE(DATE(po.received_at), po.order_date)) AS INTEGER)
            """)
    List<MonthAmount> purchasesByMonth(@Param("productId") Long productId,
                                       @Param("from") String from,
                                       @Param("to") String to);

    @Select("""
            SELECT s.id AS sale_id, s.invoice_id, 
                   COALESCE(s.local_sold_at, s.created_at) AS sold_at,
                   si.quantity, si.base_price AS unit_price, si.total_price, u.name AS user_name
            FROM sale_item si
            JOIN sale s ON s.id = si.sale_id
            LEFT JOIN app_user u ON u.id = s.user_id
            WHERE s.status NOT IN ('VOIDED', 'PARKED')
              AND (si.product_id = #{productId}
                   OR (si.product_id IS NULL AND si.note = (SELECT name FROM product WHERE id = #{productId} LIMIT 1)))
            ORDER BY COALESCE(s.local_sold_at, s.created_at) DESC, si.id DESC
            LIMIT 200
            """)
    List<SaleLine> sales(@Param("productId") Long productId);

    @Select("""
            SELECT MAX(COALESCE(s.business_date, DATE(s.local_sold_at), DATE(s.created_at)))
            FROM sale_item si
            JOIN sale s ON s.id = si.sale_id
            WHERE s.status NOT IN ('VOIDED', 'PARKED')
              AND (si.product_id = #{productId}
                   OR (si.product_id IS NULL AND si.note = (SELECT name FROM product WHERE id = #{productId} LIMIT 1)))
            """)
    java.time.LocalDate latestSaleDate(@Param("productId") Long productId);

    @Select("""
            SELECT po.id AS order_id, po.invoice_number, po.reference, po.status, po.type,
                   COALESCE(po.received_at, po.order_date) AS occurred_at,
                   COALESCE(op.received_quantity, op.ordered_quantity, 0) AS quantity,
                   op.base_cost AS unit_cost
            FROM order_product op
            JOIN purchase_order po ON po.id = op.order_id
            WHERE op.product_id = #{productId}
              AND (#{transfer} = 1 AND po.type = 'TRANSFER'
                   OR #{transfer} = 0 AND (po.type IS NULL OR po.type <> 'TRANSFER'))
            ORDER BY COALESCE(po.received_at, po.order_date) DESC, op.id DESC
            LIMIT 200
            """)
    List<OrderLine> orders(@Param("productId") Long productId, @Param("transfer") int transfer);

    @org.apache.ibatis.annotations.Select("""
            <script>
            SELECT si.product_id AS product_id,
                   COALESCE(s.business_date, CAST(s.local_sold_at AS date), CAST(s.created_at AS date)) AS day,
                   COALESCE(SUM(si.quantity), 0) AS quantity
            FROM sale_item si
            INNER JOIN sale s ON s.id = si.sale_id
            WHERE s.status NOT IN ('VOIDED', 'PARKED')
              AND si.product_id IN
              <foreach collection="productIds" item="id" open="(" separator="," close=")">#{id}</foreach>
              AND COALESCE(s.business_date, CAST(s.local_sold_at AS date), CAST(s.created_at AS date)) &gt;= CAST(#{from} AS date)
              AND COALESCE(s.business_date, CAST(s.local_sold_at AS date), CAST(s.created_at AS date)) &lt; CAST(#{to} AS date)
            GROUP BY si.product_id, COALESCE(s.business_date, CAST(s.local_sold_at AS date), CAST(s.created_at AS date))
            </script>
            """)
    List<DailyQuantity> salesQuantityByDay(@Param("productIds") List<Long> productIds,
                                           @Param("from") String from,
                                           @Param("to") String to);

    @Select("""
            <script>
            SELECT si.product_id AS product_id,
                   CAST(date_trunc('week', COALESCE(s.business_date, CAST(s.local_sold_at AS date), CAST(s.created_at AS date))) AS date) AS week_start,
                   COALESCE(SUM(si.total_price), 0) AS revenue
            FROM sale_item si
            INNER JOIN sale s ON s.id = si.sale_id
            WHERE s.status IN ('COMPLETED', 'INCOMPLETE')
              AND s.outlet_id = #{outletId}
              AND si.product_id IN
              <foreach collection="productIds" item="id" open="(" separator="," close=")">#{id}</foreach>
              AND COALESCE(s.business_date, CAST(s.local_sold_at AS date), CAST(s.created_at AS date)) &gt;= CAST(#{from} AS date)
              AND COALESCE(s.business_date, CAST(s.local_sold_at AS date), CAST(s.created_at AS date)) &lt; CAST(#{to} AS date)
            GROUP BY si.product_id,
                     CAST(date_trunc('week', COALESCE(s.business_date, CAST(s.local_sold_at AS date), CAST(s.created_at AS date))) AS date)
            </script>
            """)
    List<WeeklyRevenue> weeklyRevenueByWeek(@Param("productIds") List<Long> productIds,
                                            @Param("outletId") Long outletId,
                                            @Param("from") String from,
                                            @Param("to") String to);

    @Data
    class DailyQuantity {
        private Long productId;
        private LocalDate day;
        private BigDecimal quantity;
    }

    @Data
    class WeeklyRevenue {
        private Long productId;
        private LocalDate weekStart;
        private BigDecimal revenue;
    }

    @Data
    class MonthAmount {
        private Integer month;
        private BigDecimal amount;
    }

    @Data
    class SaleLine {
        @Schema(description = "Sale identifier.", example = "501")
        private Long saleId;
        @Schema(description = "Sale invoice identifier.", example = "INV-2026-001")
        private String invoiceId;
        @Schema(description = "Timestamp when the product was sold.")
        private LocalDateTime soldAt;
        @Schema(description = "Quantity sold.", example = "2")
        private BigDecimal quantity;
        @Schema(description = "Unit price.", example = "12.50")
        private BigDecimal unitPrice;
        @Schema(description = "Line total.", example = "25.00")
        private BigDecimal totalPrice;
        @Schema(description = "User who sold the item.")
        private String userName;
    }

    @Data
    class OrderLine {
        @Schema(description = "Purchase order identifier.", example = "501")
        private Long orderId;
        @Schema(description = "Order or invoice number.", example = "PO-2026-001")
        private String invoiceNumber;
        @Schema(description = "Order reference.")
        private String reference;
        @Schema(description = "Order status.")
        private String status;
        @Schema(description = "Order type.")
        private String type;
        @Schema(description = "Timestamp of the order event.")
        private LocalDateTime occurredAt;
        @Schema(description = "Order quantity.", example = "24")
        private BigDecimal quantity;
        @Schema(description = "Unit cost.", example = "12.50")
        private BigDecimal unitCost;
    }
}
