package com.upc.computer.training.observability;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.web.servlet.DispatcherServletAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.ServletWebServerFactoryAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.annotation.*;
import org.springframework.web.bind.annotation.*;
import java.net.URI;
import java.net.http.*;
import static org.assertj.core.api.Assertions.*;

class RequestTraceServerTest {
    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods=false)
    @Import({ServletWebServerFactoryAutoConfiguration.class,DispatcherServletAutoConfiguration.class,WebMvcAutoConfiguration.class,TraceConfiguration.class})
    static class ProbeConfiguration {
        @Bean ProbeController probeController(){return new ProbeController();}
    }
    @org.springframework.boot.test.context.TestComponent
    @RestController static class ProbeController {
        @GetMapping("/trace-probe") String probe(){return "ok";}
        @GetMapping("/trace-error") String error(){throw new IllegalStateException("controlled probe failure");}
    }
    @Test void actualTomcatUsesLog4j2AndReturnsTraceOnSuccessAndFailure() throws Exception {
        assertThat(org.slf4j.LoggerFactory.getILoggerFactory().getClass().getName()).containsIgnoringCase("log4j");
        assertThatThrownBy(()->Class.forName("ch.qos.logback.classic.LoggerContext")).isInstanceOf(ClassNotFoundException.class);
        var app=new SpringApplication(ProbeConfiguration.class);
        try(var context=(ServletWebServerApplicationContext)app.run("--server.port=0","--logging.config=classpath:log4j2-spring.xml","--spring.main.web-application-type=servlet")){
            var client=HttpClient.newHttpClient();int port=context.getWebServer().getPort();
            for(String path:new String[]{"/trace-probe","/trace-error"}){
                var response=client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path)).GET().build(),HttpResponse.BodyHandlers.ofString());
                assertThat(response.statusCode()).isEqualTo(path.endsWith("error")?500:200);
                assertThat(response.headers().firstValue("X-Trace-Id").orElse("")).matches("[0-9a-f]{32}");
            }
        }
    }
}
