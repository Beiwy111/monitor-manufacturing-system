package com.upc.computer.training.observability;

import org.slf4j.MDC;
import org.springframework.core.task.TaskDecorator;

/** Captures context at scheduling time and restores the pooled worker's context. */
public class TraceTaskDecorator implements TaskDecorator {
    @Override public Runnable decorate(Runnable task){
        var captured=MDC.getCopyOfContextMap();
        return ()->{
            var previous=MDC.getCopyOfContextMap();
            try{if(captured==null)MDC.clear();else MDC.setContextMap(captured);task.run();}
            finally{if(previous==null)MDC.clear();else MDC.setContextMap(previous);}
        };
    }
}
