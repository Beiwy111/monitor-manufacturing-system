package com.upc.computer.training.events;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.*;
public class OutboxStore {
    private final JdbcTemplate db;private final ObjectMapper json;private final TransactionTemplate tx;
    public OutboxStore(JdbcTemplate db,ObjectMapper json){this(db,json,new DataSourceTransactionManager(Objects.requireNonNull(db.getDataSource())));}
    public OutboxStore(JdbcTemplate db,ObjectMapper json,PlatformTransactionManager manager){this.db=db;this.json=json;this.tx=new TransactionTemplate(manager);}
    public void append(BusinessEvent event){
        if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Outbox must participate in the business transaction");
        if(!event.eventId().matches("[0-9a-f-]{36}")||!event.traceId().matches("[0-9a-f]{32}")||event.eventType().length()>80||event.aggregateId().length()>100)throw new IllegalArgumentException("Invalid event envelope");
        try{
            String payload=json.writeValueAsString(event);if(payload.length()>64_000)throw new IllegalArgumentException("Event too large");
            db.update("INSERT IGNORE INTO mes_event_outbox(event_id,event_type,aggregate_id,trace_id,payload) VALUES(?,?,?,?,?)",event.eventId(),event.eventType(),event.aggregateId(),event.traceId(),payload);
        }catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalArgumentException("Cannot serialize event envelope",e);}
    }
    public List<Map<String,Object>> claim(String worker){
        return tx.execute(status->{
            var rows=db.query("SELECT event_id,payload FROM mes_event_outbox WHERE (status='PENDING' AND next_attempt_at<=CURRENT_TIMESTAMP) OR (status='SENDING' AND lease_until<CURRENT_TIMESTAMP) ORDER BY created_at,event_id LIMIT 5 FOR UPDATE SKIP LOCKED",(r,n)->Map.<String,Object>of("eventId",r.getString("event_id"),"payload",r.getString("payload")));
            for(var row:rows)db.update("UPDATE mes_event_outbox SET status='SENDING',claimed_by=?,lease_until=TIMESTAMPADD(SECOND,30,CURRENT_TIMESTAMP) WHERE event_id=?",worker,row.get("eventId"));
            return rows;
        });
    }
    public void published(String event,String worker){db.update("UPDATE mes_event_outbox SET status='PUBLISHED',published_at=CURRENT_TIMESTAMP,lease_until=NULL WHERE event_id=? AND claimed_by=? AND status='SENDING'",event,worker);}
    public void retry(String event,String worker){db.update("UPDATE mes_event_outbox SET status='PENDING',attempt_count=attempt_count+1,next_attempt_at=TIMESTAMPADD(SECOND,LEAST(60,POWER(2,attempt_count+1)),CURRENT_TIMESTAMP),lease_until=NULL WHERE event_id=? AND claimed_by=? AND status='SENDING'",event,worker);}
}
