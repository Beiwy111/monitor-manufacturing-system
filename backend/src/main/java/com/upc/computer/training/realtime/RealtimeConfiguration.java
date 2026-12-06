package com.upc.computer.training.realtime;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.upc.computer.common.JwtUtil;
import com.upc.computer.service.AuthService;
import com.upc.computer.training.events.*;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.web.socket.config.annotation.*;
import org.springframework.web.socket.server.support.HttpSessionHandshakeInterceptor;
import java.util.Map;
@Configuration(proxyBeanMethods=false) @EnableWebSocket
@ConditionalOnProperty(name="mes.training.realtime.enabled",havingValue="true")
public class RealtimeConfiguration implements WebSocketConfigurer {
    private final RealtimeHub hub;private final String origin;
    public RealtimeConfiguration(JwtUtil jwt,AuthService auth,ObjectMapper json,@Value("${mes.instance-id:training}")String instance,@Value("${mes.training.realtime.allowed-origin:http://127.0.0.1:28090}")String origin){this.hub=new RealtimeHub(jwt,auth,json,instance);this.origin=origin;}
    @Bean(destroyMethod="close") RealtimeHub realtimeHub(){return hub;}
    @Override public void registerWebSocketHandlers(WebSocketHandlerRegistry registry){
        registry.addHandler(hub,"/training/events").setAllowedOrigins(origin).addInterceptors(new HttpSessionHandshakeInterceptor(){
            @Override public boolean beforeHandshake(org.springframework.http.server.ServerHttpRequest request,org.springframework.http.server.ServerHttpResponse response,org.springframework.web.socket.WebSocketHandler handler,Map<String,Object> attributes){return request.getURI().getRawQuery()==null;}
        });
    }
    @Bean Queue realtimeQueue(){return new AnonymousQueue();}
    @Bean Binding realtimeBinding(Queue realtimeQueue){return BindingBuilder.bind(realtimeQueue).to(new TopicExchange(TrainingEventConfiguration.EXCHANGE,true,false)).with("#");}
    @Bean SimpleMessageListenerContainer realtimeListener(ConnectionFactory factory,Queue realtimeQueue,ObjectMapper json,com.upc.computer.service.MesSnapshotService snapshots){
        var listener=new SimpleMessageListenerContainer(factory);listener.setQueues(realtimeQueue);listener.setDefaultRequeueRejected(false);
        listener.setMessageListener((MessageListener)message->{try{var event=json.readValue(message.getBody(),BusinessEvent.class);snapshots.invalidateSnapshotCache();hub.broadcast(event);}catch(Exception invalid){org.slf4j.LoggerFactory.getLogger(RealtimeConfiguration.class).warn("Discarded invalid realtime envelope");}});return listener;
    }
}
