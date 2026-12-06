package com.upc.computer.training.cache;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import java.util.function.Supplier;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
public class ReferenceRevisionStore {
    private static final String DIRTY=ReferenceRevisionStore.class.getName()+".dirty";
    public static boolean dirty(){return TransactionSynchronizationManager.hasResource(DIRTY);}
    private static void markDirty(){
        if(!dirty()){
            TransactionSynchronizationManager.bindResource(DIRTY,Boolean.TRUE);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){@Override public void afterCompletion(int status){TransactionSynchronizationManager.unbindResourceIfPossible(DIRTY);}});
        }
    }
    private final JdbcTemplate db;private final TransactionTemplate tx;private final ReferenceCacheBackend cache;
    public ReferenceRevisionStore(JdbcTemplate db,PlatformTransactionManager manager,ReferenceCacheBackend cache){this.db=db;this.tx=new TransactionTemplate(manager);this.cache=cache;}
    public long current(){return db.queryForObject("SELECT revision FROM mes_reference_revision WHERE ref_key='production-reference'",Long.class);}
    public void register(String key,long revision){db.update("INSERT IGNORE INTO mes_reference_cache_key(cache_key,revision,expires_at) VALUES(?,?,TIMESTAMPADD(SECOND,600,CURRENT_TIMESTAMP))",key,revision);}
    public <T>T mutate(Supplier<T> change){
        return tx.execute(status->{
            long previous=db.queryForObject("SELECT revision FROM mes_reference_revision WHERE ref_key='production-reference' FOR UPDATE",Long.class);
            markDirty();
            T result=change.get();
            db.update("UPDATE mes_reference_revision SET revision=revision+1 WHERE ref_key='production-reference'");
            db.update("INSERT IGNORE INTO mes_cache_invalidation(cache_key) SELECT cache_key FROM mes_reference_cache_key WHERE revision<=?",previous);
            return result;
        });
    }
    public int retryInvalidations(){
        return tx.execute(status->{
            int done=0;var keys=db.queryForList("SELECT cache_key FROM mes_cache_invalidation WHERE next_attempt_at<=CURRENT_TIMESTAMP ORDER BY cache_key LIMIT 10 FOR UPDATE SKIP LOCKED",String.class);
            for(String key:keys){
                try{cache.delete(key);db.update("DELETE FROM mes_cache_invalidation WHERE cache_key=?",key);db.update("DELETE FROM mes_reference_cache_key WHERE cache_key=?",key);done++;}
                catch(java.io.IOException unavailable){db.update("UPDATE mes_cache_invalidation SET attempt_count=attempt_count+1,next_attempt_at=TIMESTAMPADD(SECOND,2,CURRENT_TIMESTAMP) WHERE cache_key=?",key);}
            }
            db.update("DELETE FROM mes_reference_cache_key WHERE expires_at<CURRENT_TIMESTAMP");return done;
        });
    }
}
