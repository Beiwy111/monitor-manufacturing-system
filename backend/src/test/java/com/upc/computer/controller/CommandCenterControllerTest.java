package com.upc.computer.controller;

import com.upc.computer.common.*;
import com.upc.computer.dto.LoginResponse;
import com.upc.computer.service.*;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CommandCenterControllerTest {
    private final CommandCenterService service=mock(CommandCenterService.class);
    private final JwtUtil jwt=mock(JwtUtil.class);
    private final AuthService auth=mock(AuthService.class);
    private final CommandCenterController controller=new CommandCenterController(service,jwt,auth);

    @Test void rejectsAnonymousAndCustomerSessionsBeforeReadingBusiness() {
        assertEquals(401,assertThrows(BusinessException.class,()->controller.snapshot(null)).getCode());
        var customer=new LoginResponse();customer.setUserId(5L);customer.setRoleCode("CUSTOMER");
        when(jwt.extractTokenFromHeader("Bearer fixture")).thenReturn("fixture");
        when(jwt.validateToken("fixture")).thenReturn(true);when(auth.getLoginSession("fixture")).thenReturn(customer);
        assertEquals(403,assertThrows(BusinessException.class,()->controller.snapshot("Bearer fixture")).getCode());
        verifyNoInteractions(service);
    }

    @Test void acceptsManagerOnlyWithActiveServerSession() {
        when(jwt.extractTokenFromHeader("Bearer fixture")).thenReturn("fixture");when(jwt.validateToken("fixture")).thenReturn(true);
        assertEquals(401,assertThrows(BusinessException.class,()->controller.snapshot("Bearer fixture")).getCode());
        var manager=new LoginResponse();manager.setUserId(2L);manager.setRoleCode("MANAGER");
        when(auth.getLoginSession("fixture")).thenReturn(manager);when(service.snapshot()).thenReturn(Map.of("dataSource","business-database"));
        assertEquals("business-database",controller.snapshot("Bearer fixture").getData().get("dataSource"));
    }
}
