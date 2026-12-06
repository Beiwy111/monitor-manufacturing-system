package com.upc.training.notification;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.amqp.core.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration(proxyBeanMethods=false)
public class NotificationConfiguration {
    @Bean InboxRepository notificationInbox(JdbcTemplate db,ObjectMapper json){return new InboxRepository(db,json);}
    @Bean Declarables notificationTopology(){
        var events=new TopicExchange("mes.training.events",true,false);var dead=new DirectExchange("mes.training.dead",true,false);var retry=new TopicExchange("mes.training.retry",true,false);
        var queue=QueueBuilder.durable("mes.training.notifications").deadLetterExchange("mes.training.dead").deadLetterRoutingKey("notification").build();
        var dlq=QueueBuilder.durable("mes.training.notifications.dead").build();var retryQueue=QueueBuilder.durable("mes.training.notifications.retry").ttl(1000).deadLetterExchange("mes.training.events").build();
        return new Declarables(events,dead,retry,queue,dlq,retryQueue,BindingBuilder.bind(queue).to(events).with("#"),BindingBuilder.bind(dlq).to(dead).with("notification"),BindingBuilder.bind(retryQueue).to(retry).with("#"));
    }
}
