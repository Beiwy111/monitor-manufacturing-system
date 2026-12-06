package com.upc.computer.training.events;

import java.time.Instant;
import java.util.*;
import org.slf4j.MDC;

/** Versioned immutable wire contract; never carries tokens, passwords or images. */
public record BusinessEvent(String eventId,String eventType,String aggregateId,String occurredAt,int schemaVersion,
                            String traceId,List<Target> recipients,Map<String,Object> data) {
    public record Target(String role,String username) {}
    public static BusinessEvent create(String type,String aggregate,List<Target> recipients,Map<String,Object> data){
        String trace=MDC.get("traceId");if(trace==null||!trace.matches("[0-9a-f]{32}"))trace=UUID.randomUUID().toString().replace("-","");
        return new BusinessEvent(UUID.randomUUID().toString(),type,aggregate,Instant.now().toString(),1,trace,List.copyOf(recipients),Map.copyOf(data));
    }
}
