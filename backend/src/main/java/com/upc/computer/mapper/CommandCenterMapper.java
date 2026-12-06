package com.upc.computer.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import java.util.List;
import java.util.Map;

@Mapper
public interface CommandCenterMapper {
    // Aggregate items before joining the header: quantities cannot multiply header amounts.
    @Select("""
        SELECT o.order_id AS orderId, o.order_no AS orderNo, o.customer_name AS customerName,
               o.order_date AS orderDate, o.audit_status AS status, o.order_amount AS amount,
               COALESCE(i.quantity,0) AS quantity, i.productNames
        FROM customer_order o
        LEFT JOIN (SELECT order_id, SUM(quantity) AS quantity,
                   GROUP_CONCAT(DISTINCT product_name SEPARATOR ' / ') AS productNames
                   FROM customer_order_item GROUP BY order_id) i ON i.order_id=o.order_id
        ORDER BY o.order_date DESC, o.order_id DESC
        """)
    List<Map<String,Object>> orders();

    @Select("""
        SELECT u.customer_name AS customerName, u.shipping_address AS address
        FROM `user` u JOIN role r ON r.role_id=u.role_id
        WHERE UPPER(r.role_code)='CUSTOMER' AND u.status=1 AND r.status=1
        """)
    List<Map<String,Object>> customers();

    @Select("""
        SELECT delivery_id AS deliveryId, order_id AS orderId, receiver_address AS address,
               delivery_quantity AS quantity, delivery_status AS status
        FROM delivery_order ORDER BY delivery_id DESC
        """)
    List<Map<String,Object>> deliveries();
}
