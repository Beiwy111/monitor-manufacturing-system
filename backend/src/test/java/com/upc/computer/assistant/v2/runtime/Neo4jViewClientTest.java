package com.upc.computer.assistant.v2.runtime;

import java.util.*;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class Neo4jViewClientTest {
    static Map<String,Object> valid(){
        return new HashMap<>(Map.of("source","neo4j","scope","uploads","status","READY","revision","a".repeat(64),
            "documents",List.of(Map.of("id","b".repeat(32),"title","sample.pdf")),
            "nodes",List.of(Map.of("id","db:1","labels",List.of("UploadEntity"),"properties",Map.of("name","Mura"))),
            "edges",List.of(),"counts",Map.of("nodes",1,"edges",0,"documents",1),"truncated",false,"limits",Map.of("nodes",2000,"edges",5000)));
    }
    @Test void validatesRequestsAndResponsesWithoutAcceptingArbitraryCypher()throws Exception{
        Neo4jViewClient.validateRequest("public","P01");Neo4jViewClient.validateRequest("uploads","a".repeat(32));
        assertThrows(IllegalArgumentException.class,()->Neo4jViewClient.validateRequest("all",null));
        assertThrows(IllegalArgumentException.class,()->Neo4jViewClient.validateRequest("uploads","../../secrets"));
        assertThrows(IllegalArgumentException.class,()->Neo4jViewClient.validateRequest("public","P01&cypher=MATCH"));
        assertEquals("READY",Neo4jViewClient.validateResponse(valid(),"uploads").get("status"));
        var unknown=valid();unknown.put("password","secret");assertThrows(IOException.class,()->Neo4jViewClient.validateResponse(unknown,"uploads"));
        var props=valid();props.put("nodes",List.of(Map.of("id","db:1","labels",List.of("UploadEntity"),"properties",Map.of("api_key","secret"))));
        assertThrows(IOException.class,()->Neo4jViewClient.validateResponse(props,"uploads"));
        var dangling=valid();dangling.put("edges",List.of(Map.of("id","r:1","source","db:1","target","other","type","REL","properties",Map.of())));
        assertThrows(IOException.class,()->Neo4jViewClient.validateResponse(dangling,"uploads"));
        var wrongCounts=valid();wrongCounts.put("counts",Map.of("nodes",10,"edges",0,"documents",1));
        assertThrows(IOException.class,()->Neo4jViewClient.validateResponse(wrongCounts,"uploads"));
    }
}
