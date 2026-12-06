package com.upc.computer.training.events;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class NotificationDeliveryTest {
    JdbcTemplate db;TransactionTemplate tx;OutboxStore store;
    @BeforeEach void setup(){
        var source=new DriverManagerDataSource("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1","sa","");
        db=new JdbcTemplate(source);tx=new TransactionTemplate(new DataSourceTransactionManager(source));
        db.execute("CREATE TABLE mes_event_outbox(event_id VARCHAR(36) PRIMARY KEY,event_type VARCHAR(80),aggregate_id VARCHAR(100),trace_id VARCHAR(32),payload LONGTEXT,status VARCHAR(16) DEFAULT 'PENDING',attempt_count INT DEFAULT 0,next_attempt_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,lease_until TIMESTAMP,claimed_by VARCHAR(64),created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,published_at TIMESTAMP)");
        store=new OutboxStore(db,new ObjectMapper());
    }
    BusinessEvent event(){return BusinessEvent.create("production.plan.submitted","PP1",List.of(new BusinessEvent.Target("MANAGER","")),Map.of("title","plan","content","submitted","targetPath","/production/dispatch"));}
    @Test void commitPersistsAnEnvelopeAndReplayedIdCannotCreateAnother(){
        var event=event();tx.executeWithoutResult(s->{store.append(event);store.append(event);});
        assertThat(db.queryForObject("SELECT COUNT(*) FROM mes_event_outbox",Integer.class)).isEqualTo(1);
        assertThat(db.queryForObject("SELECT payload FROM mes_event_outbox",String.class)).contains(event.traceId(),event.eventId(),"schemaVersion");
    }
    @Test void rollbackCannotLeaveAnEventThatCouldNotifyAnotherRole(){
        tx.executeWithoutResult(s->{store.append(event());s.setRollbackOnly();});assertThat(db.queryForObject("SELECT COUNT(*) FROM mes_event_outbox",Integer.class)).isZero();
    }
    @Test void aDisconnectedBrokerRetainsAnEventForARestartedPublisher(){
        var event=event();tx.executeWithoutResult(s->store.append(event));
        var relay=new OutboxRelay(store,body->{throw new java.io.IOException("broker offline");});assertThat(relay.drain()).isZero();
        assertThat(db.queryForObject("SELECT attempt_count FROM mes_event_outbox",Integer.class)).isEqualTo(1);
        db.update("UPDATE mes_event_outbox SET next_attempt_at=DATEADD('SECOND',-1,CURRENT_TIMESTAMP)");
        var delivered=new ArrayList<String>();assertThat(new OutboxRelay(store,delivered::add).drain()).isEqualTo(1);
        assertThat(delivered).singleElement().asString().contains(event.eventId());assertThat(db.queryForObject("SELECT status FROM mes_event_outbox",String.class)).isEqualTo("PUBLISHED");
    }
    @Test void twoWorkersCannotClaimTheSameLiveLease(){
        tx.executeWithoutResult(s->store.append(event()));assertThat(store.claim("worker-a")).hasSize(1);assertThat(store.claim("worker-b")).isEmpty();
    }
}
