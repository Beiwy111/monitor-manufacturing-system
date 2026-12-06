package com.upc.computer.training.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.upc.computer.training.security.TrainingIdentity;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="mes.training.cache.enabled",havingValue="true")
public class ReferenceCacheConfiguration {
    @Bean ReferenceCacheBackend referenceCacheBackend(@Value("${mes.training.cache.host}")String host,@Value("${mes.training.cache.port:11211}")int port){return new MemcachedBackend(host,port);}
    @Bean ReferenceRevisionStore referenceRevisionStore(JdbcTemplate db,PlatformTransactionManager tx,ReferenceCacheBackend cache){return new ReferenceRevisionStore(db,tx,cache);}
    @Bean ProductionReferenceCache productionReferenceCache(ReferenceRevisionStore versions,ReferenceCacheBackend cache,ObjectMapper json){return new ProductionReferenceCache(versions,cache,json);}
    @Bean ReferenceCacheInterceptor referenceCacheInterceptor(ProductionReferenceCache cache,org.springframework.beans.factory.ObjectProvider<TrainingIdentity> actor,ObjectMapper json){return new ReferenceCacheInterceptor(cache,actor,json);}
    @Bean ReferenceWriteAspect referenceWriteAspect(ReferenceRevisionStore versions){return new ReferenceWriteAspect(versions);}
    @Bean InvalidationSchedule referenceInvalidationSchedule(ReferenceRevisionStore versions){return new InvalidationSchedule(versions);}
    static class InvalidationSchedule {
        private final ReferenceRevisionStore versions;InvalidationSchedule(ReferenceRevisionStore versions){this.versions=versions;}
        @Scheduled(fixedDelay=1000,initialDelay=3000) public void retry(){versions.retryInvalidations();}
    }
}
