package com.upc.training.notification;

import org.springframework.stereotype.Component;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.core.*;
import com.rabbitmq.client.Channel;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** DB commit precedes ACK. Poison data goes to DLQ; transient failures retry finitely. */
@Component
public class NotificationConsumer {
    private final InboxRepository inbox;private final RabbitTemplate rabbit;
    public NotificationConsumer(InboxRepository inbox,RabbitTemplate rabbit){this.inbox=inbox;this.rabbit=rabbit;}
    @RabbitListener(queues="mes.training.notifications",ackMode="MANUAL")
    public void receive(Message message,Channel channel)throws Exception {
        long tag=message.getMessageProperties().getDeliveryTag();
        try{inbox.accept(new String(message.getBody(),StandardCharsets.UTF_8));channel.basicAck(tag,false);}
        catch(IllegalArgumentException invalid){channel.basicNack(tag,false,false);}
        catch(Exception unavailable){
            Number count=message.getMessageProperties().getHeader("mes-retry");int attempt=count==null?0:count.intValue();
            if(attempt>=3){channel.basicNack(tag,false,false);return;}
            try{
                var retry=MessageBuilder.fromClonedMessage(message).setHeader("mes-retry",attempt+1).setDeliveryMode(MessageDeliveryMode.PERSISTENT).build();
                var confirmation=new CorrelationData(UUID.randomUUID().toString());rabbit.setMandatory(true);
                rabbit.send("mes.training.retry",message.getMessageProperties().getReceivedRoutingKey(),retry,confirmation);
                if(!confirmation.getFuture().get(3,TimeUnit.SECONDS).isAck()||confirmation.getReturned()!=null)throw new IllegalStateException("Retry not confirmed");
                channel.basicAck(tag,false);
            }catch(Exception retryUnavailable){channel.basicNack(tag,false,true);throw retryUnavailable;}
        }
    }
}
