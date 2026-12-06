package com.upc.computer.training.observability;

import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.servlet.config.annotation.AsyncSupportConfigurer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class TraceConfiguration implements WebMvcConfigurer {
    @Bean public FilterRegistrationBean<RequestTraceFilter> requestTraceFilter(@Value("${mes.instance-id:mes-local}") String instance,org.springframework.beans.factory.ObjectProvider<RequestMetrics> metrics){
        var filter=new RequestTraceFilter(instance);filter.setMetrics(metrics.getIfAvailable());var bean=new FilterRegistrationBean<>(filter);bean.setOrder(-200);bean.setAsyncSupported(true);bean.setDispatcherTypes(DispatcherType.REQUEST,DispatcherType.ASYNC,DispatcherType.ERROR);return bean;
    }
    @Bean public TraceTaskDecorator traceTaskDecorator(){return new TraceTaskDecorator();}
    @Bean public ThreadPoolTaskExecutor trainingMvcExecutor(){
        var executor=new ThreadPoolTaskExecutor();executor.setCorePoolSize(2);executor.setMaxPoolSize(8);executor.setQueueCapacity(128);executor.setThreadNamePrefix("mes-async-");executor.setTaskDecorator(traceTaskDecorator());return executor;
    }
    @Override public void configureAsyncSupport(AsyncSupportConfigurer configurer){configurer.setTaskExecutor(trainingMvcExecutor());}
}
