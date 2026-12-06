package com.upc.computer.assistant.v2.runtime;

import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class UploadKnowledgeClientTest {
    static Map<String,Object> hit() {
        var h=new LinkedHashMap<String,Object>();
        h.put("document_id","a".repeat(32));h.put("release_id","a".repeat(32));h.put("chunk_id",UUID.randomUUID().toString());
        h.put("document_version","b".repeat(64));h.put("evidence_ref","upload:"+h.get("document_id")+":"+h.get("chunk_id")+":"+h.get("document_version"));
        h.put("authority_type","PRIVATE_UPLOAD");h.put("scope","USER_UPLOADS");h.put("index_revision","generation-one");
        h.put("title","guide.txt");h.put("text","Pump A uses Valve B.");h.put("location","section:1");h.put("location_type","document");
        h.put("page_start",1);h.put("page_end",1);h.put("retrieval_source","vector");h.put("owner_id",1);return h;
    }
    @Test void permissionsProvenanceAndRevocation() {
        var calls=new AtomicInteger();var h=hit();
        var client=new UploadKnowledgeClient((path,body,owner)->{
            calls.incrementAndGet();return path.endsWith("validate")?Map.of("valid",false):Map.of("status","MATCHES","scope","USER_UPLOADS","authority_type","PRIVATE_UPLOAD",
                "graph_status","NOT_REQUESTED","hits",List.of(h),"graph_paths",List.of(),"owner_id",owner);
        });
        var denied=client.retrieve("我上传的资料",false,AssistantReadPolicy.of(2,"QC",null,List.of()));
        assertEquals("UNAVAILABLE",denied.get("status"));assertEquals(1,calls.get());
        h.put("owner_id",2);
        var own=client.retrieve("我的私有库",false,AssistantReadPolicy.of(2,"QC",null,List.of()));
        assertEquals("MATCHES",own.get("status"));
        assertFalse(client.validate(own,AssistantReadPolicy.admin()));
        h.put("owner_id",1);
        var bundle=client.retrieve("我上传的资料",false,AssistantReadPolicy.admin());
        assertEquals("MATCHES",bundle.get("status"));assertEquals(1,((List<?>)bundle.get("hits")).size());
        assertFalse(client.validate(bundle,AssistantReadPolicy.admin()));
        h.put("evidence_ref","upload:forged");
        assertEquals("UNAVAILABLE",client.retrieve("我上传的资料",false,AssistantReadPolicy.admin()).get("status"));
    }
}
