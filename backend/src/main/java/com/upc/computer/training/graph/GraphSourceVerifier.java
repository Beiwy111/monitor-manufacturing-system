package com.upc.computer.training.graph;
import com.fasterxml.jackson.databind.JsonNode;
import com.upc.computer.assistant.v2.tools.graphexport.GraphExport;
import java.math.BigDecimal;
import java.util.*;

/** Graph identity and facts must agree with the authoritative SQL projection. */
public final class GraphSourceVerifier {
    private GraphSourceVerifier() {}
    public static void verify(GraphExport source,JsonNode nodes,JsonNode edges){
        if(!nodes.isArray()||!edges.isArray()||nodes.size()!=source.nodes().size()||edges.size()!=source.edges().size())fail();
        var actual=new HashMap<String,JsonNode>();for(var n:nodes)if(actual.put(n.path("id").asText(),n)!=null)fail();
        for(var n:source.nodes()){
            var p=actual.get(n.id());if(p==null||!same(p,"kind",n.kind())||!same(p,"source_table",n.source_table())||!same(p,"source_id",n.source_id()))fail();
            for(var entry:n.properties().entrySet()){
                var value=p.get(entry.getKey());if(value==null||value.isNull())fail();
                if(entry.getValue() instanceof Number){try{if(new BigDecimal(value.asText()).compareTo(new BigDecimal(entry.getValue().toString()))!=0)fail();}catch(NumberFormatException bad){fail();}}
                else if(!value.asText().equals(entry.getValue().toString()))fail();
            }
        }
        actual.clear();for(var e:edges)if(actual.put(e.path("id").asText(),e)!=null)fail();
        for(var e:source.edges()){
            var p=actual.get(e.id());if(p==null||!same(p,"source",e.source())||!same(p,"target",e.target())||!same(p,"type",e.type())||!same(p,"source_table",e.source_table())||!same(p,"source_id",e.source_id())||!same(p,"reliability",e.reliability()))fail();
        }
    }
    private static boolean same(JsonNode node,String key,String value){return value.equals(node.path(key).asText());}
    private static void fail(){throw new IllegalStateException("Graph source records differ from SQL");}
}
