package com.upc.computer.controller;

import com.upc.computer.common.*;
import com.upc.computer.dto.*;
import com.upc.computer.service.*;
import com.upc.computer.config.CoreBusinessAccessInterceptor;
import org.junit.jupiter.api.*;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class CoreBusinessBoundaryTest {
    MockMvc http;
    MesWorkflowService workflow;
    AuthService auth;
    JwtUtil jwt;
    WarehouseBarcodeService barcode;
    ProductionProcessService process;
    @BeforeEach void fixture() {
        var controller=new MesController();workflow=mock(MesWorkflowService.class);
        ReflectionTestUtils.setField(controller,"mesWorkflowService",workflow);
        auth=mock(AuthService.class);jwt=mock(JwtUtil.class);
        when(jwt.extractTokenFromHeader("Bearer valid")).thenReturn("valid");
        when(jwt.validateToken("valid")).thenReturn(true);
        session("OPERATOR","li_operator");
        var warehouse=new WarehouseBarcodeController();barcode=mock(WarehouseBarcodeService.class);
        ReflectionTestUtils.setField(warehouse,"warehouseBarcodeService",barcode);
        var production=new ProductionProcessController();process=mock(ProductionProcessService.class);
        ReflectionTestUtils.setField(production,"productionProcessService",process);
        http=MockMvcBuilders.standaloneSetup(controller,new ProductionController(),new MaterialController(),new QualityController(),warehouse,production)
                .setControllerAdvice(new GlobalExceptionHandler(),new com.upc.computer.config.CoreBusinessIdentityAdvice())
                .addInterceptors(new CoreBusinessAccessInterceptor(jwt,auth)).build();
    }
    void session(String role,String name) {
        var s=new LoginResponse();s.setUserId(1L);s.setUsername(name);s.setRoleCode(role);
        when(auth.getLoginSession("valid")).thenReturn(s);
    }
    @Test void anonymousActionCannotMutate() throws Exception {
        http.perform(post("/mes/action").contentType(MediaType.APPLICATION_JSON).content("{\"action\":\"createDispatch\"}"))
                .andExpect(jsonPath("$.code").value(401));verifyNoInteractions(workflow);
    }
    @Test void operatorCannotForgeManagerRole() throws Exception {
        http.perform(post("/mes/action").header("Authorization","Bearer valid").contentType(MediaType.APPLICATION_JSON)
                .content("{\"action\":\"createDispatch\",\"operator\":\"boss\",\"roleKey\":\"manager\",\"payload\":{}}"))
                .andExpect(jsonPath("$.code").value(403));verifyNoInteractions(workflow);
    }
    @Test void legitimateActionUsesSessionIdentity() throws Exception {
        http.perform(post("/mes/action").header("Authorization","Bearer valid").contentType(MediaType.APPLICATION_JSON)
                .content("{\"action\":\"acceptDispatch\",\"operator\":\"someone_else\",\"roleKey\":\"admin\",\"payload\":{}}"))
                .andExpect(jsonPath("$.code").value(200));
        verify(workflow).execute(argThat(r -> "li_operator".equals(r.getOperator())&&"operator".equals(r.getRoleKey())));
    }
    @Test void oldGetWriteCannotBypassTheWorkflow() throws Exception {
        session("ADMIN","admin");
        http.perform(get("/production/dispatch/delete").header("Authorization","Bearer valid").param("dispatchId","1"))
                .andExpect(jsonPath("$.code").value(409));
    }
    @Test void oldFoundationGetWritersAlsoRequireAuthenticationAndPost() throws Exception {
        http.perform(get("/production/route/delete").param("routeId","1")).andExpect(jsonPath("$.code").value(401));
        session("PLANNER","li_planner");
        http.perform(get("/production/route/delete").header("Authorization","Bearer valid").param("routeId","1"))
                .andExpect(jsonPath("$.code").value(405));
    }
    @Test void oldInventoryAndInspectionRawUpdatesAreRejected() throws Exception {
        session("ADMIN","admin");
        for (String path: new String[]{"/material/inventory/update","/material/transaction/insert","/quality/inspection/update","/quality/nonconforming/delete"})
            http.perform(post(path).header("Authorization","Bearer valid").contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(jsonPath("$.code").value(409));
    }
    @Test void warehouseCannotEnterQualityDecisionEndpoint() throws Exception {
        session("WAREHOUSE","zhou_warehouse");
        http.perform(post("/quality/inspection/pass").header("Authorization","Bearer valid").contentType(MediaType.APPLICATION_JSON).content("{\"inspectionId\":1}"))
                .andExpect(jsonPath("$.code").value(403));
    }
    @Test void forceCompletingAllProductionIsRetiredEvenForAdmin() throws Exception {
        session("ADMIN","admin");
        http.perform(post("/mes/admin/release-occupancy").header("Authorization","Bearer valid"))
                .andExpect(jsonPath("$.code").value(409));
    }
    @Test void barcodeScanCannotUseAQueryParameterToForgeTheOperator() throws Exception {
        session("WAREHOUSE","zhou_warehouse");
        http.perform(post("/warehouse/barcode/scan").param("operator","someone_else")
                .header("Authorization","Bearer valid").contentType(MediaType.APPLICATION_JSON).content("{\"barcodeNo\":\"TEST\"}"))
                .andExpect(jsonPath("$.code").value(200));
        verify(barcode).scanBarcode(anyMap(),eq("zhou_warehouse"));
    }
    @Test void processCreatorAlsoComesFromTheSession() throws Exception {
        session("PLANNER","li_planner");
        http.perform(post("/production/process/routes").param("operator","someone_else")
                .header("Authorization","Bearer valid").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(jsonPath("$.code").value(200));
        verify(process).saveRoute(any(),eq("li_planner"));
    }
}
