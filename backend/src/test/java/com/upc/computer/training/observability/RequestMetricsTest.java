package com.upc.computer.training.observability;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
class RequestMetricsTest {
    @Test void businessFailuresCountEvenWithHttp200AndLatencyWindowStaysBounded(){
        var metrics=new RequestMetrics();metrics.record("/quality/inspection/views",200,10_000_000);metrics.record("/quality/inspection/pass",409,40_000_000);
        var view=metrics.snapshot();assertThat(view.get("requests")).isEqualTo(2L);assertThat(view.get("errors")).isEqualTo(1L);assertThat(((Number)view.get("p95Ms")).doubleValue()).isEqualTo(40);
        for(int i=0;i<2000;i++)metrics.record("/unexpected/"+i,200,1_000_000);
        assertThat(metrics.snapshot().get("latencySamples")).isEqualTo(1024);
    }
}
