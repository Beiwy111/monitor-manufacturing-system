package com.upc.training.notification;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class InboxRepositoryTest {
    @Test void unicodeRecipientsReceiveOnlyTheirOwnMessages()throws Exception{inbox.accept(message(UUID.randomUUID().toString(),"OPERATOR","张 操作员"));assertThat(inbox.list("OPERATOR","张 操作员")).hasSize(1);assertThat(inbox.list("OPERATOR","李操作员")).isEmpty();}
    @Test void immutableAssistantMetadataAndRealReminderDispatchSurviveConsumerRestart()throws Exception{
        var mapper=new ObjectMapper();var event=mapper.readTree(message(UUID.randomUUID().toString(),"OPERATOR","operator-a"));((com.fasterxml.jackson.databind.node.ObjectNode)event).put("aggregateId","REMIND-UUID");var detail=(com.fasterxml.jackson.databind.node.ObjectNode)event.get("data");detail.put("dispatchNo","DT-123");detail.put("level","HIGH");detail.put("businessType","AI_GLOBAL_ACTION");inbox.accept(mapper.writeValueAsString(event));var row=new InboxRepository(db,mapper).list("OPERATOR","operator-a").get(0);assertThat(row).containsEntry("dispatchNo","DT-123").containsEntry("level","HIGH").containsEntry("businessType","AI_GLOBAL_ACTION");
    }
    JdbcTemplate db;InboxRepository inbox;
    @BeforeEach void setup(){
        db=new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1","sa",""));
        db.execute("CREATE TABLE notification_event(event_id VARCHAR(36) PRIMARY KEY,payload_sha256 VARCHAR(64),received_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
        db.execute("CREATE TABLE notification_inbox(notification_id BIGINT AUTO_INCREMENT PRIMARY KEY,event_id VARCHAR(36),receiver_role VARCHAR(30),receiver_username VARCHAR(80),event_type VARCHAR(80),aggregate_id VARCHAR(100),title VARCHAR(200),content VARCHAR(1000),target_path VARCHAR(255),kind VARCHAR(30),occurred_at TIMESTAMP,read_status TINYINT DEFAULT 0,notification_metadata VARCHAR(4096),UNIQUE(event_id,receiver_role,receiver_username))");
        inbox=new InboxRepository(db,new ObjectMapper());
    }
    String message(String id,String role,String user)throws Exception{return new ObjectMapper().writeValueAsString(Map.of("eventId",id,"eventType","production.dispatch.created","aggregateId","DT1","schemaVersion",1,"traceId","a".repeat(32),"occurredAt","2026-11-30T00:00:00Z","recipients",List.of(Map.of("role",role,"username",user)),"data",Map.of("title","new dispatch","content","receive task","targetPath","/production/my-dispatch","kind","dispatch")));}
    @Test void duplicateEventSurvivesConsumerRestartWithoutAnotherNotification()throws Exception {
        String body=message(UUID.randomUUID().toString(),"OPERATOR","operator-a");inbox.accept(body);new InboxRepository(db,new ObjectMapper()).accept(body);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM notification_inbox",Integer.class)).isEqualTo(1);
    }
    @Test void anEventIdCannotBeReusedWithChangedContent()throws Exception {
        String id=UUID.randomUUID().toString();inbox.accept(message(id,"OPERATOR","operator-a"));
        assertThatThrownBy(()->inbox.accept(message(id,"OPERATOR","operator-b"))).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void recipientsAndRoleHistoryNeverLeakAnotherOperatorsMessages()throws Exception {
        inbox.accept(message(UUID.randomUUID().toString(),"OPERATOR","operator-a"));inbox.accept(message(UUID.randomUUID().toString(),"OPERATOR","operator-b"));inbox.accept(message(UUID.randomUUID().toString(),"OPERATOR",""));
        assertThat(inbox.list("OPERATOR","operator-a")).hasSize(2);assertThat(inbox.list("WAREHOUSE","operator-a")).isEmpty();
    }
    @Test void failedInboxWriteRollsBackTheDedupMarker()throws Exception {
        db.execute("ALTER TABLE notification_inbox ADD CHECK(receiver_role<>'QC')");
        assertThatThrownBy(()->inbox.accept(message(UUID.randomUUID().toString(),"QC",""))).isInstanceOf(RuntimeException.class);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM notification_event",Integer.class)).isZero();
    }
}
