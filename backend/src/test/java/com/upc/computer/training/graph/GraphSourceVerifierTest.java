package com.upc.computer.training.graph;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.upc.computer.assistant.v2.tools.graphexport.GraphExport;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
class GraphSourceVerifierTest {
    @Test void requiresEverySourceIdentityQuantityAndRelationshipToMatch()throws Exception{
        var source=new GraphExport("1","export",Map.of("orderPk","1"),"a","b",true,List.of(new GraphExport.Node("Order:1","Order","customer_order","1",Map.of("status","APPROVED"))),List.of(),List.of());
        var json=new ObjectMapper();var rows=json.readTree("[{\"id\":\"Order:1\",\"kind\":\"Order\",\"source_table\":\"customer_order\",\"source_id\":\"1\",\"status\":\"APPROVED\"}]");
        assertThatCode(()->GraphSourceVerifier.verify(source,rows,json.createArrayNode())).doesNotThrowAnyException();
        ((com.fasterxml.jackson.databind.node.ObjectNode)rows.get(0)).put("status","PLANNED");assertThatThrownBy(()->GraphSourceVerifier.verify(source,rows,json.createArrayNode())).isInstanceOf(IllegalStateException.class);
        ((com.fasterxml.jackson.databind.node.ObjectNode)rows.get(0)).put("status","APPROVED");((com.fasterxml.jackson.databind.node.ArrayNode)rows).add(rows.get(0).deepCopy());assertThatThrownBy(()->GraphSourceVerifier.verify(source,rows,json.createArrayNode())).isInstanceOf(IllegalStateException.class);
    }
}
