package com.upc.computer.assistant.v2.runtime;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class OrderDeliveryConditionTest {
    @Test void equivalentRequestsShareTheSameDerivedCondition() {
        for(String query:List.of("查询逾期订单","查超期订单","哪些订单超过交期还没交完","查询已过交期的订单"))
            assertEquals(new OrderDeliveryCondition(1,Integer.MAX_VALUE,false),OrderDeliveryCondition.parse(query));
        assertNull(OrderDeliveryCondition.parse("查询待审核订单"));
    }
    @Test void dayComparisonsRemainPreciseAndUnknownRowsDoNotMatch() {
        var rows=List.of(Map.<String,Object>of("risk_status","OVERDUE","overdue_days",7L),
            Map.<String,Object>of("risk_status","OVERDUE","overdue_days",8L),Map.<String,Object>of("risk_status","UNKNOWN"));
        assertEquals(1,OrderDeliveryCondition.parse("逾期超过7天").apply(rows).size());
        assertEquals(2,OrderDeliveryCondition.parse("逾期至少7天").apply(rows).size());
        assertEquals(1,OrderDeliveryCondition.parse("逾期不超过7天").apply(rows).size());
        assertEquals(2,OrderDeliveryCondition.parse("逾期7天以上").apply(rows).size());
        assertEquals(1,OrderDeliveryCondition.parse("逾期3到7天").apply(rows).size());
        assertEquals(7L,OrderDeliveryCondition.parse("逾期订单按逾期天数升序排序").apply(rows).get(0).get("overdue_days"));
        assertThrows(IllegalArgumentException.class,()->OrderDeliveryCondition.parse("逾期超过7天且逾期不超过3天"));
        assertThrows(IllegalArgumentException.class,()->OrderDeliveryCondition.parse("未逾期订单"));
        for(String query:List.of("排除逾期订单","不要超期订单","逾期超过7天或逾期小于3天","逾期一周以内","截至昨天的逾期订单","本月逾期订单"))
            assertThrows(IllegalArgumentException.class,()->OrderDeliveryCondition.parse(query),query);
    }
    @Test void referenceDateDoesNotBecomeAnOrderCreationDate() {
        assertEquals(" 查询逾期订单",OrderDeliveryCondition.dateScopeText("今天查询逾期订单"));
        assertEquals("查询今天下单的逾期订单",OrderDeliveryCondition.dateScopeText("查询今天下单的逾期订单"));
        assertTrue(OrderDeliveryCondition.filterKeyword("逾期订单"));
        assertFalse(OrderDeliveryCondition.filterKeyword("客户逾期"));
    }
}
