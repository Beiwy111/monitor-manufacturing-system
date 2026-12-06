package com.upc.computer.training.realtime;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.upc.computer.common.JwtUtil;
import com.upc.computer.dto.LoginResponse;
import com.upc.computer.service.AuthService;
import com.upc.computer.training.events.BusinessEvent;
import org.springframework.web.socket.*;
import org.springframework.web.socket.handler.*;
import java.util.*;
import java.util.concurrent.*;
/** No subscription or business payload until an active Redis-backed session is verified. */
public class RealtimeHub extends TextWebSocketHandler implements AutoCloseable {
    private final JwtUtil jwt;private final AuthService auth;private final ObjectMapper json;private final String instance;
    private final ConcurrentMap<String,Client> clients=new ConcurrentHashMap<>();
    private final ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor(r->{var t=new Thread(r,"mes-realtime-auth");t.setDaemon(true);return t;});
    private static class Client {
        final WebSocketSession session;final long opened=System.currentTimeMillis();String token;LoginResponse actor;
        final Set<String> seen=new LinkedHashSet<>();Client(WebSocketSession session){this.session=session;}
    }
    public RealtimeHub(JwtUtil jwt,AuthService auth,ObjectMapper json,String instance){this.jwt=jwt;this.auth=auth;this.json=json;this.instance=instance;timer.scheduleWithFixedDelay(this::tick,2,2,TimeUnit.SECONDS);}
    @Override public void afterConnectionEstablished(WebSocketSession session)throws Exception{
        if(clients.size()>=128){session.close(CloseStatus.POLICY_VIOLATION);return;}
        session.setTextMessageSizeLimit(8192);clients.put(session.getId(),new Client(new ConcurrentWebSocketSessionDecorator(session,1500,65536)));
    }
    @Override public void handleTextMessage(WebSocketSession session,TextMessage message)throws Exception{
        Client client=clients.get(session.getId());if(client==null)return;
        try{
            var input=json.readTree(message.getPayload());String type=input.path("type").asText();
            synchronized(client){
                if(client.actor==null){
                    if(!type.equals("authenticate")||input.size()!=2)throw new IllegalArgumentException();String token=input.path("token").asText();
                    if(token.isBlank()||token.length()>4096||!jwt.validateToken(token))throw new IllegalArgumentException();var actor=auth.getLoginSession(token);
                    if(actor==null||actor.getUserId()==null||actor.getRoleCode()==null||actor.getUsername()==null)throw new IllegalArgumentException();client.actor=actor;client.token=token;send(client,Map.of("type","ready","instanceId",instance));
                }else if(!type.equals("pong")||input.size()!=1)throw new IllegalArgumentException();
            }
        }catch(Exception rejected){disconnect(client);}
    }
    private boolean active(Client client){
        try{var now=jwt.validateToken(client.token)?auth.getLoginSession(client.token):null;return now!=null&&Objects.equals(now.getUserId(),client.actor.getUserId())&&Objects.equals(now.getRoleCode(),client.actor.getRoleCode())&&Objects.equals(now.getUsername(),client.actor.getUsername());}
        catch(Exception unavailable){return false;}
    }
    private boolean visible(BusinessEvent event,LoginResponse actor){
        String role=actor.getRoleCode().toUpperCase(Locale.ROOT);
        var production=Set.of("production.plan.submitted","production.dispatch.created","production.dispatch.reminded","production.reported","quality.inspection.submitted","quality.inspection.passed","quality.inspection.changed","warehouse.inbound.confirmed");
        if(production.contains(event.eventType())&&Set.of("ADMIN","MANAGER").contains(role))return true;
        if(role.equals("PLANNER")&&Set.of("production.plan.submitted","production.reported","warehouse.inbound.confirmed").contains(event.eventType()))return true;
        return event.recipients()!=null&&event.recipients().stream().anyMatch(t->(t.role().equalsIgnoreCase(role)||t.role().equals("ALL"))&&(t.username()==null||t.username().isBlank()||t.username().equals(actor.getUsername())));
    }
    public void broadcast(BusinessEvent event){
        if(event==null||event.eventId()==null||!event.eventId().matches("[a-f0-9-]{36}")||event.aggregateId()==null||event.aggregateId().length()>160||event.eventType()==null||!event.eventType().matches("[a-z.]{1,80}"))return;
        for(Client client:clients.values())synchronized(client){
            if(client.actor==null)continue;if(!active(client)){disconnect(client);continue;}
            if(!visible(event,client.actor)||!client.seen.add(event.eventId()))continue;
            if(client.seen.size()>1024){var first=client.seen.iterator();first.next();first.remove();}
            try{send(client,Map.of("type","business.changed","eventId",event.eventId(),"eventType",event.eventType(),"aggregateId",event.aggregateId(),"occurredAt",event.occurredAt(),"traceId",event.traceId()));}catch(Exception failed){disconnect(client);}
        }
    }
    private void tick(){
        for(Client client:clients.values())synchronized(client){
            if(client.actor==null){if(System.currentTimeMillis()-client.opened>5000)disconnect(client);continue;}
            if(!active(client)){disconnect(client);continue;}
            try{send(client,Map.of("type","ping"));}catch(Exception failed){disconnect(client);}
        }
    }
    private void send(Client client,Map<String,?> body)throws Exception{client.session.sendMessage(new TextMessage(json.writeValueAsString(body)));}
    private void disconnect(Client client){clients.remove(client.session.getId());try{client.session.close(CloseStatus.POLICY_VIOLATION);}catch(Exception ignored){}}
    @Override public void afterConnectionClosed(WebSocketSession session,CloseStatus status){clients.remove(session.getId());}
    public int authenticatedConnections(){return (int)clients.values().stream().filter(c->c.actor!=null).count();}
    @Override public void close(){timer.shutdownNow();clients.values().forEach(this::disconnect);}
}
