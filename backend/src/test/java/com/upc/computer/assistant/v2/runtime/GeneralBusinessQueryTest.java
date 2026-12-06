package com.upc.computer.assistant.v2.runtime;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Exercises the generic read path with actual line/shipment risk arithmetic; only database IO is doubled. */
class GeneralBusinessQueryTest {
    private final ObjectMapper json=new ObjectMapper();
    private final NaturalBusinessReadMapper mapper=mock(NaturalBusinessReadMapper.class);
    private final NaturalLanguageRuntime.Data data=new NaturalLanguageRuntime.Data(mapper,null,AssistantReadPolicy.admin());
    private static final LocalDate TODAY=LocalDate.of(2026,11,28);

    private Map<String,Object> order(long id,String status,String due) {
        var row=new LinkedHashMap<String,Object>();
        row.put("record_id",id);row.put("order_no","SO-"+id);row.put("customer_name","客户甲");row.put("status",status);
        row.put("event_at",LocalDate.of(2026,10,1));row.put("required_delivery_date",due);row.put("search_text","SO-"+id);
        return row;
    }
    private Map<String,Object> line(long order,long id,long material,String due,String quantity,String status) {
        var row=new LinkedHashMap<String,Object>();
        row.put("order_id",order);row.put("order_item_id",id);row.put("material_id",material);row.put("product_name","物料"+material);
        row.put("quantity",quantity);row.put("unit","台");row.put("material_unit","台");row.put("item_status",status);row.put("delivery_date",due);
        return row;
    }
    private Map<String,Object> shipment(long order,long id,long material,Long line,String quantity,String status) {
        var row=new LinkedHashMap<String,Object>();
        row.put("order_id",order);row.put("delivery_id",id);row.put("material_id",material);row.put("mapped_order_item_id",line);
        row.put("delivery_quantity",quantity);row.put("delivery_status",status);row.put("mapping_status",line==null?"UNMAPPED":"MAPPED");
        return row;
    }
    private void source(List<Map<String,Object>> orders,List<Map<String,Object>> lines,List<Map<String,Object>> shipments,long total) {
        when(mapper.rows("ORDER",null,null,null,null)).thenReturn(orders);
        when(mapper.count("ORDER",null,null,null,null)).thenReturn(total);
        var ids=orders.stream().map(row->((Number)row.get("record_id")).longValue()).toList();
        when(mapper.riskLines(ids,null)).thenReturn(lines);when(mapper.riskDeliveries(ids,null)).thenReturn(shipments);
    }
    private BusinessQuerySpec spec(String mode,String where,String ordering,Integer limit) throws Exception {
        return BusinessQuerySpec.parse(json.readTree("{\"version\":1,\"mode\":\""+mode+"\",\"queries\":[{\"domain\":\"ORDER\",\"where\":"+where+",\"orderBy\":"+ordering+",\"limit\":"+limit+"}],\"unresolved\":[]}"));
    }
    private Map<String,Object> read(String where,String ordering,Integer limit) throws Exception {
        return GeneralBusinessQuery.read(data,spec("NEW",where,ordering,limit),Map.of(),"ORDER",TODAY);
    }
    private JsonNode tree(Map<String,Object> facts) {return json.valueToTree(facts);}
    private Map<String,Object> previous(Map<String,Object> facts) {
        return Map.of("scope",Map.of("confirmed",true,"queryReplaceable",true),"querySelections",GeneralBusinessQuery.selections(Map.of("order",facts)));
    }

