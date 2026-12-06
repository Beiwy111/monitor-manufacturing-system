package com.upc.computer.training.integration;

import com.upc.computer.common.BusinessException;
import com.upc.computer.training.security.TrainingIdentity;
import com.upc.training.contracts.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import java.net.URI;
import java.net.http.*;
import java.rmi.registry.LocateRegistry;
import java.time.Duration;
import java.util.*;

@Component
@ConditionalOnProperty(name="mes.training.integration.enabled",havingValue="true")
public class TrainingIntegrationClient {
    private final TrainingIdentity identity;private final String host,soap,secret;private final int registryPort;
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();
    private volatile InventoryQueryRemote remote;
    public TrainingIntegrationClient(TrainingIdentity identity,@Value("${mes.training.integration.rmi-host}")String host,@Value("${mes.training.integration.registry-port}")int registryPort,@Value("${mes.training.integration.soap-url}")String soap,@Value("${mes.training.service-secret}")String secret){this.identity=identity;this.host=host;this.registryPort=registryPort;this.soap=soap;this.secret=secret;}
    private SignedQuery authority(String purpose,String args){var actor=identity.requireCurrent();return SignedQuery.issue(actor.getUserId(),actor.getUsername(),actor.getRoleCode().toUpperCase(Locale.ROOT),purpose,args,org.slf4j.MDC.get("traceId"),secret);}
    public InventoryQueryResult inventory(String materialCode){
        String code=materialCode==null?"":materialCode.trim();var authority=authority("inventory.query",code);
        try{
            if(remote==null){synchronized(this){if(remote==null)remote=(InventoryQueryRemote)LocateRegistry.getRegistry(host,registryPort,new TimeoutRmiSocketFactory()).lookup("InventoryQuery");}}
            return remote.query(new InventoryQueryRequest(authority,code));
        }catch(QueryAccessException e){throw new BusinessException(e.getCode(),e.getMessage());}
        catch(Exception unavailable){remote=null;throw new BusinessException(503,"库存参考服务暂不可用，实际确认仍以主库为准");}
    }
    public Map<String,Object> trace(String workOrderNo){
        var authority=authority("workorder.trace",workOrderNo);
        try{
            var request=HttpRequest.newBuilder(URI.create(soap)).timeout(Duration.ofMillis(1800)).header("Content-Type","text/xml; charset=UTF-8").header("SOAPAction","\"urn:mes:training/GetWorkOrderTrace\"").header("X-Trace-Id",authority.traceId()).POST(HttpRequest.BodyPublishers.ofString(SoapCodec.request(workOrderNo,authority))).build();
            var response=http.send(request,HttpResponse.BodyHandlers.ofString());return SoapCodec.readResponse(response.body());
        }catch(QueryAccessException e){throw new BusinessException(e.getCode(),e.getMessage());}
        catch(InterruptedException e){Thread.currentThread().interrupt();throw new BusinessException(503,"生产追溯服务暂不可用");}
        catch(Exception e){throw new BusinessException(503,"生产追溯服务暂不可用");}
    }
}
