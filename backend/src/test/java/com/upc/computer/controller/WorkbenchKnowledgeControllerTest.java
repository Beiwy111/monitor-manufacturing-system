package com.upc.computer.controller;

import com.upc.computer.common.GlobalExceptionHandler;
import com.upc.computer.common.JwtUtil;
import com.upc.computer.assistant.v2.runtime.KnowledgeEvidenceClient;
import com.upc.computer.assistant.v2.runtime.KnowledgeSpaceClient;
import java.util.Map;
import com.upc.computer.dto.LoginResponse;
import com.upc.computer.service.AuthService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WorkbenchKnowledgeControllerTest {
    @Test void neo4jUsesAuthenticatedOwnerRejectsInjectionAndRechecksSession()throws Exception{
        var auth=mock(AuthService.class);var jwt=mock(JwtUtil.class);
        var graph=mock(com.upc.computer.assistant.v2.runtime.Neo4jViewClient.class);
        var api=new WorkbenchKnowledgeController(auth,jwt,"test");ReflectionTestUtils.setField(api,"neo4jView",graph);
        var mvc=MockMvcBuilders.standaloneSetup(api).setControllerAdvice(new GlobalExceptionHandler()).build();
        mvc.perform(get("/assistant-v2/knowledge/neo4j")).andExpect(jsonPath("$.code").value(401));
        when(jwt.extractTokenFromHeader("Bearer session")).thenReturn("session");when(jwt.validateToken("session")).thenReturn(true);identity(auth);
        for(var pair:Map.of("cypher","MATCH(n)","owner","1","scope","all","documentId","../other").entrySet())
            mvc.perform(get("/assistant-v2/knowledge/neo4j").header("Authorization","Bearer session").param(pair.getKey(),pair.getValue()))
                .andExpect(jsonPath("$.code").value(400));
        mvc.perform(get("/assistant-v2/knowledge/neo4j").header("Authorization","Bearer session").param("scope","public","uploads"))
            .andExpect(jsonPath("$.code").value(400));
        verifyNoInteractions(graph);
        when(graph.get("uploads",null,42L)).thenReturn(Map.of("source","neo4j","status","EMPTY"));
        mvc.perform(get("/assistant-v2/knowledge/neo4j").header("Authorization","Bearer session").header("X-Knowledge-Owner","1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.source").value("neo4j"));
        verify(graph).get("uploads",null,42L);
        when(graph.get("public",null,42L)).thenAnswer(invocation->{when(auth.getLoginSession("session")).thenReturn(null);return Map.of("source","neo4j");});
        mvc.perform(get("/assistant-v2/knowledge/neo4j").header("Authorization","Bearer session").param("scope","public"))
            .andExpect(jsonPath("$.code").value(401));
    }
    static LoginResponse identity(AuthService auth){
        var user=new LoginResponse();user.setUserId(42L);user.setRoleId(4L);user.setRoleCode("QC");
        var current=new com.upc.computer.entity.User();current.setUserId(42L);current.setRoleId(4L);current.setStatus(1);
        when(auth.getCurrentUser(42L)).thenReturn(current);when(auth.getLoginSession("session")).thenReturn(user);return user;
    }
    @Test void semanticSpaceUsesAuthenticatedOwnerForAllRoles()throws Exception{
        var auth=mock(AuthService.class);var jwt=mock(JwtUtil.class);var semantic=mock(KnowledgeSpaceClient.class);
        var api=new WorkbenchKnowledgeController(auth,jwt,"test");ReflectionTestUtils.setField(api,"semanticSpace",semantic);
        var mvc=MockMvcBuilders.standaloneSetup(api).setControllerAdvice(new GlobalExceptionHandler()).build();
        mvc.perform(get("/assistant-v2/knowledge/space")).andExpect(jsonPath("$.code").value(401));
        when(jwt.extractTokenFromHeader("Bearer session")).thenReturn("session");when(jwt.validateToken("session")).thenReturn(true);
        var user=identity(auth);
        for(String scope:new String[]{"uploads","all"}){
            when(semantic.space(scope,null,null,42L)).thenReturn(Map.of("status","EMPTY","total",0));
            mvc.perform(get("/assistant-v2/knowledge/space").header("Authorization","Bearer session").header("X-Knowledge-Owner","1")
                .param("scope",scope)).andExpect(jsonPath("$.data.total").value(0));
            verify(semantic).space(scope,null,null,42L);
        }
        when(semantic.space("public",null,null,42L)).thenReturn(Map.of("status","EMPTY","total",0));
        mvc.perform(get("/assistant-v2/knowledge/space").header("Authorization","Bearer session"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(0));
        user.setRoleCode("ADMIN");when(semantic.space("all",null,null,42L)).thenReturn(Map.of("status","READY","total",372));
        mvc.perform(get("/assistant-v2/knowledge/space").header("Authorization","Bearer session").param("scope","all"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(372));
    }

    @Test void semanticSpaceRejectsMalformedRequestsAndRechecksSessionAfterRead()throws Exception{
        var auth=mock(AuthService.class);var jwt=mock(JwtUtil.class);var semantic=mock(KnowledgeSpaceClient.class);
        var api=new WorkbenchKnowledgeController(auth,jwt,"test");ReflectionTestUtils.setField(api,"semanticSpace",semantic);
        var mvc=MockMvcBuilders.standaloneSetup(api).setControllerAdvice(new GlobalExceptionHandler()).build();
        when(jwt.extractTokenFromHeader("Bearer session")).thenReturn("session");when(jwt.validateToken("session")).thenReturn(true);
        identity(auth);
        for(var parameters:Map.of("scope","unknown","releaseId","../secret","collection","private").entrySet())
            mvc.perform(get("/assistant-v2/knowledge/space").header("Authorization","Bearer session").param(parameters.getKey(),parameters.getValue()))
                .andExpect(jsonPath("$.code").value(400));
        verifyNoInteractions(semantic);
        when(semantic.space("public",null,null,42L)).thenAnswer(invocation->{when(auth.getLoginSession("session")).thenReturn(null);return Map.of("status","READY");});
        mvc.perform(get("/assistant-v2/knowledge/space").header("Authorization","Bearer session"))
            .andExpect(jsonPath("$.code").value(401));
    }
    @Test void catalogRequiresALiveLoginSession() throws Exception {
        var api = new WorkbenchKnowledgeController(mock(AuthService.class), mock(JwtUtil.class), "test");
        var mvc = MockMvcBuilders.standaloneSetup(api).setControllerAdvice(new GlobalExceptionHandler()).build();
        mvc.perform(get("/assistant-v2/knowledge/catalog")).andExpect(jsonPath("$.code").value(401));
    }

    @Test void catalogReleaseChangeReachesTheBrowserAsHttpConflict() throws Exception {
        var auth = mock(AuthService.class);
        var jwt = mock(JwtUtil.class);
        var knowledge = mock(KnowledgeEvidenceClient.class);
        var api = new WorkbenchKnowledgeController(auth, jwt, "test");
        ReflectionTestUtils.setField(api, "knowledge", knowledge);
        var mvc = MockMvcBuilders.standaloneSetup(api).setControllerAdvice(new GlobalExceptionHandler()).build();
        String release = "a".repeat(32);
        when(jwt.extractTokenFromHeader("Bearer session")).thenReturn("session");
        when(jwt.validateToken("session")).thenReturn(true);
        when(auth.getLoginSession("session")).thenReturn(new LoginResponse());
        when(knowledge.catalog(5, 100, release)).thenThrow(new KnowledgeEvidenceClient.CatalogChanged());
        mvc.perform(get("/assistant-v2/knowledge/catalog").header("Authorization", "Bearer session")
                .param("offset", "5").param("releaseId", release))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(409));
    }
}
