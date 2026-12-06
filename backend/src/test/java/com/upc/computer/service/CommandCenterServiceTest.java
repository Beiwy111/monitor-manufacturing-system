package com.upc.computer.service;

import com.upc.computer.mapper.CommandCenterMapper;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CommandCenterServiceTest {
    private final CommandCenterService service = new CommandCenterService(mock(CommandCenterMapper.class), new BusinessGeography(), mock(MesPlannerAgentService.class));
    private Map<String,Object> order(long id, String customer, String amount, String qty, String status) {
        return Map.of("orderId",id,"orderNo","CO"+id,"customerName",customer,"amount",new BigDecimal(amount),"quantity",new BigDecimal(qty),"status",status,"orderDate",LocalDate.of(2026,11,15));
    }
    private Map<String,Object> profile(String customer, String address) { return Map.of("customerName",customer,"address",address); }
    private Map<String,Object> delivery(long id, long orderId, String address, String qty, String status) {
        return Map.of("deliveryId",id,"orderId",orderId,"address",address,"quantity",new BigDecimal(qty),"status",status);
    }
    @SuppressWarnings("unchecked") private Map<String,Object> summary(Map<String,Object> result) { return (Map<String,Object>)result.get("summary"); }

    @Test void countsOrderOnceWithMultipleDeliveriesAndDuplicateProfiles() {
        var result = service.aggregate(List.of(order(1,"华创","1000","10","PRODUCING")),
            List.of(profile("华创","深圳市南山区"),profile("华创","深圳市南山区")),
            List.of(delivery(2,1,"北京市朝阳区","3","SHIPPED"),delivery(1,1,"深圳市南山区","2","PREPARED")),LocalDate.of(2026,11,29));
        var s=summary(result);
        assertEquals(1,s.get("orderCount")); assertEquals(1,s.get("customerCount"));
        assertEquals(0,new BigDecimal("1000").compareTo((BigDecimal)s.get("amount")));
        assertEquals(0,new BigDecimal("10").compareTo((BigDecimal)s.get("orderedQty")));
        assertEquals(0,new BigDecimal("3").compareTo((BigDecimal)s.get("shippedQty")));
        assertEquals(0,new BigDecimal("2").compareTo((BigDecimal)s.get("pendingShipQty")));
        var cities=(List<Map<String,Object>>)result.get("cities");
        assertEquals(2,cities.size());
        assertEquals("北京市",cities.stream().filter(c->((Number)c.get("orderCount")).intValue()==1).findFirst().orElseThrow().get("name"));
    }

    @Test void preservesUnknownAndConflictingLocationsWithoutInventingCustomers() {
        var result=service.aggregate(List.of(order(1,"未知客户","100","1","APPROVED"),order(2,"冲突客户","200","2","APPROVED")),
            List.of(profile("冲突客户","深圳市南山区"),profile("冲突客户","北京市朝阳区")),List.of(),LocalDate.of(2026,11,29));
        assertEquals(2,summary(result).get("unlocatedOrders"));
        assertEquals(2,summary(result).get("customerCount"));
        assertEquals(0,summary(result).get("mappedCustomerCount"));
        assertEquals(List.of(),result.get("cities"));
    }

    @Test void excludesRejectedAndCanceledOrdersAndKeepsSixMonthWindows() {
        var result=service.aggregate(List.of(order(1,"A","100","1","REJECTED"),order(2,"B","200","2","CANCELLED"),order(3,"实训客户","300","3","PENDING")),List.of(),List.of(),LocalDate.of(2026,11,29));
        assertEquals(1,summary(result).get("orderCount"));
        assertEquals(1,summary(result).get("trainingOrderCount"));
        var monthly=(List<Map<String,Object>>)result.get("monthlyOrders");
        assertEquals(6,monthly.size()); assertEquals("2026-06",monthly.get(0).get("month"));
        assertEquals(1,monthly.get(5).get("orderCount"));
    }

    @Test void emptyDatabaseIsAnExplicitZeroSnapshot() {
        var result=service.aggregate(List.of(),List.of(),List.of(),LocalDate.of(2026,11,29));
        assertEquals(0,summary(result).get("orderCount"));
        assertEquals(List.of(),result.get("cities"));
        assertEquals(List.of(),result.get("recentOrders"));
    }
}
