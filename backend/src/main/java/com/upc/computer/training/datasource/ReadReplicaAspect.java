package com.upc.computer.training.datasource;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.*;
import org.springframework.core.annotation.Order;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.*;
import java.util.function.BooleanSupplier;
@Aspect @Order(-100)
public class ReadReplicaAspect {
    private final PlatformTransactionManager manager;private final BooleanSupplier healthy;
    public ReadReplicaAspect(PlatformTransactionManager manager,BooleanSupplier healthy){this.manager=manager;this.healthy=healthy;}
    @Around("@annotation(com.upc.computer.training.datasource.ReadReplica)")
    public Object read(ProceedingJoinPoint invocation)throws Throwable{
        if(TransactionSynchronizationManager.isActualTransactionActive())return invocation.proceed();
        String choice=healthy.getAsBoolean()?"replica":"primary";
        try(var ignored=ReadRoute.use(choice)){
            var tx=new TransactionTemplate(manager);tx.setReadOnly(true);
            try{return tx.execute(status->{try{return invocation.proceed();}catch(Throwable failure){throw new InvocationFailure(failure);}});}
            catch(InvocationFailure failure){throw failure.getCause();}
        }
    }
    private static class InvocationFailure extends RuntimeException{InvocationFailure(Throwable cause){super(cause);}}
}
