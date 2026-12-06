package com.upc.training.integration;

import com.upc.training.contracts.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.beans.factory.DisposableBean;
import java.io.ObjectInputFilter;
import java.rmi.registry.*;
import java.rmi.server.UnicastRemoteObject;

@Configuration(proxyBeanMethods=false)
public class IntegrationConfiguration {
    @Bean IntegrationQueries integrationQueries(JdbcTemplate db,@Value("${MES_SERVICE_SECRET}")String secret,@Value("${spring.datasource.url}")String url){
        if(secret.length()<32||!(url.contains("/mes_training?")||url.endsWith("/mes_training")))throw new IllegalArgumentException("Explicit isolated read-only integration configuration required");return new IntegrationQueries(db,secret);
    }
    @Bean RmiEndpoint inventoryRmiEndpoint(IntegrationQueries queries,@Value("${mes.integration.rmi-host:127.0.0.1}")String host,@Value("${mes.integration.registry-port:2199}")int registryPort,@Value("${mes.integration.server-port:2200}")int serverPort)throws Exception{return new RmiEndpoint(queries,host,registryPort,serverPort);}
    static class RmiEndpoint implements DisposableBean {
        private final Registry registry;private final InventoryQueryRemote implementation;
        RmiEndpoint(IntegrationQueries queries,String host,int registryPort,int serverPort)throws Exception {
            System.setProperty("java.rmi.server.hostname",host);registry=LocateRegistry.createRegistry(registryPort);
            implementation=request->{var result=queries.inventory(request);org.slf4j.LoggerFactory.getLogger(RmiEndpoint.class).info("inventory_reference trace={} rows={} userId={}",request.identity().traceId(),result.rows().size(),request.identity().userId());return result;};
            ObjectInputFilter filter=info->{if(info.depth()>12||info.references()>256||info.streamBytes()>65536)return ObjectInputFilter.Status.REJECTED;Class<?> type=info.serialClass();if(type==null)return ObjectInputFilter.Status.UNDECIDED;return type.isPrimitive()||type==String.class||type.getName().startsWith("com.upc.training.contracts.")?ObjectInputFilter.Status.ALLOWED:ObjectInputFilter.Status.REJECTED;};
            var stub=UnicastRemoteObject.exportObject(implementation,serverPort,new TimeoutRmiSocketFactory(),null,filter);registry.rebind("InventoryQuery",stub);
        }
        @Override public void destroy()throws Exception{UnicastRemoteObject.unexportObject(implementation,true);UnicastRemoteObject.unexportObject(registry,true);}
    }
}
