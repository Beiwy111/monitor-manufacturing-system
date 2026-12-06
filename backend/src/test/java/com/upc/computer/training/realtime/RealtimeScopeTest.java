package com.upc.computer.training.realtime;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.upc.computer.common.JwtUtil;
import com.upc.computer.dto.LoginResponse;
import com.upc.computer.service.AuthService;
import com.upc.computer.training.events.BusinessEvent;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class RealtimeScopeTest {
    @Test void noEventBeforeAuthenticationAndOnlyPersistedRoleAndTargetReceiveIt()throws Exception{
        var jwt=mock(JwtUtil.class);var auth=mock(AuthService.class);var actor=new LoginResponse();actor.setUserId(7L);actor.setUsername("own");actor.setRoleCode("OPERATOR");when(jwt.validateToken("valid")).thenReturn(true);when(auth.getLoginSession("valid")).thenReturn(actor);
        try(var hub=new RealtimeHub(jwt,auth,new ObjectMapper(),"test")){
            var session=mock(WebSocketSession.class);when(session.getId()).thenReturn("one");when(session.isOpen()).thenReturn(true);hub.afterConnectionEstablished(session);
            var event=BusinessEvent.create("production.dispatch.created","DT-1",List.of(new BusinessEvent.Target("OPERATOR","own")),Map.of());hub.broadcast(event);verify(session,never()).sendMessage(any());
            hub.handleTextMessage(session,new TextMessage("{\"type\":\"authenticate\",\"token\":\"valid\"}"));clearInvocations(session);
            hub.broadcast(BusinessEvent.create("production.dispatch.created","DT-other",List.of(new BusinessEvent.Target("OPERATOR","other")),Map.of()));verify(session,never()).sendMessage(argThat(m->m.getPayload().toString().contains("business.changed")));
            hub.broadcast(event);verify(session,times(1)).sendMessage(argThat(m->m.getPayload().toString().contains("business.changed")));clearInvocations(session);hub.broadcast(event);verify(session,never()).sendMessage(argThat(m->m.getPayload().toString().contains("business.changed")));
            when(auth.getLoginSession("valid")).thenReturn(null);hub.broadcast(BusinessEvent.create("production.dispatch.created","DT-2",event.recipients(),Map.of()));verify(session).close(any());
        }
    }
}
