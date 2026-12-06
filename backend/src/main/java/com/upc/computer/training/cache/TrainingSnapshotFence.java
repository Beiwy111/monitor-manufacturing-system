package com.upc.computer.training.cache;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.request.*;
/** A primary durable version fences process-local task snapshots across all MES nodes. */
@Component @ConditionalOnProperty(name="mes.training.cluster.enabled",havingValue="true")
public class TrainingSnapshotFence {
    private final JdbcTemplate db;public TrainingSnapshotFence(JdbcTemplate db){this.db=db;}
    public long current(){return db.queryForObject("SELECT state_version FROM mes_core_runtime_state WHERE state_key='core'",Long.class);}
    public boolean bypass(){
        if(TransactionSynchronizationManager.isActualTransactionActive()&&!TransactionSynchronizationManager.isCurrentTransactionReadOnly())return true;
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes request&&"true".equals(request.getRequest().getHeader("X-MES-Primary"));
    }
}
