package com.upc.computer.assistant.v2.runtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class KnowledgeSpaceClientTest {
    final ObjectMapper json=new ObjectMapper();
    final String release="a".repeat(32),job="b".repeat(32),publicKey="public-space-test-key-123456",privateKey="private-space-test-key-123456";
    HttpServer server;URI endpoint;int status=200;Map<String,Object> response;
    AtomicReference<String> authorization=new AtomicReference<>(),query=new AtomicReference<>();

    @BeforeEach void start()throws Exception{
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        endpoint=URI.create("http://127.0.0.1:"+server.getAddress().getPort()+"/internal/knowledge/space");
        response=fixture("chunk:"+release+":P01:c1");
        server.createContext(endpoint.getPath(),exchange->{
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));query.set(exchange.getRequestURI().getRawQuery());
            byte[] bytes=json.writeValueAsBytes(response);exchange.sendResponseHeaders(status,bytes.length);
            exchange.getResponseBody().write(bytes);exchange.close();
        });server.start();
    }
    @AfterEach void stop(){server.stop(0);}
    KnowledgeSpaceClient client(){return new KnowledgeSpaceClient(endpoint,publicKey,privateKey,true);}
    Map<String,Object> fixture(String id){
        var body=new LinkedHashMap<String,Object>();
        body.put("status","READY");body.put("revision","c".repeat(64));body.put("method","PCA");body.put("dimensions",3);body.put("cacheHit",false);body.put("total",1);
        body.put("points",List.of(Map.of("id",id,"position",List.of(0.,0.,0.),"clusterId","cluster-1")));
        body.put("clusters",List.of(Map.of("id","cluster-1","label","Real source","count",1,"centroid",List.of(0.,0.,0.))));
        body.put("landscape",Map.of("size",2,"bounds",List.of(-1.,1.,-1.,1.),"heights",List.of(.2,.4,1.,.3),
            "clusterIds",List.of("cluster-1","cluster-1","cluster-1","cluster-1")));
        body.put("explainedVariance",List.of(0.,0.,0.));body.put("limitations",List.of("Projection only"));return body;
    }
    @Test void separateCredentialsAndExactNodeIdsSurviveTransport()throws Exception{
        assertEquals(1,client().space("public",release,null).get("total"));assertEquals("Bearer "+publicKey,authorization.get());
        assertEquals("scope=public&release_id="+release,query.get());
        response=fixture(json.writeValueAsString(List.of("chunk",job,"u1")));
        assertEquals(1,client().space("uploads",null,job,1L).get("total"));assertEquals("Bearer "+privateKey,authorization.get());
        assertEquals("scope=uploads&job_id="+job,query.get());
        assertEquals(1,client().space("all",release,job,1L).get("total"));
    }
    @Test void rejectsForeignScopesRawVectorsAndMalformedCoordinates()throws Exception{
        response=fixture(json.writeValueAsString(List.of("chunk",job,"u1")));
        assertThrows(IOException.class,()->client().space("public",release,null));
        response=fixture("chunk:"+release+":P01:c1");
        assertThrows(IOException.class,()->client().space("uploads",null,job,1L));
        response.put("vectors",List.of(1,2,3));assertThrows(IOException.class,()->client().space("public",null,null));
        response=fixture("chunk:"+release+":P01:c1");response.put("points",List.of(Map.of("id","chunk:"+release+":P01:c1",
            "position",List.of(1,2,3,4),"clusterId","cluster-1")));
        assertThrows(IOException.class,()->client().space("public",null,null));
        response=fixture("chunk:"+release+":P01:c1");response.put("total",2);
        assertThrows(IOException.class,()->client().space("public",null,null));
    }
    @Test void rejectsCallerCollectionsUrlsAndInvalidReleaseScope(){
        assertThrows(IllegalArgumentException.class,()->client().space("private",null,null));
        assertThrows(IllegalArgumentException.class,()->client().space("public",null,job));
        assertThrows(IllegalArgumentException.class,()->client().space("uploads",release,null));
        assertThrows(IllegalArgumentException.class,()->client().space("public","../other",null));
        assertThrows(IllegalArgumentException.class,()->new KnowledgeSpaceClient(URI.create("https://example.org/internal/knowledge/space"),publicKey,privateKey,true));
    }
    @Test void propagatesChangedDeletedAndBusyWithoutReturningStaleProjection(){
        status=409;assertThrows(KnowledgeSpaceClient.Changed.class,()->client().space("public",null,null));
        status=404;assertThrows(KnowledgeSpaceClient.Missing.class,()->client().space("uploads",null,job,1L));
        status=429;assertThrows(KnowledgeSpaceClient.Busy.class,()->client().space("public",null,null));
    }

    Map<String,Object> enriched() {
        String id="chunk:"+release+":P01:c1",document="doc:P01:"+"d".repeat(64);
        var body=fixture(id);
        var cluster=new LinkedHashMap<String,Object>();
        cluster.put("id","cluster-1");cluster.put("label","Mura defects");cluster.put("count",1);cluster.put("centroid",List.of(0.,0.,0.));
        cluster.put("keywords",List.of("Mura defects"));cluster.put("summary","Actual source excerpt");cluster.put("summaryKind","EXTRACTIVE");cluster.put("summaryChunkId",id);
        cluster.put("documentCount",1);cluster.put("documents",List.of(Map.of("id",document,"label","Real source","count",1,"chunkIds",List.of(id))));
        cluster.put("representativeChunkIds",List.of(id));cluster.put("representatives",List.of(Map.of("id",id,"documentId",document,"label","Real source","location","page:5","excerpt","Actual source excerpt")));
        body.put("clusters",List.of(cluster));
        var landscape=new LinkedHashMap<String,Object>();landscape.put("size",2);landscape.put("bounds",List.of(-1.,1.,-1.,1.));
        landscape.put("heights",List.of(.2,.4,1.,.3));landscape.put("clusterIds",Collections.nCopies(4,"cluster-1"));
        landscape.put("method","GAUSSIAN_KDE_CV");landscape.put("normalization","LINEAR_RELATIVE_MAX");landscape.put("bandwidth",List.of(.1,.2));
        landscape.put("bandwidthFactor",.6);landscape.put("peakCount",1);landscape.put("sampleCount",1);landscape.put("contourLevels",List.of(.1,.2,.3,.4,.5,.6,.7,.8,.9));
        body.put("landscape",landscape);return body;
    }
    @Test void acceptsBoundedTerrainTopicsWithExactEvidenceAndDensityReceipts()throws Exception{
        response=enriched();assertEquals(response,client().space("public",release,null));
    }
    @Test @SuppressWarnings("unchecked") void rejectsUnknownOrForeignTopicMetadataAndInvalidDensityReceipts(){
        response=enriched();((Map<String,Object>)((List<?>)response.get("clusters")).get(0)).put("vectors",List.of(1,2,3));
        assertThrows(IOException.class,()->client().space("public",release,null));
        response=enriched();((Map<String,Object>)((List<?>)response.get("clusters")).get(0)).put("representativeChunkIds",List.of("foreign"));
        assertThrows(IOException.class,()->client().space("public",release,null));
        response=enriched();((Map<String,Object>)response.get("landscape")).put("bandwidth",List.of(0,.1));
        assertThrows(IOException.class,()->client().space("public",release,null));
        response=enriched();((Map<String,Object>)((List<?>)response.get("clusters")).get(0)).put("documentCount",2);
        assertThrows(IOException.class,()->client().space("public",release,null));
    }
}
