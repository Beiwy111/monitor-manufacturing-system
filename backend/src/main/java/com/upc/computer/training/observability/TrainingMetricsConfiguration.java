package com.upc.computer.training.observability;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
@Configuration(proxyBeanMethods=false) @ConditionalOnProperty(name="mes.training.metrics.enabled",havingValue="true")
public class TrainingMetricsConfiguration {
    @Bean RequestMetrics requestMetrics(){return new RequestMetrics();}
}
