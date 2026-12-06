package com.upc.computer.training.events;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.upc.computer.common.BusinessException;
import com.upc.computer.training.security.TrainingIdentity;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.util.*;

@Component
@ConditionalOnProperty(name="mes.training.notifications.enabled",havingValue="true")
public class TrainingNotificationClient {
    private final TrainingIdentity identity;private final ObjectMapper json;private final String url,secret;
    private final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();
    public TrainingNotificationClient(TrainingIdentity identity,ObjectMapper json,@Value("${mes.training.notifications.url}")String url,@Value("${mes.training.service-secret}")String secret){this.identity=identity;this.json=json;this.url=url;this.secret=secret;if(secret.length()<32)throw new IllegalArgumentException("Private service secret required");}
    public List<Map<String,Object>> currentInbox(){
        var actor=identity.requireCurrent();
        try{
            String principal=Base64.getUrlEncoder().withoutPadding().encodeToString(json.writeValueAsBytes(Map.of("username",actor.getUsername(),"role",actor.getRoleCode().toUpperCase(Locale.ROOT),"issuedAt",Instant.now().getEpochSecond(),"purpose","notifications.read","nonce",UUID.randomUUID().toString())));
            var mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));String signature=HexFormat.of().formatHex(mac.doFinal(principal.getBytes(StandardCharsets.UTF_8)));
            var builder=HttpRequest.newBuilder(URI.create(url+"/internal/notifications")).timeout(Duration.ofSeconds(2)).header("X-MES-Principal",principal).header("X-MES-Signature",signature);
            String trace=org.slf4j.MDC.get("traceId");if(trace!=null)builder.header("X-Trace-Id",trace);
            var response=client.send(builder.GET().build(),HttpResponse.BodyHandlers.ofString());
            if(response.statusCode()!=200)throw new IllegalStateException("Notification service unavailable");
            return json.readValue(response.body(),new com.fasterxml.jackson.core.type.TypeReference<List<Map<String,Object>>>(){});
        }catch(InterruptedException e){Thread.currentThread().interrupt();throw new BusinessException(503,"通知服务暂不可用，业务待办仍可在各工作台查看");}
        catch(Exception e){throw new BusinessException(503,"通知服务暂不可用，业务待办仍可在各工作台查看");}
    }
}
