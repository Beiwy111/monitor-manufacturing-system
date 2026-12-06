package com.upc.computer.assistant.v2.runtime;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.*;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GeneralQueryRuntimeTest {
    final ObjectMapper json=new ObjectMapper();
    final Clock clock=Clock.fixed(Instant.parse("2026-11-28T03:00:00Z"),ZoneOffset.UTC);
    NaturalBusinessReadMapper mapper;
    NaturalLanguageRuntime runtime;
    @BeforeEach void setup(){mapper=mock(NaturalBusinessReadMapper.class);runtime=new NaturalLanguageRuntime(clock,(owner,op)->op.apply(new NaturalLanguageRuntime.Data(mapper,null,AssistantReadPolicy.admin())));}
    @AfterEach void close(){runtime.close();}
    String create(String query,String previous){var body=json.createObjectNode().put("ownerUserId","42").put("query",query);if(previous!=null)body.put("previousRunRef",previous);return (String)runtime.create(body).get("runRef");}
    ObjectNode plan(String domain,String mode,String where) throws Exception {
        var p=(ObjectNode)json.readTree("{\"action\":\"QUERY\",\"intents\":[\""+domain+"\"],\"orderPk\":null,\"orderNo\":null,\"keyword\":null,\"period\":\"CURRENT\",\"question\":\"\"}");
        p.set("querySpec",json.readTree("{\"version\":1,\"mode\":\""+mode+"\",\"queries\":[{\"domain\":\""+domain+"\",\"where\":"+where+",\"orderBy\":[],\"limit\":null}],\"unresolved\":[]}"));return p;
    }
    String role(String domain){return domain.equals("INVENTORY")?"SUPPLY":domain;}
    JsonNode finish(String ref,String role){runtime.begin(ref,role);runtime.complete(ref,role,json.createObjectNode().put("summary","已核对"));return json.valueToTree(runtime.finalizeRun(ref));}
    @Test void allSixAgentsUseTypedCombinationsInsteadOfPhraseRules() throws Exception {
        for(String domain:List.of("ORDER","INVENTORY","PRODUCTION","QUALITY","EQUIPMENT","AFTERSALES")) {
            String field=switch(domain){case "ORDER"->"customer_name";case "INVENTORY","PRODUCTION","QUALITY","AFTERSALES"->"material_name";default->"equipment_name";};
            var rows=List.of(Map.<String,Object>of("record_id",1,field,"目标甲"),Map.<String,Object>of("record_id",2,field,"目标乙"));
            when(mapper.rows(domain,null,null,null,null)).thenReturn(rows);when(mapper.count(domain,null,null,null,null)).thenReturn(2L);
            String ref=create("找出名称含目标且不是目标乙的记录",null);
            var p=plan(domain,"NEW","{\"and\":[{\"field\":\""+field+"\",\"op\":\"CONTAINS\",\"value\":\"目标\"},{\"not\":{\"field\":\""+field+"\",\"op\":\"EQ\",\"value\":\"目标乙\"}}]}");
            assertEquals("QUERY",json.valueToTree(runtime.plan(ref,p)).at("/plan/action").asText());
            var result=finish(ref,role(domain));assertEquals("EVIDENCE_READY",result.path("verdict").asText());
            var o=result.at("/facts/"+domain.toLowerCase()+"/overview");assertEquals(1,o.path("totalRecords").asInt());assertEquals("1",o.at("/rows/0/record_id").asText());
            assertTrue(o.has("appliedQuery"));assertFalse(o.path("truncated").asBoolean());
        }
    }
    @Test void followupUsesFreshAuthorizedIdsAndReplacementRequeries() throws Exception {
        var rows=List.of(Map.<String,Object>of("record_id",1,"equipment_name","机床甲","workshop","A"),Map.<String,Object>of("record_id",2,"equipment_name","机床乙","workshop","B"));
        when(mapper.rows("EQUIPMENT",null,null,null,null)).thenReturn(rows);when(mapper.count("EQUIPMENT",null,null,null,null)).thenReturn(2L);
        String first=create("车间A的设备",null);runtime.plan(first,plan("EQUIPMENT","NEW","{\"field\":\"workshop\",\"op\":\"EQ\",\"value\":\"A\"}"));finish(first,"EQUIPMENT");
        when(mapper.selectedRows("EQUIPMENT",List.of(1L),null,null,Map.of(),null,null,null)).thenReturn(List.of(rows.get(0)));
        String second=create("其中名称包含机床的",first);runtime.plan(second,plan("EQUIPMENT","REFINE","{\"field\":\"equipment_name\",\"op\":\"CONTAINS\",\"value\":\"机床\"}"));
        var result=finish(second,"EQUIPMENT");assertEquals(1,result.at("/facts/equipment/overview/rows").size());
        assertEquals(2,result.at("/facts/equipment/overview/appliedQuery/queries/0/where/and").size());
        verify(mapper,atLeastOnce()).selectedRows("EQUIPMENT",List.of(1L),null,null,Map.of(),null,null,null);
        String third=create("改为车间B",second);runtime.plan(third,plan("EQUIPMENT","REPLACE","{\"field\":\"workshop\",\"op\":\"EQ\",\"value\":\"B\"}"));
        assertEquals("2",finish(third,"EQUIPMENT").at("/facts/equipment/overview/rows/0/record_id").asText());
    }
    @Test void missingContextAndUnsupportedFieldsClarifyWithoutReading() throws Exception {
        for(var p:List.of(plan("ORDER","REFINE","null"),plan("ORDER","NEW","{\"field\":\"password\",\"op\":\"EQ\",\"value\":\"a\"}"))) {
            String ref=create("其中符合条件的",null);
            assertEquals("CLARIFY",json.valueToTree(runtime.plan(ref,p)).at("/plan/action").asText());
        }
        verifyNoInteractions(mapper);
    }
    @Test void customerScopeIsAppliedBeforePredicates() throws Exception {
        var customer=AssistantReadPolicy.of(42,"CUSTOMER","甲公司",List.of("customer:orders"));
        runtime.close();runtime=new NaturalLanguageRuntime(clock,(owner,op)->op.apply(new NaturalLanguageRuntime.Data(mapper,null,customer)));
        when(mapper.rowsAuthorized("ORDER",null,null,null,null,Map.of(),"甲公司",null)).thenReturn(List.of(Map.of("record_id",1,"customer_name","甲公司")));
        when(mapper.countAuthorized("ORDER",null,null,null,null,Map.of(),"甲公司",null)).thenReturn(1L);
        String ref=create("客户为乙公司的订单",null);runtime.plan(ref,plan("ORDER","NEW","{\"field\":\"customer_name\",\"op\":\"EQ\",\"value\":\"乙公司\"}"));
        assertEquals(0,finish(ref,"ORDER").at("/facts/order/overview/rows").size());verify(mapper,never()).rows(any(),any(),any(),any(),any());
        String denied=create("查询设备",null);assertEquals("UNSUPPORTED",json.valueToTree(runtime.plan(denied,plan("EQUIPMENT","NEW","null"))).at("/plan/action").asText());
    }

    @Test void emptySetCannotExpandAndTopNUsesOnlyDisplayedRows() throws Exception {
        when(mapper.rows("ORDER",null,null,null,null)).thenReturn(List.of(Map.of("record_id",1,"customer_name","甲"),Map.of("record_id",2,"customer_name","乙")));
        when(mapper.count("ORDER",null,null,null,null)).thenReturn(2L);
        String empty=create("客户丙",null);runtime.plan(empty,plan("ORDER","NEW","{\"field\":\"customer_name\",\"op\":\"EQ\",\"value\":\"丙\"}"));finish(empty,"ORDER");
        clearInvocations(mapper);
        String next=create("其中全部",empty);runtime.plan(next,plan("ORDER","REFINE","null"));assertEquals(0,finish(next,"ORDER").at("/facts/order/overview/rows").size());verifyNoInteractions(mapper);
        String top=create("前一条订单",null);var p=plan("ORDER","NEW","null");((ObjectNode)p.at("/querySpec/queries/0")).put("limit",1);
        runtime.plan(top,p);var result=finish(top,"ORDER");assertEquals(2,result.at("/facts/order/overview/totalRecords").asInt());assertEquals(1,result.at("/facts/order/overview/rows").size());
        assertTrue(result.at("/facts/order/overview/truncated").asBoolean());
        when(mapper.selectedRows("ORDER",List.of(1L),null,null,Map.of(),null,null,null)).thenReturn(List.of(Map.of("record_id",1,"customer_name","甲")));
        String follow=create("其中客户甲",top);runtime.plan(follow,plan("ORDER","REFINE","{\"field\":\"customer_name\",\"op\":\"EQ\",\"value\":\"甲\"}"));assertEquals(1,finish(follow,"ORDER").at("/facts/order/overview/rows").size());
    }

    @Test void multipleDomainsKeepIndependentConditionsAndSelections() throws Exception {
        when(mapper.rows("EQUIPMENT",null,null,null,null)).thenReturn(List.of(Map.of("record_id",9,"workshop","A")));when(mapper.count("EQUIPMENT",null,null,null,null)).thenReturn(1L);
        when(mapper.rows("ORDER",null,null,null,null)).thenReturn(List.of(Map.of("record_id",1,"customer_name","甲")));when(mapper.count("ORDER",null,null,null,null)).thenReturn(1L);
        var p=plan("ORDER","NEW","null");((com.fasterxml.jackson.databind.node.ArrayNode)p.get("intents")).add("EQUIPMENT");
        ((com.fasterxml.jackson.databind.node.ArrayNode)p.at("/querySpec/queries")).add(plan("EQUIPMENT","NEW","null").at("/querySpec/queries/0"));
        String ref=create("查询订单和设备",null);assertEquals(List.of("ORDER","EQUIPMENT"),runtime.plan(ref,p).get("requiredAgents"));
        runtime.begin(ref,"ORDER");runtime.complete(ref,"ORDER",json.createObjectNode().put("summary","订单"));finish(ref,"EQUIPMENT");
        when(mapper.selectedRows("EQUIPMENT",List.of(9L),null,null,Map.of(),null,null,null)).thenReturn(List.of(Map.of("record_id",9,"workshop","A")));
        String next=create("其中车间A的设备",ref);runtime.plan(next,plan("EQUIPMENT","REFINE","{\"field\":\"workshop\",\"op\":\"EQ\",\"value\":\"A\"}"));assertEquals("9",finish(next,"EQUIPMENT").at("/facts/equipment/overview/rows/0/record_id").asText());
    }

    @Test void persistedRefinementAndRecapRetainPredicates(@org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
        var store=new ConversationScopeStore(directory,"runtime",clock,"local-test-scope-signature-secret");
        runtime.close();runtime=new NaturalLanguageRuntime(clock,(owner,op)->op.apply(new NaturalLanguageRuntime.Data(mapper,null,AssistantReadPolicy.admin())),(role,evidence)->Map.of(),store);
        when(mapper.rows("EQUIPMENT",null,null,null,null)).thenReturn(List.of(Map.of("record_id",9,"workshop","A")));when(mapper.count("EQUIPMENT",null,null,null,null)).thenReturn(1L);
        String first=create("车间A的设备",null);runtime.plan(first,plan("EQUIPMENT","NEW","{\"field\":\"workshop\",\"op\":\"EQ\",\"value\":\"A\"}"));finish(first,"EQUIPMENT");
        runtime.close();runtime=new NaturalLanguageRuntime(clock,(owner,op)->op.apply(new NaturalLanguageRuntime.Data(mapper,null,AssistantReadPolicy.admin())),(role,evidence)->Map.of(),store);
        String second=create("换个说法说明",first);var recap=plan("RECAP","NEW","null");recap.remove("querySpec");
        assertEquals("QUERY",json.valueToTree(runtime.plan(second,recap)).at("/plan/action").asText());assertEquals(1,finish(second,"EQUIPMENT").at("/facts/equipment/overview/rows").size());
        when(mapper.selectedRows("EQUIPMENT",List.of(9L),null,null,Map.of(),null,null,null)).thenReturn(List.of(Map.of("record_id",9,"workshop","A")));
        String third=create("其中车间A",second);runtime.plan(third,plan("EQUIPMENT","REFINE","{\"field\":\"workshop\",\"op\":\"EQ\",\"value\":\"A\"}"));assertEquals(1,finish(third,"EQUIPMENT").at("/facts/equipment/overview/rows").size());
    }
    @Test void legacyRefinementCannotReplaceAnIncompletePredicateRecipe() throws Exception {
        var rows=List.<Map<String,Object>>of(Map.of("record_id",9,"equipment_name","机床甲","workshop","A"));
        when(mapper.rows("EQUIPMENT",null,"机床",null,null)).thenReturn(rows);when(mapper.count("EQUIPMENT",null,"机床",null,null)).thenReturn(1L);
        String first=create("查询机床设备",null);var old=plan("EQUIPMENT","NEW","null");old.remove("querySpec");old.put("keyword","机床");
        assertEquals("QUERY",json.valueToTree(runtime.plan(first,old)).at("/plan/action").asText());finish(first,"EQUIPMENT");
        when(mapper.selectedRows("EQUIPMENT",List.of(9L),null,null,Map.of(),null,null,null)).thenReturn(rows);
        String second=create("其中车间A的",first);runtime.plan(second,plan("EQUIPMENT","REFINE","{\"field\":\"workshop\",\"op\":\"EQ\",\"value\":\"A\"}"));finish(second,"EQUIPMENT");
        String third=create("改为车间B",second);
        assertEquals("CLARIFY",json.valueToTree(runtime.plan(third,plan("EQUIPMENT","REPLACE","{\"field\":\"workshop\",\"op\":\"EQ\",\"value\":\"B\"}"))).at("/plan/action").asText());
    }
}
