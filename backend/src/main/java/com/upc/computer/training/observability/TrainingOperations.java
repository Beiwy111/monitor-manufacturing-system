package com.upc.computer.training.observability;
import com.upc.computer.common.*;
import com.upc.computer.training.security.TrainingIdentity;
import com.upc.computer.training.cache.ProductionReferenceCache;
import com.upc.computer.training.datasource.ReplicaHealth;
import com.upc.computer.training.realtime.RealtimeHub;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.web.bind.annotation.*;
import java.lang.management.ManagementFactory;
import java.util.*;
@RestController @ConditionalOnProperty(name="mes.training.metrics.enabled",havingValue="true")
public class TrainingOperations {
    private final TrainingIdentity identity;private final RequestMetrics requests;private final JdbcTemplate db;private final String instance;
    private final ObjectProvider<HikariDataSource> primary,replica;private final ObjectProvider<ReplicaHealth> health;private final ObjectProvider<ProductionReferenceCache> cache;private final ObjectProvider<RabbitTemplate> rabbit;private final ObjectProvider<RealtimeHub> realtime;
    public TrainingOperations(TrainingIdentity identity,RequestMetrics requests,JdbcTemplate db,@Value("${mes.instance-id}")String instance,@Qualifier("trainingPrimary")ObjectProvider<HikariDataSource> primary,@Qualifier("trainingReplica")ObjectProvider<HikariDataSource> replica,ObjectProvider<ReplicaHealth> health,ObjectProvider<ProductionReferenceCache> cache,ObjectProvider<RabbitTemplate> rabbit,ObjectProvider<RealtimeHub> realtime){this.identity=identity;this.requests=requests;this.db=db;this.instance=instance;this.primary=primary;this.replica=replica;this.health=health;this.cache=cache;this.rabbit=rabbit;this.realtime=realtime;}
    @GetMapping("/training/operations") public Result<Map<String,Object>> operations(){
        if(!"ADMIN".equalsIgnoreCase(identity.requireCurrent().getRoleCode()))throw new BusinessException(403,"仅管理员可查看运行指标");
        var output=new LinkedHashMap<String,Object>();output.put("instanceId",instance);output.put("requests",requests.snapshot());
        var runtime=ManagementFactory.getRuntimeMXBean();var memory=ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();var threads=ManagementFactory.getThreadMXBean();output.put("jvm",Map.of("uptimeMs",runtime.getUptime(),"heapUsedBytes",memory.getUsed(),"heapMaxBytes",memory.getMax(),"threads",threads.getThreadCount(),"peakThreads",threads.getPeakThreadCount()));
        output.put("primaryPool",pool(primary.getIfAvailable()));output.put("replicaPool",pool(replica.getIfAvailable()));
        var replicaHealth=health.getIfAvailable();output.put("replica",replicaHealth==null?Map.of("enabled",false):Map.of("enabled",true,"caughtUpToPrimaryGTID",replicaHealth.getAsBoolean(),"checkedAt",replicaHealth.checkedAt()));
        output.put("outbox",db.queryForList("SELECT status,COUNT(*) AS records FROM mes_event_outbox GROUP BY status"));var reference=cache.getIfAvailable();output.put("cache",reference==null?Map.of("enabled",false):reference.stats());
        var broker=rabbit.getIfAvailable();try{output.put("broker",broker==null?Map.of("enabled",false):broker.execute(channel->Map.of("reachable",true,"notificationReady",channel.messageCount("mes.training.notifications"),"deadLetters",channel.messageCount("mes.training.notifications.dead"))));}catch(Exception unavailable){output.put("broker",Map.of("reachable",false));}
        var hub=realtime.getIfAvailable();output.put("authenticatedWebsockets",hub==null?0:hub.authenticatedConnections());return Result.success(output);
    }
    private Map<String,Object> pool(HikariDataSource source){if(source==null||source.getHikariPoolMXBean()==null)return Map.of("initialized",false);var bean=source.getHikariPoolMXBean();return Map.of("initialized",true,"active",bean.getActiveConnections(),"idle",bean.getIdleConnections(),"total",bean.getTotalConnections(),"waiting",bean.getThreadsAwaitingConnection(),"maximum",source.getMaximumPoolSize());}
}