    @Test void overdueUsesMaximumConfirmedUnfulfilledLineEvenWhenCompanionEvidenceIsUnknown() throws Exception {
        source(List.of(order(1,"APPROVED","2026-11-25")),List.of(
            line(1,11,101,"2026-11-20","100","PENDING"),
            line(1,12,102,"2026-11-15","100","PENDING"),
            line(1,13,103,"2026-10-01",null,"PENDING"),
            line(1,14,104,"2026-11-01","100","DELIVERED")),List.of(
            shipment(1,51,101,11L,"20","SHIPPED"),
            shipment(1,54,104,14L,"100","RECEIVED")),1);
        var result=tree(read("{\"field\":\"overdue_days\",\"op\":\"BETWEEN\",\"value\":[10,15]}","[]",null));
        assertEquals(1,result.at("/overview/totalRecords").asInt());
        assertEquals("13",result.at("/overview/rows/0/overdue_days").asText());
        assertEquals("OVERDUE",result.at("/overview/rows/0/delivery_risk").asText());
        assertEquals("80",result.at("/crossOrderRisk/0/remainingDeliveryQty").asText());
        assertEquals("UNKNOWN",result.at("/crossOrderRisk/2/risk_status").asText());
        assertEquals("RECORDED_FULFILLED",result.at("/crossOrderRisk/3/risk_status").asText());
        assertFalse(result.at("/overview/rows/0").has("search_text"));
        assertTrue(result.path("riskBasis").asText().contains("已证实逾期行的最大天数"));
    }

    @Test void missingDueDateAndAmbiguousShipmentStayUnknownWhileKnownOverdueStillMatches() throws Exception {
        source(List.of(order(1,"APPROVED",null),order(2,"APPROVED","2026-11-15"),order(3,"APPROVED","2026-11-20")),List.of(
            line(1,11,101,null,"100","PENDING"),
            line(2,21,201,null,"100","PENDING"),line(2,22,201,null,"100","PENDING"),
            line(3,31,301,null,"100","PENDING")),List.of(shipment(2,52,201,null,"30","SHIPPED")),3);
        var facts=tree(read("null","[{\"field\":\"overdue_days\",\"direction\":\"DESC\"}]",null));
        assertEquals("3",facts.at("/overview/rows/0/record_id").asText());
        assertEquals("8",facts.at("/overview/rows/0/overdue_days").asText());
        for(int i:List.of(1,2)) {
            assertTrue(facts.at("/overview/rows/"+i+"/overdue_days").isNull());
            assertEquals("UNKNOWN",facts.at("/overview/rows/"+i+"/delivery_risk").asText());
        }
        var filtered=tree(read("{\"not\":{\"field\":\"overdue_days\",\"op\":\"LTE\",\"value\":0}}","[]",null));
        assertEquals(1,filtered.at("/overview/totalRecords").asInt());
        assertEquals(2,filtered.at("/overview/unknownPredicateRecords").asInt());
        assertEquals("3",filtered.at("/overview/rows/0/record_id").asText());
        assertTrue(filtered.path("queryConclusion").asText().contains("2 条记录因字段缺失或无效"));
        assertEquals(0,tree(read("{\"field\":\"overdue_days\",\"op\":\"EQ\",\"value\":0}","[]",null)).at("/overview/totalRecords").asInt());
    }

    @Test void cancelledAndVoidedOrdersAndCancelledLinesAreExcludedFromOverdue() throws Exception {
        source(List.of(order(1,"CANCELLED","2026-10-01"),order(2,"REJECTED","2026-10-01"),order(3,"APPROVED","2026-10-01"),order(4,"APPROVED","2026-11-20")),List.of(
            line(1,11,101,null,"100","PENDING"),line(3,31,301,null,"100","CANCELLED"),line(4,41,401,null,"100","PENDING")),List.of(),4);
        var facts=tree(read("{\"field\":\"delivery_risk\",\"op\":\"EQ\",\"value\":\"OVERDUE\"}","[]",null));
        assertEquals(1,facts.at("/overview/totalRecords").asInt());assertEquals("4",facts.at("/overview/rows/0/record_id").asText());
        var all=tree(read("null","[{\"field\":\"overdue_days\",\"direction\":\"ASC\"}]",null));
        for(int i:List.of(0,1,2)) {
            assertEquals("0",all.at("/overview/rows/"+i+"/overdue_days").asText());
            assertEquals("EXCLUDED",all.at("/crossOrderRisk/"+i+"/risk_status").asText());
        }
    }

