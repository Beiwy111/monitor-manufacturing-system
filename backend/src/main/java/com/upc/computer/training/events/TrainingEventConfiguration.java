package com.upc.computer.training.events;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.connection.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="mes.training.events.enabled",havingValue="true")
public class TrainingEventConfiguration {
    public static final String EXCHANGE="mes.training.events";
    @Bean OutboxStore trainingOutbox(JdbcTemplate db,ObjectMapper json,PlatformTransactionManager tx){return new OutboxStore(db,json,tx);}
    @Bean TrainingEvents trainingEvents(OutboxStore store){return new TrainingEvents(store);}
    @Bean CachingConnectionFactory trainingRabbitConnectionFactory(@Value("${mes.training.rabbit.host}")String host,@Value("${mes.training.rabbit.port:5672}")int port,@Value("${mes.training.rabbit.username}")String user,@Value("${mes.training.rabbit.password}")String password){
        var factory=new CachingConnectionFactory(host,port);factory.setUsername(user);factory.setPassword(password);factory.setConnectionTimeout(1000);factory.setPublisherConfirmType(CachingConnectionFactory.ConfirmType.CORRELATED);factory.setPublisherReturns(true);return factory;
    }
    @Bean RabbitTemplate trainingRabbitTemplate(CachingConnectionFactory connection){var template=new RabbitTemplate(connection);template.setMandatory(true);return template;}
    @Bean Declarables trainingEventTopology(){
        var exchange=new TopicExchange(EXCHANGE,true,false);var dead=new DirectExchange("mes.training.dead",true,false);var retry=new TopicExchange("mes.training.retry",true,false);
        var queue=QueueBuilder.durable("mes.training.notifications").deadLetterExchange("mes.training.dead").deadLetterRoutingKey("notification").build();
        var dlq=QueueBuilder.durable("mes.training.notifications.dead").build();
        var retryQueue=QueueBuilder.durable("mes.training.notifications.retry").ttl(1000).deadLetterExchange(EXCHANGE).build();
        return new Declarables(exchange,dead,retry,queue,dlq,retryQueue,BindingBuilder.bind(queue).to(exchange).with("#"),BindingBuilder.bind(dlq).to(dead).with("notification"),BindingBuilder.bind(retryQueue).to(retry).with("#"));
    }
    @Bean OutboxRelay trainingOutboxRelay(OutboxStore store,RabbitTemplate template,ObjectMapper json){
        return new OutboxRelay(store,body->{
            var event=json.readTree(body);String id=event.path("eventId").asText();var correlation=new CorrelationData(id+"-"+UUID.randomUUID());
            var props=new MessageProperties();props.setContentType("application/json");props.setDeliveryMode(MessageDeliveryMode.PERSISTENT);props.setMessageId(id);props.setHeader("traceId",event.path("traceId").asText());
            template.send(EXCHANGE,event.path("eventType").asText(),new Message(body.getBytes(StandardCharsets.UTF_8),props),correlation);
            if(!correlation.getFuture().get(3,TimeUnit.SECONDS).isAck()||correlation.getReturned()!=null)throw new IllegalStateException("Broker has not confirmed a routed durable event");
        });
    }
    @Bean OutboxSchedule trainingOutboxSchedule(OutboxRelay relay){return new OutboxSchedule(relay);}
    static class OutboxSchedule {
        private final OutboxRelay relay;OutboxSchedule(OutboxRelay relay){this.relay=relay;}
        @Scheduled(fixedDelayString="${mes.training.events.poll-ms:1000}",initialDelay=3000) public void publish(){relay.drain();}
    }
}
