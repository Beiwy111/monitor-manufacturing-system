package com.upc.computer.assistant.v2.runtime;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BusinessQuerySpecTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private BusinessQuerySpec spec(String domain, String where) throws Exception {
        return BusinessQuerySpec.parse(mapper.readTree("{\"version\":1,\"mode\":\"NEW\",\"queries\":[{\"domain\":\""+domain+"\",\"where\":"+where+",\"orderBy\":[],\"limit\":null}],\"unresolved\":[]}"));
    }
    private List<Long> ids(BusinessQuerySpec.Result result) {
        return result.rows().stream().map(r -> ((Number)r.get("record_id")).longValue()).toList();
    }
    @Test void evaluatesNestedLogicWithoutTurningMissingOrMalformedNumbersIntoMatches() throws Exception {
        var s=spec("INVENTORY", """
            {"and":[{"field":"material_name","op":"CONTAINS","value":"板"},
            {"not":{"or":[{"field":"quantity_available","op":"LTE","value":10},
            {"field":"status","op":"EQ","value":"FROZEN"}]}}]}
            """);
        var result=s.apply("INVENTORY",List.of(
            Map.of("record_id",1L,"material_name","PCB板","quantity_available",new BigDecimal("10.01"),"status","NORMAL"),
            Map.of("record_id",2L,"material_name","PCB板","status","NORMAL"),
            Map.of("record_id",3L,"material_name","PCB板","quantity_available","broken","status","NORMAL"),
            Map.of("record_id",4L,"material_name","PCB板","quantity_available",9,"status","NORMAL")));
        assertEquals(List.of(1L),ids(result)); assertEquals(2,result.unknown()); assertEquals(1,result.matched());
    }
    @Test void threeValuedLogicLetsTrueOrUnknownMatchAndFalseAndUnknownReject() throws Exception {
        var rows=List.<Map<String,Object>>of(Map.of("record_id",1L,"status","NORMAL"));
        assertEquals(1,spec("INVENTORY","{\"or\":[{\"field\":\"status\",\"op\":\"EQ\",\"value\":\"NORMAL\"},{\"field\":\"quantity_available\",\"op\":\"GT\",\"value\":1}]}").apply("INVENTORY",rows).matched());
        var result=spec("INVENTORY","{\"and\":[{\"field\":\"status\",\"op\":\"EQ\",\"value\":\"FROZEN\"},{\"field\":\"quantity_available\",\"op\":\"GT\",\"value\":1}]}").apply("INVENTORY",rows);
        assertEquals(0,result.matched()); assertEquals(0,result.unknown());
    }
    @Test void countsAllMatchesBeforeLimitAndSortsNullLastInBothDirectionsWithIdTieBreak() throws Exception {
        for(String direction:List.of("ASC","DESC")) {
            ObjectNode node=(ObjectNode)spec("INVENTORY","null").json();
            ((ObjectNode)node.at("/queries/0")).put("limit",3).putArray("orderBy").addObject().put("field","quantity_available").put("direction",direction);
            var s=BusinessQuerySpec.parse(node);
            var result=s.apply("INVENTORY",List.of(Map.of("record_id",4L),Map.of("record_id",3L,"quantity_available",20),Map.of("record_id",2L,"quantity_available",10),Map.of("record_id",1L,"quantity_available",10)));
            assertEquals(direction.equals("ASC")?List.of(1L,2L,3L):List.of(3L,1L,2L),ids(result)); assertEquals(4,result.matched());
        }
    }
    @Test void comparesDatesAndJdbcTimestampsUsingBusinessLocalTime() throws Exception {
        var s=spec("ALARMS","{\"field\":\"event_at\",\"op\":\"BETWEEN\",\"value\":[\"2026-11-01T00:00:00\",\"2026-11-30T23:59:59\"]}");
        var result=s.apply("ALARMS",List.of(Map.of("record_id",1L,"event_at",Timestamp.valueOf("2026-11-28 12:30:00")),Map.of("record_id",2L,"event_at","not a date"),Map.of("record_id",3L,"event_at","2026-12-01T00:00:00")));
        assertEquals(List.of(1L),ids(result)); assertEquals(1,result.unknown());
        assertEquals(1,spec("ORDER","{\"field\":\"required_delivery_date\",\"op\":\"EQ\",\"value\":\"2026-11-28\"}").apply("ORDER",List.of(Map.of("record_id",1L,"required_delivery_date",java.sql.Date.valueOf("2026-11-28")))).matched());
    }
    @Test void explicitNullChecksDoNotTreatMalformedValuesAsNull() throws Exception {
        var rows=List.<Map<String,Object>>of(Map.of("record_id",1L),Map.of("record_id",2L,"quantity_available","bad"),Map.of("record_id",3L,"quantity_available",0));
        assertEquals(List.of(1L),ids(spec("INVENTORY","{\"field\":\"quantity_available\",\"op\":\"IS_NULL\",\"value\":null}").apply("INVENTORY",rows)));
        var result=spec("INVENTORY","{\"field\":\"quantity_available\",\"op\":\"NOT_NULL\",\"value\":null}").apply("INVENTORY",rows);
        assertEquals(List.of(3L),ids(result)); assertEquals(1,result.unknown());
    }
    @Test void eachDomainAcceptsOnlyItsProjectionAndValidEnums() throws Exception {
        var examples=Map.of("ORDER","APPROVED","INVENTORY","FROZEN","PRODUCTION","PAUSED","QUALITY","CONCESSION","EQUIPMENT","MAINTAINING","AFTERSALES","RESOLVED","MAINTENANCE","TEMPORARY_FIXED","ALARMS","RECEIVED","STOCK_MOVEMENT","PRODUCT_IN");
        for(var e:examples.entrySet()) {
            var s=spec(e.getKey(),"{\"field\":\"status\",\"op\":\"IN\",\"value\":[\""+e.getValue()+"\"]}");
            assertEquals(1,s.apply(e.getKey(),List.of(Map.of("record_id",1L,"status",e.getValue()))).matched(),e.getKey());
            assertThrows(IllegalArgumentException.class,()->spec(e.getKey(),"{\"field\":\"status\",\"op\":\"EQ\",\"value\":\"IMAGINARY\"}"));
        }
        assertThrows(IllegalArgumentException.class,()->spec("ORDER","{\"field\":\"quantity_available\",\"op\":\"GT\",\"value\":2}"));
        assertThrows(IllegalArgumentException.class,()->spec("QUALITY","{\"field\":\"work_order_id\",\"op\":\"EQ\",\"value\":1}"));
    }
    @Test void checksNumericAndStringOperatorsWithoutImplicitOperandCoercion() throws Exception {
        for(String op:List.of("EQ","NE","GT","GTE","LT","LTE")) {
            var result=spec("PRODUCTION","{\"field\":\"planned_quantity\",\"op\":\""+op+"\",\"value\":10}").apply("PRODUCTION",List.of(Map.of("record_id",1L,"planned_quantity",10)));
            assertEquals(Set.of("EQ","GTE","LTE").contains(op)?1:0,result.matched(),op);
        }
        assertEquals(1,spec("EQUIPMENT","{\"field\":\"workshop\",\"op\":\"NOT_IN\",\"value\":[\"A\",\"B\"]}").apply("EQUIPMENT",List.of(Map.of("record_id",1L,"workshop","C"))).matched());
        for(String where:List.of("{\"field\":\"quantity_available\",\"op\":\"GT\",\"value\":\"10\"}","{\"field\":\"quantity_available\",\"op\":\"CONTAINS\",\"value\":10}","{\"field\":\"material_name\",\"op\":\"GT\",\"value\":\"A\"}","{\"field\":\"event_at\",\"op\":\"EQ\",\"value\":\"2026-02-30\"}","{\"field\":\"quantity_available\",\"op\":\"BETWEEN\",\"value\":[20,10]}","{\"field\":\"quantity_available\",\"op\":\"EQ\",\"value\":null}")) assertThrows(IllegalArgumentException.class,()->spec("INVENTORY",where),where);
    }
    @Test void rejectsUnknownKeysMixedNodesAndOversizedExpressions() throws Exception {
        for(String where:List.of("{}","{\"and\":[]}","{\"or\":[null]}","{\"not\":null}","{\"field\":\"record_id; DROP TABLE x\",\"op\":\"EQ\",\"value\":1}","{\"field\":\"record_id\",\"op\":\"EQ\",\"value\":1,\"sql\":\"1=1\"}","{\"and\":[{\"field\":\"record_id\",\"op\":\"EQ\",\"value\":1}],\"or\":[]}")) assertThrows(IllegalArgumentException.class,()->spec("ORDER",where),where);
        String leaf="{\"field\":\"record_id\",\"op\":\"EQ\",\"value\":1}";
        String deep=leaf; for(int i=0;i<6;i++) deep="{\"not\":"+deep+"}";
        String excessiveDepth=deep;
        assertThrows(IllegalArgumentException.class,()->spec("ORDER",excessiveDepth));
        assertThrows(IllegalArgumentException.class,()->spec("ORDER","{\"and\":["+String.join(",",Collections.nCopies(33,leaf))+"]}"));
        assertThrows(IllegalArgumentException.class,()->spec("ORDER","{\"field\":\"record_id\",\"op\":\"IN\",\"value\":["+String.join(",",Collections.nCopies(17,"1"))+"]}"));
    }
    @Test void rejectsUnsupportedEnvelopeAndRequiresClarificationForUnresolvedConcepts() throws Exception {
        ObjectNode valid=(ObjectNode)spec("ORDER","null").json();
        for(String bad:List.of("version","mode","unexpected")) {
            ObjectNode node=valid.deepCopy(); node.put(bad,"bad");
            assertThrows(IllegalArgumentException.class,()->BusinessQuerySpec.parse(node));
        }
        ObjectNode node=valid.deepCopy(); node.putArray("unresolved").add("供应商信用分"); final var unresolved=node;
        assertTrue(assertThrows(IllegalArgumentException.class,()->BusinessQuerySpec.parse(unresolved)).getMessage().contains("供应商信用分"));
        node=valid.deepCopy(); ((ObjectNode)node.at("/queries/0")).put("limit",501); final var over=node;
        assertThrows(IllegalArgumentException.class,()->BusinessQuerySpec.parse(over));
        node=valid.deepCopy(); ((com.fasterxml.jackson.databind.node.ArrayNode)node.get("queries")).add(node.at("/queries/0").deepCopy()); final var duplicate=node;
        assertThrows(IllegalArgumentException.class,()->BusinessQuerySpec.parse(duplicate));
    }
    @Test void derivedFieldsAreTrackedAcrossFiltersAndSortingAndJsonCannotMutateCompiledPredicate() throws Exception {
        var s=spec("ORDER","{\"field\":\"overdue_days\",\"op\":\"GT\",\"value\":0}");
        assertTrue(s.usesField("ORDER","overdue_days")); assertFalse(s.usesField("ORDER","customer_name"));
        ((ObjectNode)s.json().at("/queries/0/where")).put("value",999);
        ((ObjectNode)s.query("ORDER").where()).put("value",999);
        assertEquals(1,s.apply("ORDER",List.of(Map.of("record_id",1L,"overdue_days",1))).matched());
        var sorted=(ObjectNode)spec("ORDER","null").json(); ((ObjectNode)sorted.at("/queries/0")).putArray("orderBy").addObject().put("field","delivery_risk").put("direction","DESC");
        assertTrue(BusinessQuerySpec.parse(sorted).usesField("ORDER","delivery_risk"));
    }
    @Test void catalogRespectsPolicyAndExplainsDifferentEventDates() {
        assertEquals(Set.of("ORDER"),BusinessQueryCatalog.catalog(AssistantReadPolicy.of(3,"CUSTOMER","甲",List.of("customer:orders"))).keySet());
        var catalog=BusinessQueryCatalog.catalog(AssistantReadPolicy.admin());
        assertEquals(9,catalog.size());
        assertTrue(catalog.get("ORDER").toString().contains("下单")); assertTrue(catalog.get("MAINTENANCE").toString().contains("开始"));
    }
    @Test void describesConditionsWithBusinessLabelsAndEnumMeaning() throws Exception {
        var s=spec("INVENTORY","{\"and\":[{\"field\":\"status\",\"op\":\"EQ\",\"value\":\"FROZEN\"},{\"field\":\"quantity_available\",\"op\":\"GT\",\"value\":10}]}");
        assertTrue(s.describe("INVENTORY").contains("冻结"));
        assertTrue(s.describe("INVENTORY").contains("可用数量"));
        assertTrue(s.describe("INVENTORY").contains("且"));
    }
    @Test void summaryUsesBusinessLabelsWithoutCatalogImplementationExplanations() throws Exception {
        var order=spec("ORDER","{\"field\":\"event_at\",\"op\":\"GTE\",\"value\":\"2026-11-01\"}");
        assertEquals("下单日期 大于等于 “2026-11-01”",order.describe("ORDER"));
        assertFalse(order.describe("ORDER").contains("order_date"));
        var node=(ObjectNode)spec("INVENTORY","null").json();
        ((ObjectNode)node.at("/queries/0")).putArray("orderBy").addObject().put("field","event_at").put("direction","DESC");
        assertEquals("全部已授权记录；排序：库存记录更新时间 降序",BusinessQuerySpec.parse(node).describe("INVENTORY"));
        assertEquals("订单审核/流转状态 等于 已审核",spec("ORDER","{\"field\":\"status\",\"op\":\"EQ\",\"value\":\"APPROVED\"}").describe("ORDER"));
        String overdue=spec("ORDER","{\"field\":\"overdue_days\",\"op\":\"GT\",\"value\":0}").describe("ORDER");
        assertFalse(overdue.contains("；")); assertFalse(overdue.contains("发货证据"));
        assertTrue(BusinessQueryCatalog.catalog(AssistantReadPolicy.admin()).get("ORDER").toString().contains("order_date"));
    }
    @Test void rawMaterialQualityCategoryUsesServiceValue() throws Exception {
        assertEquals(1,spec("QUALITY","{\"field\":\"inspection_category\",\"op\":\"EQ\",\"value\":\"RAW_MATERIAL\"}").apply("QUALITY",List.of(Map.of("record_id",1L,"inspection_category","RAW_MATERIAL"))).matched());
    }
    @Test void capsSortKeysAndWholeSpecSizeAcrossIndividuallyValidDomains() throws Exception {
        ObjectNode node=(ObjectNode)spec("INVENTORY","null").json();
        var sort=((ObjectNode)node.at("/queries/0")).putArray("orderBy");
        for(String field:List.of("record_id","event_at","quantity_available","warehouse_code"))sort.addObject().put("field",field).put("direction","ASC");
        assertThrows(IllegalArgumentException.class,()->BusinessQuerySpec.parse(node));
        String leaf="{\"field\":\"search_text\",\"op\":\"CONTAINS\",\"value\":\""+"板".repeat(256)+"\"}";
        var large=(ObjectNode)spec("INVENTORY","{\"and\":["+String.join(",",Collections.nCopies(32,leaf))+"]}").json();
        var second=((ObjectNode)large.at("/queries/0")).deepCopy().put("domain","EQUIPMENT");
        ((com.fasterxml.jackson.databind.node.ArrayNode)large.get("queries")).add(second);
        assertThrows(IllegalArgumentException.class,()->BusinessQuerySpec.parse(large));
    }
}