    @Test void preparedAndCancelledShipmentsDoNotEraseRecordedOutstandingDelivery() throws Exception {
        source(List.of(order(1,"APPROVED","2026-11-20")),List.of(line(1,11,101,null,"100","PENDING")),List.of(
            shipment(1,51,101,11L,"100","PREPARED"),shipment(1,52,101,11L,"100","CANCELLED"),shipment(1,53,101,11L,"30","SHIPPED")),1);
        var result=tree(read("{\"field\":\"delivery_risk\",\"op\":\"EQ\",\"value\":\"OVERDUE\"}","[]",null));
        assertEquals(1,result.at("/overview/totalRecords").asInt());
        assertEquals("70",result.at("/crossOrderRisk/0/remainingDeliveryQty").asText());
        assertEquals("8",result.at("/overview/rows/0/overdue_days").asText());
    }

    @Test void countsAllMatchingOrdersBeforeTopLimitAndCapturesOnlyDisplayedSelection() throws Exception {
        source(List.of(order(1,"APPROVED","2026-11-25"),order(2,"APPROVED","2026-11-10"),order(3,"APPROVED","2026-11-15")),List.of(
            line(1,11,101,null,"100","PENDING"),line(2,21,201,null,"100","PENDING"),line(3,31,301,null,"100","PENDING")),List.of(),3);
        var facts=read("{\"field\":\"overdue_days\",\"op\":\"GT\",\"value\":0}","[{\"field\":\"overdue_days\",\"direction\":\"DESC\"}]",1);
        var result=tree(facts);
        assertEquals(3,result.at("/overview/totalRecords").asInt());assertEquals(1,result.at("/overview/returnedRecords").asInt());
        assertTrue(result.at("/overview/truncated").asBoolean());assertTrue(result.at("/overview/sourceComplete").asBoolean());
        assertEquals("2",result.at("/overview/rows/0/record_id").asText());assertEquals(1,result.path("crossOrderRisk").size());
        assertEquals(2,result.at("/crossOrderRisk/0/order_id").asInt());
        var selections=GeneralBusinessQuery.selections(Map.of("order",facts));
        assertEquals(Map.of("complete",true,"ids",List.of(2L)),selections.get("ORDER"));
        assertEquals(Map.of("ORDER",List.of(2L)),GeneralBusinessQuery.bind(spec("REFINE","null","[]",null),previous(facts)));
    }

    @Test void incompleteSourceCannotClaimExactTotalOrBecomeRefinementScopeEvenWhenReturnedRowsFitLimit() throws Exception {
        source(List.of(order(1,"APPROVED","2026-11-20")),List.of(line(1,11,101,null,"100","PENDING")),List.of(),10);
        var facts=read("{\"field\":\"overdue_days\",\"op\":\"GT\",\"value\":0}","[]",5);
        var result=tree(facts);
        assertTrue(result.at("/overview/totalRecords").isNull());assertEquals(1,result.at("/overview/returnedRecords").asInt());
        assertFalse(result.at("/overview/sourceComplete").asBoolean());assertTrue(result.at("/overview/truncated").asBoolean());
        assertTrue(result.path("queryConclusion").asText().contains("无法确定全部匹配数量"));
        assertEquals(Map.of("complete",false,"ids",List.of()),GeneralBusinessQuery.selections(Map.of("order",facts)).get("ORDER"));
        assertThrows(IllegalArgumentException.class,()->GeneralBusinessQuery.bind(spec("REFINE","null","[]",null),previous(facts)));
    }

    @Test void unknownSourceCountDoesNotTurnAnEmptyReadIntoConfirmedEmptySelection() throws Exception {
        source(List.of(),List.of(),List.of(),-1);
        var facts=read("null","[]",null);
        var result=tree(facts);
        assertTrue(result.at("/overview/totalRecords").isNull());assertEquals(0,result.at("/overview/returnedRecords").asInt());
        assertFalse(result.at("/overview/sourceComplete").asBoolean());assertTrue(result.at("/overview/truncated").asBoolean());
        assertEquals(Map.of("complete",false,"ids",List.of()),GeneralBusinessQuery.selections(Map.of("order",facts)).get("ORDER"));
        assertThrows(IllegalArgumentException.class,()->GeneralBusinessQuery.bind(spec("REFINE","null","[]",null),previous(facts)));
    }
}
