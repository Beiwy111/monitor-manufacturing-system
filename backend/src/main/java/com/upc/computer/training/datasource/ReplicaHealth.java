package com.upc.computer.training.datasource;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.function.BooleanSupplier;
/** A zero-wait GTID fence rejects even a healthy but lagging replica. */
public class ReplicaHealth implements BooleanSupplier {
    private final JdbcTemplate primary,replica;private volatile boolean healthy;private volatile long checked;
    public ReplicaHealth(DataSource primary,DataSource replica){this.primary=new JdbcTemplate(primary);this.replica=new JdbcTemplate(replica);this.primary.setQueryTimeout(1);this.replica.setQueryTimeout(1);}
    public boolean getAsBoolean(){
        var attributes=org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        if(attributes instanceof org.springframework.web.context.request.ServletRequestAttributes request&&"true".equals(request.getRequest().getHeader("X-MES-Primary")))return false;
        // A fresh fence for each historical request avoids serving a just-stopped SQL thread.
        boolean requestHealthy;
        try{String gtid=primary.queryForObject("SELECT @@GLOBAL.gtid_executed",String.class);Integer result=replica.queryForObject("SELECT WAIT_FOR_EXECUTED_GTID_SET(?,0)",Integer.class,gtid);requestHealthy=result!=null&&result==0;}
        catch(Exception unavailable){requestHealthy=false;}healthy=requestHealthy;checked=System.currentTimeMillis();return requestHealthy;
    }
    public boolean lastHealthy(){return healthy;}public long checkedAt(){return checked;}
}
