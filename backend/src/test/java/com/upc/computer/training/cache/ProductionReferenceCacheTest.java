package com.upc.computer.training.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import static org.assertj.core.api.Assertions.*;

class ProductionReferenceCacheTest {
    static class MemoryBackend implements ReferenceCacheBackend {
        Map<String,byte[]> values=new HashMap<>();boolean offline;
        public byte[] get(String key)throws java.io.IOException{if(offline)throw new java.io.IOException();return values.get(key);}
        public void set(String key,byte[] value,int ttl)throws java.io.IOException{if(offline)throw new java.io.IOException();values.put(key,value);}
        public void delete(String key)throws java.io.IOException{if(offline)throw new java.io.IOException();values.remove(key);}
    }
    JdbcTemplate db;ReferenceRevisionStore revisions;ProductionReferenceCache cache;MemoryBackend backend;ObjectMapper json=new ObjectMapper();AtomicInteger loads;
    @BeforeEach void setup(){
        var source=new DriverManagerDataSource("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1","sa","");db=new JdbcTemplate(source);
        db.execute("CREATE TABLE mes_reference_revision(ref_key VARCHAR(40) PRIMARY KEY,revision BIGINT)");db.update("INSERT INTO mes_reference_revision VALUES('production-reference',0)");
        db.execute("CREATE TABLE mes_reference_cache_key(cache_key VARCHAR(200) PRIMARY KEY,revision BIGINT,expires_at TIMESTAMP)");
        db.execute("CREATE TABLE mes_cache_invalidation(cache_key VARCHAR(200) PRIMARY KEY,attempt_count INT DEFAULT 0,next_attempt_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
        db.execute("CREATE TABLE reference_source(id INT PRIMARY KEY,label VARCHAR(100))");db.update("INSERT INTO reference_source VALUES(1,'old')");
        backend=new MemoryBackend();revisions=new ReferenceRevisionStore(db,new DataSourceTransactionManager(source),backend);cache=new ProductionReferenceCache(revisions,backend,json);loads=new AtomicInteger();
    }
    Object read(String scope){return cache.get(scope,"bom",json.getTypeFactory().constructMapType(LinkedHashMap.class,String.class,String.class),()->{loads.incrementAndGet();return Map.of("label",db.queryForObject("SELECT label FROM reference_source",String.class));});}
    @Test void firstReadLoadsContentAndSecondReadHitsWithoutReloading(){assertThat(read("planner:a")).isEqualTo(Map.of("label","old"));read("planner:a");assertThat(loads.get()).isEqualTo(1);}
    @Test void committedChangeInvalidatesOldContentEvenBeforePhysicalDeletion(){
        read("planner:a");revisions.mutate(()->db.update("UPDATE reference_source SET label='new'"));assertThat(read("planner:a")).isEqualTo(Map.of("label","new"));assertThat(loads.get()).isEqualTo(2);assertThat(revisions.current()).isEqualTo(1);
    }
    @Test void rolledBackChangeCannotPublishANewGeneration(){
        read("planner:a");assertThatThrownBy(()->revisions.mutate(()->{db.update("UPDATE reference_source SET label='wrong'");throw new IllegalStateException("rollback");})).isInstanceOf(IllegalStateException.class);
        assertThat(read("planner:a")).isEqualTo(Map.of("label","old"));assertThat(revisions.current()).isZero();assertThat(db.queryForObject("SELECT COUNT(*) FROM mes_cache_invalidation",Integer.class)).isZero();
    }
    @Test void cacheOutageFallsBackAndAStaleGenerationCannotReturnAfterRecovery(){
        read("planner:a");backend.offline=true;revisions.mutate(()->db.update("UPDATE reference_source SET label='new'"));assertThat(read("planner:a")).isEqualTo(Map.of("label","new"));revisions.retryInvalidations();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM mes_cache_invalidation",Integer.class)).isPositive();backend.offline=false;assertThat(read("planner:a")).isEqualTo(Map.of("label","new"));
        db.update("UPDATE mes_cache_invalidation SET next_attempt_at=DATEADD('SECOND',-1,CURRENT_TIMESTAMP)");revisions.retryInvalidations();assertThat(db.queryForObject("SELECT COUNT(*) FROM mes_cache_invalidation",Integer.class)).isZero();
    }
    @Test void trustedScopesDoNotShareCachedResults(){read("planner:a");read("planner:b");read("planner:a");assertThat(loads.get()).isEqualTo(2);}
    @Test void nestedPreviewCannotPublishRolledBackReferenceValues(){
        assertThatThrownBy(()->revisions.mutate(()->{
            db.update("UPDATE reference_source SET label='uncommitted'");
            try(var preview=ReferenceReadContext.open(true)){assertThat(read("planner:a")).isEqualTo(Map.of("label","uncommitted"));}
            throw new IllegalStateException("rollback");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(read("planner:a")).isEqualTo(Map.of("label","old"));
    }
    @Test void nestedPreviewInsideReferenceEditMustReadItsOwnFreshValues(){
        read("planner:a");var observed=new java.util.concurrent.atomic.AtomicReference<Object>();
        revisions.mutate(()->{db.update("UPDATE reference_source SET label='new'");try(var preview=ReferenceReadContext.open(true)){observed.set(read("planner:a"));}return null;});
        assertThat(observed.get()).isEqualTo(Map.of("label","new"));
    }
}
