package com.upc.computer.training.cache;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.*;
/** Gives legacy single-statement reference edits one transaction with invalidation. */
@Aspect
public class ReferenceWriteAspect {
    private final ReferenceRevisionStore versions;
    public ReferenceWriteAspect(ReferenceRevisionStore versions){this.versions=versions;}
    @Around("execution(* com.upc.computer.service.impl.MaterialServiceImpl.insertBom(..)) || execution(* com.upc.computer.service.impl.MaterialServiceImpl.updateBom(..)) || execution(* com.upc.computer.service.impl.MaterialServiceImpl.deleteBom(..)) || execution(* com.upc.computer.service.impl.ProductionServiceImpl.insertRoute(..)) || execution(* com.upc.computer.service.impl.ProductionServiceImpl.updateRoute(..)) || execution(* com.upc.computer.service.impl.ProductionServiceImpl.deleteRoute(..)) || execution(* com.upc.computer.service.impl.ProductionServiceImpl.insertStep(..)) || execution(* com.upc.computer.service.impl.ProductionServiceImpl.updateStep(..)) || execution(* com.upc.computer.service.impl.ProductionServiceImpl.deleteStep(..)) || execution(* com.upc.computer.service.ProductionProcessService.saveRoute(..)) || execution(* com.upc.computer.service.ProductionProcessService.saveStep(..)) || execution(* com.upc.computer.service.ProductionProcessService.reorderSteps(..)) || execution(* com.upc.computer.service.ProductionProcessService.disableRoute(..)) || execution(* com.upc.computer.service.ProductionProcessService.disableStep(..))")
    public Object write(ProceedingJoinPoint operation){
        try(var context=ReferenceReadContext.open(false)){
            return versions.mutate(()->{try{return operation.proceed();}catch(RuntimeException|Error error){throw error;}catch(Throwable error){throw new IllegalStateException(error);}});
        }
    }
}
