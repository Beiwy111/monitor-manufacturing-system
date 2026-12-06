package com.upc.computer.training.cluster;
import com.upc.computer.common.BusinessException;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import javax.sql.DataSource;
/** Hold a primary SQL connection through business commit AND persisted result publication. */
@Aspect @Component @Order(-150)
@ConditionalOnProperty(name="mes.training.cluster.enabled",havingValue="true")
public class ProposalLock {
    private final DataSource db;public ProposalLock(DataSource db){this.db=db;}
    @Around("execution(public * com.upc.computer.assistant.v2.action.AgentActionPlanService.confirm*(..))")
    public Object confirm(ProceedingJoinPoint decision)throws Throwable{
        Object id=decision.getArgs()[0];if(!(id instanceof String text)||!text.matches("AIP-(?:PROD-)?[A-Z0-9]{16}"))throw new BusinessException(400,"方案编号无效");
        String key="mes-proposal:"+text;
        try(var connection=db.getConnection();var acquire=connection.prepareStatement("SELECT GET_LOCK(?,3)")){
            acquire.setString(1,key);try(var row=acquire.executeQuery()){if(!row.next()||row.getInt(1)!=1)throw new BusinessException(409,"方案正在处理中，请稍后查询执行结果");}
            try{return decision.proceed();}finally{try(var release=connection.prepareStatement("SELECT RELEASE_LOCK(?)")){release.setString(1,key);release.execute();}}
        }
    }
}
