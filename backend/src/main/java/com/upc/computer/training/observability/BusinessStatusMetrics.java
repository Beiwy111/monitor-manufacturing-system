package com.upc.computer.training.observability;
import com.upc.computer.common.Result;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.MethodParameter;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.*;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;
@ControllerAdvice @ConditionalOnProperty(name="mes.training.metrics.enabled",havingValue="true")
public class BusinessStatusMetrics implements ResponseBodyAdvice<Object> {
    public boolean supports(MethodParameter parameter,Class<? extends HttpMessageConverter<?>> converter){return true;}
    public Object beforeBodyWrite(Object body,MethodParameter parameter,MediaType type,Class<? extends HttpMessageConverter<?>> converter,ServerHttpRequest request,ServerHttpResponse response){if(body instanceof Result<?> result&&request instanceof ServletServerHttpRequest servlet)servlet.getServletRequest().setAttribute("mes.business.code",result.getCode());return body;}
}
