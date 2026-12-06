package com.upc.computer.training.graph;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.upc.computer.assistant.v2.tools.graphexport.GraphExport;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
class GraphReadBudgetTest {
    @Test void anOversizedExportIsRejectedAsBudgetExceededBeforeReadingAnyGraph(){
        var node=new GraphExport.Node("Order:1","Order","customer_order","1",Map.of());var sql=new GraphExport("1","export",Map.of("orderPk","1"),"a","b",true,Collections.nCopies(5001,node),List.of(),List.of());var reader=new TrainingGraphReader("http://neo4j:7474","x".repeat(32)){@Override protected ArrayNode query(String q,Map<String,Object> p){throw new AssertionError("over-budget export reached graph transport");}};assertThatThrownBy(()->reader.read(sql)).isInstanceOfSatisfying(com.upc.computer.common.BusinessException.class,e->assertThat(e.getCode()).isEqualTo(413));
    }
    @Test void aPublishableSixHundredReportOrderIsNotTruncatedAtOneThousandRelationships(){
        var nodes=new ArrayList<GraphExport.Node>();nodes.add(new GraphExport.Node("Order:1","Order","customer_order","1",Map.of()));nodes.add(new GraphExport.Node("WorkOrder:1","WorkOrder","work_order","1",Map.of()));nodes.add(new GraphExport.Node("Dispatch:1","Dispatch","dispatch_task","1",Map.of()));var edges=new ArrayList<GraphExport.Edge>();for(int i=1;i<=600;i++){String id=""+i;nodes.add(new GraphExport.Node("Report:"+i,"Report","work_report",id,Map.of()));for(var pair:List.of(new String[]{"WorkOrder:1","HAS_REPORT"},new String[]{"Dispatch:1","RECORDED_AS"}))edges.add(new GraphExport.Edge(pair[1]+":work_report:"+i,pair[0],"Report:"+i,pair[1],"work_report",id,"CONFIRMED"));}var sql=new GraphExport("1","export",Map.of("orderPk","1"),"a","b",true,nodes,edges,List.of());
        var json=new ObjectMapper();var reader=new TrainingGraphReader("http://neo4j:7474","x".repeat(32)){
            @Override protected ArrayNode query(String statement,Map<String,Object> parameters){var rows=json.createArrayNode();if(statement.startsWith("SHOW"))return rows.add("read-only");if(statement.startsWith("MATCH (g:"))return rows.add(json.valueToTree(Map.of("id","release","training_source_hash",GraphSnapshotHash.of(sql))));int limit=Integer.parseInt(statement.substring(statement.lastIndexOf("LIMIT ")+6));if(statement.startsWith("MATCH (n:")){for(var n:nodes.subList(0,Math.min(limit,nodes.size()))){var node=json.createObjectNode();node.put("id",n.id()).put("kind",n.kind()).put("source_table",n.source_table()).put("source_id",n.source_id());rows.add(node);}}else for(var e:edges.subList(0,Math.min(limit,edges.size())))rows.add(json.valueToTree(e));return rows;}
        };assertThat(reader.read(sql)).containsEntry("edgeCount",1200).containsEntry("nodeCount",603).containsEntry("sqlMatched",true);
    }
}
