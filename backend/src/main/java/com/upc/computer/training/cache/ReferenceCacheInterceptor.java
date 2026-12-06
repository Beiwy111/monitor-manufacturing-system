package com.upc.computer.training.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.upc.computer.training.security.TrainingIdentity;
import org.apache.ibatis.cache.CacheKey;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.*;
import org.apache.ibatis.plugin.*;
import org.apache.ibatis.session.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.*;

@Intercepts({@Signature(type=Executor.class,method="query",args={MappedStatement.class,Object.class,RowBounds.class,ResultHandler.class}),
 @Signature(type=Executor.class,method="query",args={MappedStatement.class,Object.class,RowBounds.class,ResultHandler.class,CacheKey.class,BoundSql.class})})
public class ReferenceCacheInterceptor implements Interceptor {
    private static final Set<String> READS=Set.of("BomMapper.bomList","ProcessRouteMapper.routeList","ProcessStepMapper.stepList","ProcessStepMapper.listByRouteId","WarehouseLocationMapper.listZones","WarehouseLocationMapper.listLocations");
    private final ProductionReferenceCache cache;private final org.springframework.beans.factory.ObjectProvider<TrainingIdentity> identity;private final ObjectMapper json;
    public ReferenceCacheInterceptor(ProductionReferenceCache cache,org.springframework.beans.factory.ObjectProvider<TrainingIdentity> identity,ObjectMapper json){this.cache=cache;this.identity=identity;this.json=json;}
    @Override public Object intercept(Invocation invocation)throws Throwable{
        var statement=(MappedStatement)invocation.getArgs()[0];String name=statement.getId().replace("com.upc.computer.mapper.","");
        if(!READS.contains(name)||ReferenceRevisionStore.dirty()||(TransactionSynchronizationManager.isActualTransactionActive()&&!ReferenceReadContext.preview()))return invocation.proceed();
        final com.upc.computer.dto.LoginResponse actor;
        try{actor=identity.getObject().requireCurrent();}catch(com.upc.computer.common.BusinessException noTrustedScope){return invocation.proceed();}
        var element=statement.getResultMaps().get(0).getType();var type=json.getTypeFactory().constructCollectionType(ArrayList.class,element);
        String key=name+":"+json.writeValueAsString(invocation.getArgs()[1]);
        try{return cache.get(actor.getUserId()+":"+actor.getRoleCode(),key,type,()->{
            try{return invocation.proceed();}catch(Throwable error){throw new LoadFailure(error);}
        });}catch(LoadFailure error){throw error.getCause();}
    }
    private static class LoadFailure extends RuntimeException {LoadFailure(Throwable cause){super(cause);}}
}
