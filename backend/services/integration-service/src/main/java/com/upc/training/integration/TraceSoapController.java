package com.upc.training.integration;

import com.upc.training.contracts.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

@RestController
public class TraceSoapController {
    private final IntegrationQueries queries;private final JdbcTemplate db;private final String address,secret;
    public TraceSoapController(IntegrationQueries queries,JdbcTemplate db,@Value("${mes.integration.soap-public-url:http://127.0.0.1:28095/soap}")String address,@Value("${MES_SERVICE_SECRET}")String secret){this.queries=queries;this.db=db;this.address=address;this.secret=secret;}
    @GetMapping(value="/soap",params="wsdl",produces="text/xml;charset=UTF-8") public String wsdl()throws Exception{
        try(var in=new ClassPathResource("work-order-trace.wsdl").getInputStream()){return new String(in.readAllBytes(),StandardCharsets.UTF_8).replace("__SOAP_ADDRESS__",address.replace("&","&amp;").replace("\"","&quot;").replace("<","&lt;"));}
    }
    @PostMapping(value="/soap",consumes={"text/xml","application/soap+xml"},produces="text/xml;charset=UTF-8") public ResponseEntity<String> trace(@RequestBody String body){
        String previous=org.slf4j.MDC.get("traceId");
        try{var request=SoapCodec.parse(body);request.identity().verify(secret,"workorder.trace",request.workOrderNo());org.slf4j.MDC.put("traceId",request.identity().traceId());return ResponseEntity.ok(SoapCodec.response(queries.trace(request.workOrderNo(),request.identity())));}
        catch(QueryAccessException e){return ResponseEntity.status(500).body(SoapCodec.fault(e.getCode(),e.getMessage()));}
        catch(IllegalArgumentException e){return ResponseEntity.status(500).body(SoapCodec.fault(400,"无效的追溯 SOAP 请求"));}
        catch(Exception e){return ResponseEntity.status(500).body(SoapCodec.fault(503,"只读追溯服务暂不可用"));}
        finally{if(previous==null)org.slf4j.MDC.remove("traceId");else org.slf4j.MDC.put("traceId",previous);}
    }
    @GetMapping("/health") public ResponseEntity<Map<String,String>> health(){try{db.queryForObject("SELECT 1",Integer.class);return ResponseEntity.ok(Map.of("status","UP","service","integration"));}catch(Exception e){return ResponseEntity.status(503).body(Map.of("status","DOWN"));}}
}
