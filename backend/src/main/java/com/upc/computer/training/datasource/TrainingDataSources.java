package com.upc.computer.training.datasource;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource;
import org.springframework.transaction.PlatformTransactionManager;
import javax.sql.DataSource;
import java.util.Map;
@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="mes.training.datasource.enabled",havingValue="true")
public class TrainingDataSources {
    @Bean("trainingPrimary") HikariDataSource primary(@Value("${spring.datasource.url}")String url,@Value("${spring.datasource.username}")String user,@Value("${spring.datasource.password}")String password){return pool(url,user,password,false,"training-primary");}
    @Bean("trainingReplica") HikariDataSource replica(@Value("${mes.training.datasource.replica-url}")String url,@Value("${mes.training.datasource.replica-user}")String user,@Value("${mes.training.datasource.replica-password}")String password){return pool(url,user,password,true,"training-replica");}
    private HikariDataSource pool(String url,String user,String password,boolean readOnly,String name){
        if(!url.contains("/mes_training?"))throw new IllegalStateException("Training schema required");
        var pool=new HikariDataSource();pool.setJdbcUrl(url);pool.setUsername(user);pool.setPassword(password);pool.setReadOnly(readOnly);pool.setPoolName(name);pool.setMaximumPoolSize(readOnly?4:12);pool.setMinimumIdle(1);pool.setConnectionTimeout(1100);pool.setValidationTimeout(1000);pool.setInitializationFailTimeout(-1);return pool;
    }
    @Bean @Primary DataSource dataSource(@Qualifier("trainingPrimary")DataSource primary,@Qualifier("trainingReplica")DataSource replica){
        var router=new AbstractRoutingDataSource(){@Override protected Object determineCurrentLookupKey(){return ReadRoute.current();}};router.setTargetDataSources(Map.of("primary",primary,"replica",replica));router.setDefaultTargetDataSource(primary);router.afterPropertiesSet();return router;
    }
    @Bean ReplicaHealth replicaHealth(@Qualifier("trainingPrimary")DataSource primary,@Qualifier("trainingReplica")DataSource replica){return new ReplicaHealth(primary,replica);}
    @Bean ReadReplicaAspect readReplicaAspect(PlatformTransactionManager manager,ReplicaHealth health){return new ReadReplicaAspect(manager,health);}
}
