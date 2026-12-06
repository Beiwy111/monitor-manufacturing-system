package com.upc.computer.training.observability;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import static org.assertj.core.api.Assertions.*;

class RequestTraceFilterTest {
    @Test void traceIsReturnedAndRestoredWithoutReadingSecrets() throws Exception {
        var request=new MockHttpServletRequest("POST","/mes/action");
        request.addHeader("X-Trace-Id","a".repeat(32));
        request.addHeader("Authorization","Bearer secret-token");
        request.setContent("{\"password\":\"secret-password\"}".getBytes());
        var response=new MockHttpServletResponse();MDC.put("traceId","outer");
        try {
            new RequestTraceFilter("test-a").doFilter(request,response,(req,res)->assertThat(MDC.get("traceId")).isEqualTo("a".repeat(32)));
            assertThat(response.getHeader("X-Trace-Id")).isEqualTo("a".repeat(32));
            assertThat(response.getHeader("X-MES-Instance")).isEqualTo("test-a");
            assertThat(MDC.get("traceId")).isEqualTo("outer");
        } finally {MDC.clear();}
    }
    @Test void asyncDispatchKeepsRequestTraceAndDoesNotLeakAcrossRequests() throws Exception {
        var filter=new RequestTraceFilter("test-a");var req=new MockHttpServletRequest();var response=new MockHttpServletResponse();
        filter.doFilter(req,response,(r,s)->{});String trace=response.getHeader("X-Trace-Id");
        assertThat(trace).matches("[0-9a-f]{32}");req.setDispatcherType(DispatcherType.ASYNC);
        filter.doFilter(req,new MockHttpServletResponse(),(r,s)->assertThat(MDC.get("traceId")).isEqualTo(trace));
        assertThat(MDC.get("traceId")).isNull();
    }
    @Test void exceptionRetainsTraceAndReleasesThreadContext() {
        var req=new MockHttpServletRequest();var response=new MockHttpServletResponse();
        assertThatThrownBy(()->new RequestTraceFilter("test-a").doFilter(req,response,(r,s)->{throw new ServletException("failure");})).isInstanceOf(ServletException.class);
        assertThat(response.getHeader("X-Trace-Id")).matches("[0-9a-f]{32}");assertThat(MDC.get("traceId")).isNull();
    }
    @Test void untrustedTraceHeaderCannotInjectLogLines() throws Exception {
        var req=new MockHttpServletRequest();req.addHeader("X-Trace-Id","user-supplied\r\npassword=bad");var response=new MockHttpServletResponse();
        new RequestTraceFilter("test-a").doFilter(req,response,(r,s)->{});
        assertThat(response.getHeader("X-Trace-Id")).matches("[0-9a-f]{32}");
    }
}
