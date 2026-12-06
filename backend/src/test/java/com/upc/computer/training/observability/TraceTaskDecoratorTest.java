package com.upc.computer.training.observability;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import static org.assertj.core.api.Assertions.*;
class TraceTaskDecoratorTest {
    @Test void workerUsesCapturedTraceAndRestoresItsOwnContext(){
        MDC.put("traceId","request");Runnable decorated=new TraceTaskDecorator().decorate(()->assertThat(MDC.get("traceId")).isEqualTo("request"));
        MDC.put("traceId","worker");try{decorated.run();assertThat(MDC.get("traceId")).isEqualTo("worker");}finally{MDC.clear();}
    }
}
