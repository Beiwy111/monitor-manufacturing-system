package com.upc.training.notification;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
public class InboxRepository {
    private final JdbcTemplate db;private final ObjectMapper json;private final TransactionTemplate tx;
    private static final Set<String> ROLES=Set.of("ADMIN","PLANNER","MANAGER","OPERATOR","QC","WAREHOUSE","ORDER","PURCHASER","DEVICE","SERVICE","COST","ALL");
    public InboxRepository(JdbcTemplate db,ObjectMapper json){this.db=db;this.json=json;this.tx=new TransactionTemplate(new DataSourceTransactionManager(Objects.requireNonNull(db.getDataSource())));}
    public void accept(String message){
        try{
            if(message.length()>64_000)throw new IllegalArgumentException("Event too large");
            var event=json.readTree(message);String id=text(event,"eventId",36);
            if(!UUID.fromString(id).toString().equals(id)||event.path("schemaVersion").asInt()!=1||!text(event,"traceId",32).matches("[0-9a-f]{32}"))throw new IllegalArgumentException("Unsupported event envelope");
            String type=text(event,"eventType",80),aggregate=text(event,"aggregateId",100);Timestamp occurred=Timestamp.from(Instant.parse(text(event,"occurredAt",64)));
            var recipients=event.path("recipients");if(!recipients.isArray()||recipients.isEmpty()||recipients.size()>10)throw new IllegalArgumentException("Invalid recipients");
            var data=event.path("data");String title=text(data,"title",200),content=text(data,"content",1000),path=text(data,"targetPath",255),kind=text(data,"kind",30);
            var metadata=new LinkedHashMap<String,String>();for(var field:List.of("level","businessType","businessId","dispatchNo","workOrderNo"))if(data.hasNonNull(field)&&!data.path(field).asText().isBlank())metadata.put(field,text(data,field,100));
            if(metadata.containsKey("level")&&!Set.of("HIGH","MEDIUM","LOW","INFO").contains(metadata.get("level")))throw new IllegalArgumentException("Invalid notification level");String encodedMetadata=json.writeValueAsString(metadata);
            if(!path.startsWith("/")||path.startsWith("//"))throw new IllegalArgumentException("Invalid local target path");
            String digest=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(message.getBytes(StandardCharsets.UTF_8)));
            tx.executeWithoutResult(status->{
                int inserted=db.update("INSERT IGNORE INTO notification_event(event_id,payload_sha256) VALUES(?,?)",id,digest);
                if(inserted==0){
                    if(!digest.equals(db.queryForObject("SELECT payload_sha256 FROM notification_event WHERE event_id=?",String.class,id)))throw new IllegalArgumentException("Conflicting event identity");
                    return;
                }
                for(var recipient:recipients){
                    String role=text(recipient,"role",30),user=recipient.path("username").asText("");
                    if(!ROLES.contains(role)||(!user.isEmpty()&&!com.upc.training.contracts.AccountNames.valid(user)))throw new IllegalArgumentException("Invalid recipient scope");
                    db.update("INSERT INTO notification_inbox(event_id,receiver_role,receiver_username,event_type,aggregate_id,title,content,target_path,kind,occurred_at,notification_metadata) VALUES(?,?,?,?,?,?,?,?,?,?,?)",id,role,user,type,aggregate,title,content,path,kind,occurred,encodedMetadata);
                }
            });
        }catch(java.io.IOException|java.security.NoSuchAlgorithmException e){throw new IllegalArgumentException("Invalid event JSON",e);}
    }
    private static String text(com.fasterxml.jackson.databind.JsonNode object,String key,int max){
        var value=object.path(key);if(!value.isTextual()||value.asText().isBlank()||value.asText().length()>max)throw new IllegalArgumentException("Invalid event field: "+key);return value.asText();
    }
    public List<Map<String,Object>> list(String role,String user){
        if(!ROLES.contains(role)||!com.upc.training.contracts.AccountNames.valid(user))throw new IllegalArgumentException("Invalid recipient scope");
        return db.query("SELECT * FROM notification_inbox WHERE (receiver_role=? OR receiver_role='ALL') AND (receiver_username='' OR receiver_username=?) ORDER BY occurred_at DESC,notification_id DESC LIMIT 200",(r,n)->{
            var row=new LinkedHashMap<String,Object>();row.put("notificationId","T-"+r.getLong("notification_id"));row.put("id","T-"+r.getLong("notification_id"));row.put("receiverRole",r.getString("receiver_role"));row.put("targetUsername",r.getString("receiver_username"));row.put("title",r.getString("title"));row.put("content",r.getString("content"));row.put("level","MEDIUM");row.put("businessType",r.getString("event_type"));row.put("businessId",r.getString("aggregate_id"));row.put("targetPath",r.getString("target_path"));row.put("link",r.getString("target_path"));row.put("kind",r.getString("kind"));row.put("readStatus",r.getInt("read_status"));row.put("createdAt",r.getTimestamp("occurred_at").toLocalDateTime().toString());row.put("source","training-notification-service");
            if("dispatch".equals(r.getString("kind")))row.put("dispatchNo",r.getString("aggregate_id"));
            String metadata=r.getString("notification_metadata");if(metadata!=null)try{var fields=json.readTree(metadata);for(var key:List.of("level","businessType","businessId","dispatchNo","workOrderNo"))if(fields.path(key).isTextual())row.put(key,fields.path(key).asText());}catch(java.io.IOException malformed){throw new IllegalStateException("Invalid stored notification metadata",malformed);}
            return row;
        },role,user);
    }
}
