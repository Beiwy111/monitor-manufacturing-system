package com.upc.computer.training.cache;
import com.fasterxml.jackson.databind.*;
import java.util.function.Supplier;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
public class ProductionReferenceCache {
    private final ReferenceRevisionStore versions;private final ReferenceCacheBackend cache;private final ObjectMapper json;
    private final AtomicLong hits=new AtomicLong(),misses=new AtomicLong(),loads=new AtomicLong(),fallbacks=new AtomicLong();
    public ProductionReferenceCache(ReferenceRevisionStore versions,ReferenceCacheBackend cache,ObjectMapper json){this.versions=versions;this.cache=cache;this.json=json;}
    public <T>T get(String scope,String type,JavaType valueType,Supplier<T> load){
        if(ReferenceRevisionStore.dirty()){loads.incrementAndGet();return load.get();}
        long revision=ReferenceReadContext.generation(versions::current);final String key;
        try{key="mes:training:v1:production-reference:"+HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest((scope+"|"+type+"|"+revision).getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
        try{byte[] value=cache.get(key);if(value!=null){T parsed=json.readValue(value,valueType);if(parsed!=null){hits.incrementAndGet();return parsed;}}}
        catch(java.io.IOException invalidOrUnavailable){fallbacks.incrementAndGet();}
        misses.incrementAndGet();loads.incrementAndGet();T value=load.get();
        try{
            byte[] encoded=json.writeValueAsBytes(value);versions.register(key,revision);
            Runnable publish=()->{try{cache.set(key,encoded,300);}catch(java.io.IOException unavailable){fallbacks.incrementAndGet();}};
            if(org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()){
                org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(new org.springframework.transaction.support.TransactionSynchronization(){@Override public void afterCommit(){publish.run();}});
            }else publish.run();
        }
        catch(Exception unavailable){fallbacks.incrementAndGet();}
        return value;
    }
    public Map<String,Long> stats(){return Map.of("hits",hits.get(),"misses",misses.get(),"contentLoads",loads.get(),"fallbacks",fallbacks.get());}
}
