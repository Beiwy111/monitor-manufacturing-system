package com.upc.computer.training.cluster;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import javax.sql.DataSource;
import java.sql.*;
/** Connection-scoped locks have no expiring lease that permits an overlapping executor. */
@Aspect @Component @Order(-200)
@ConditionalOnProperty(name="mes.training.cluster.enabled",havingValue="true")
public class ScheduledLeader {
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(ScheduledLeader.class);
    private final DataSource db;private Connection leadership;
    private static final String KEY="mes-training-scheduler-leader";
    public ScheduledLeader(DataSource db){this.db=db;}
    @Around("@annotation(org.springframework.scheduling.annotation.Scheduled)")
    public synchronized Object run(ProceedingJoinPoint job)throws Throwable{
        try{
            if(leadership!=null&&!leadership.isValid(1))close();
            if(leadership==null){
                Connection candidate=db.getConnection();boolean owned=false;
                try(var acquire=candidate.prepareStatement("SELECT GET_LOCK(?,0)")){acquire.setString(1,KEY);try(var row=acquire.executeQuery()){owned=row.next()&&row.getInt(1)==1;}}
                finally{if(!owned)candidate.close();}
                if(!owned)return null;leadership=candidate;
            }
        }catch(SQLException unavailable){close();LOG.warn("Scheduled execution skipped: coordination unavailable");return null;}
        return job.proceed();
    }
    public synchronized boolean isLeader(){return leadership!=null;}
    @jakarta.annotation.PreDestroy public synchronized void close(){
        if(leadership==null)return;Connection previous=leadership;leadership=null;
        try(var release=previous.prepareStatement("SELECT RELEASE_LOCK(?)")){release.setString(1,KEY);release.execute();}
        catch(SQLException lost){try{previous.abort(Runnable::run);}catch(SQLException ignored){}}
        finally{try{previous.close();}catch(SQLException ignored){}}
    }
}
