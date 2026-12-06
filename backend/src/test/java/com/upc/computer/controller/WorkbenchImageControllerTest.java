package com.upc.computer.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.upc.computer.common.BusinessException;
import com.upc.computer.common.JwtUtil;
import com.upc.computer.config.*;
import com.upc.computer.dto.LoginResponse;
import com.upc.computer.service.AuthService;
import com.upc.computer.service.YoloVisionClient;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Map;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockMultipartFile;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WorkbenchImageControllerTest {
    final JwtUtil jwt=mock(JwtUtil.class);
    final AuthService auth=mock(AuthService.class);
    final YoloVisionClient detector=mock(YoloVisionClient.class);
    final AiProperties settings=new AiProperties();
    final AiClient vision=mock(AiClient.class);
    WorkbenchImageController controller(AiClient client,YoloVisionClient yolo){
        when(jwt.extractTokenFromHeader("Bearer local")).thenReturn("local");
        when(jwt.validateToken("local")).thenReturn(true);
        when(auth.getLoginSession("local")).thenReturn(new LoginResponse());
        return new WorkbenchImageController(auth,jwt,client,settings,yolo,new ObjectMapper());
    }
    MockMultipartFile picture() throws Exception {
        var image=new BufferedImage(200,200,BufferedImage.TYPE_INT_RGB);
        var g=image.createGraphics();
        g.setColor(Color.WHITE);g.fillRect(0,0,200,200);g.setColor(Color.RED);g.fillOval(30,30,140,140);g.dispose();
        var out=new ByteArrayOutputStream();ImageIO.write(image,"png",out);
        return new MockMultipartFile("file","shape.png","image/png",out.toByteArray());
    }
    @Test void requiresActiveSessionAndValidImage() throws Exception {
        var api=controller(vision,detector);
        assertThrows(BusinessException.class,()->api.ask(null,picture(),"图中是什么","auto"));
        var invalid=new MockMultipartFile("file","fake.png","image/png",new byte[]{1,2,3});
        assertThrows(BusinessException.class,()->api.ask("Bearer local",invalid,"","auto"));
        verifyNoInteractions(vision,detector);
    }
    @Test void ignoresSimulatedInference() throws Exception {
        var api=controller(vision,detector);
        when(detector.detect(any())).thenReturn(Map.of("rawResultValid",true,"mock",true));
        assertThrows(BusinessException.class,()->api.ask("Bearer local",picture(),"","screen"));
        verifyNoInteractions(vision);
    }
    @Test void referencesRequireSameAccountAndSessionAndUseAnnotatedFrame() throws Exception {
        var memory=new ChatImageMemory();
        var marked=new BufferedImage(100,50,BufferedImage.TYPE_INT_RGB);
        var out=new ByteArrayOutputStream(); ImageIO.write(marked,"jpg",out);
        var result=Map.<String,Object>of("count",1,"resultImage","data:image/jpeg;base64,"+java.util.Base64.getEncoder().encodeToString(out.toByteArray()),
            "detections",java.util.List.of(Map.of("box",java.util.List.of(60,0,90,10))));
        var ref=memory.save(8,"session-a",picture().getBytes(),"png","prior-run",result);
        var photo=memory.read(8,"session-a",ref);
        assertEquals("prior-run",photo.workRun());
        assertTrue(photo.locations().get(0).contains("右上"));
        assertTrue(photo.locations().get(0).contains("60.0%–90.0%"));
        assertThrows(BusinessException.class,()->memory.read(8,"session-b",ref));
        assertThrows(BusinessException.class,()->memory.read(9,"session-a",ref));
        var empty=memory.save(8,"session-a",picture().getBytes(),"png",null,Map.of("count",0));
        assertEquals(0,memory.read(8,"session-a",empty).count());
        var unavailable=memory.save(8,"session-a",picture().getBytes(),"png",null,null);
        assertNull(memory.read(8,"session-a",unavailable).count());
    }
    @Test void ordinaryPhotosSkipYoloAndScreensUseBothTools() throws Exception {
        var api=controller(vision,detector);
        when(vision.callWorkbenchVision(any(),anyString(),anyString())).thenReturn("ordinary","screen");
        when(vision.extractJson("ordinary")).thenReturn("{\"screen\":false,\"answer\":\"红色圆形\"}");
        when(vision.extractJson("screen")).thenReturn("{\"screen\":true,\"answer\":\"屏幕照片\"}");
        assertEquals("红色圆形",api.ask("Bearer local",picture(),"什么图形","auto").getData().get("answer"));
        verifyNoInteractions(detector);
        when(detector.detect(any())).thenReturn(Map.of("rawResultValid",true,"mock",false,"count",1));
        assertTrue(api.ask("Bearer local",picture(),"检查屏幕","auto").getData().get("answer").contains("1 处划痕候选"));
        verify(detector).detect(any());
    }
    @Test void explicitScreenDetectionDoesNotRequireTheWordScratchOrVisualClassification() throws Exception {
        var api=controller(vision,detector);
        when(detector.detect(any())).thenReturn(Map.of("rawResultValid",true,"mock",false,"count",0));
        when(vision.callWorkbenchVision(any(),anyString(),anyString())).thenReturn("reading");
        when(vision.extractJson("reading")).thenReturn("{\"screen\":false,\"answer\":\"显示器产品照片\"}");
        for (String question: java.util.List.of("帮我检测这个屏幕照片", "检查一下这台显示器", "请检验这个显示屏")) {
            var result=api.ask("Bearer local",picture(),question,"auto").getData();
            assertEquals("0",result.get("detectionCount"),question);
            assertTrue(result.get("answer").contains("画面观察"));
        }
        verify(detector,times(3)).detect(any());
    }
    @Test void softwareScreenshotsDoNotForceScreenInspection() throws Exception {
        var api=controller(vision,detector);
        when(vision.callWorkbenchVision(any(),anyString(),anyString())).thenReturn("reading");
        when(vision.extractJson("reading")).thenReturn("{\"screen\":false,\"answer\":\"这是软件报错截图\"}");
        api.ask("Bearer local",picture(),"帮我检查屏幕截图里的报错","auto");
        verifyNoInteractions(detector);
    }
    @ParameterizedTest
    @ValueSource(strings={"帮我对以上屏幕照片用YOLO去质检", "YOLO", "请用 yolo 质检", "用YOLOv8检测这张照片",
            "屏幕质检", "请对显示屏品检", "帮我做显示器外观检测"})
    void explicitInspectionReturnsDetectorEvidenceEvenWhenVisionSaysNotScreen(String question) throws Exception {
        var api=controller(vision,detector);
        var file=picture();
        when(detector.detect(file)).thenReturn(Map.of("rawResultValid",true,"mock",false,"count",1));
        when(vision.callWorkbenchVision(any(),anyString(),anyString())).thenReturn("reading");
        when(vision.extractJson("reading")).thenReturn("{\"screen\":false,\"answer\":\"照片中有浅色斑点\"}");
        var result=api.ask("Bearer local",file,question,"auto").getData();
        assertEquals("1",result.get("detectionCount"),question);
        assertTrue(result.get("answer").contains("YOLO 检出 1 处划痕候选"));
        verify(detector).detect(file);
    }
    @Test void explicitYoloInspectionSurvivesUnavailableVision() throws Exception {
        var api=controller(vision,detector);
        var file=picture();
        when(detector.detect(file)).thenReturn(Map.of("rawResultValid",true,"mock",false,"count",0));
        when(vision.callWorkbenchVision(any(),anyString(),anyString())).thenThrow(new java.io.IOException("unavailable"));
        var result=api.ask("Bearer local",file,"帮我对以上屏幕照片用YOLO去质检","auto").getData();
        assertEquals("0",result.get("detectionCount"));
        assertTrue(result.get("answer").contains("YOLO 未检出划痕候选框"));
        assertFalse(result.containsKey("annotatedImage"));
        verify(detector).detect(file);
    }
    @Test void preparedQualityImageFeedsDetectorWhileOriginalFeedsVision() throws Exception {
        var api=controller(vision,detector);
        var original=picture();
        var jpeg=new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(100,100,BufferedImage.TYPE_INT_RGB),"jpg",jpeg);
        var prepared=new MockMultipartFile("detectionFile","shape.jpg","image/jpeg",jpeg.toByteArray());
        when(detector.detect(any())).thenAnswer(call -> Map.of("rawResultValid",true,"mock",false,"count",
                java.util.Arrays.equals(((org.springframework.web.multipart.MultipartFile)call.getArgument(0)).getBytes(),prepared.getBytes())?1:0));
        when(vision.callWorkbenchVision(any(),anyString(),anyString())).thenReturn("reading");
        when(vision.extractJson("reading")).thenReturn("{\"screen\":true,\"answer\":\"屏幕照片\"}");
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(api).build();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/assistant-v2/images/ask")
                .file(original).file(prepared).param("question","YOLO 质检").header("Authorization","Bearer local"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data.detectionCount").value("1"));
        verify(vision).callWorkbenchVision(org.mockito.AdditionalMatchers.aryEq(VisionImageUtil.prepare(original.getBytes(),"png")),eq("image/png"),anyString());
    }
    @Test void malformedPreparedImageCannotReachDetector() throws Exception {
        var api=controller(vision,detector);
        when(detector.detect(any())).thenReturn(Map.of("rawResultValid",true,"mock",false,"count",0));
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(api)
            .setControllerAdvice(new com.upc.computer.common.GlobalExceptionHandler()).build();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/assistant-v2/images/ask")
                .file(picture()).file(new MockMultipartFile("detectionFile","fake.jpg","image/jpeg",new byte[]{1,2,3}))
                .param("question","YOLO").param("mode","screen").header("Authorization","Bearer local"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code").value(400));
        verifyNoInteractions(detector,vision);
    }
    @Test void yoloSoftwareScreenshotQuestionsDoNotForcePhysicalScratchInspection() throws Exception {
        var api=controller(vision,detector);
        when(vision.callWorkbenchVision(any(),anyString(),anyString())).thenReturn("reading");
        when(vision.extractJson("reading")).thenReturn("{\"screen\":false,\"answer\":\"这是 YOLO 软件报错截图\"}");
        var result=api.ask("Bearer local",picture(),"帮我检查 YOLO 软件截图里的报错","auto").getData();
        assertFalse(result.containsKey("detectionCount"));
        verifyNoInteractions(detector);
    }
    @Test void zeroScratchBoxesStillInterpretsVisibleMarksAndSuggestsADiscriminatingCheck() throws Exception {
        var api=controller(vision,detector);
        when(detector.detect(any())).thenReturn(Map.of("rawResultValid",true,"mock",false,"count",0));
        when(vision.callWorkbenchVision(any(),anyString(),contains("YOLO 未检出划痕候选框"))).thenReturn("reading");
        when(vision.extractJson("reading")).thenReturn("""
            {"screen":true,"answer":"屏幕右侧有浅色斑点","hypothesis":"优先排查表面附着物","verify":"清洁并在相同位置复拍"}
            """);
        var result=api.ask("Bearer local",picture(),"看下这个屏幕，缺陷情况怎么样","auto").getData();
        assertEquals("0",result.get("detectionCount"));
        for (String expected: new String[]{"未检出划痕","浅色斑点","附着物","复拍"})
            assertTrue(result.get("answer").contains(expected));
        assertFalse(result.containsKey("annotatedImage"));
    }
    @Test @EnabledIfEnvironmentVariable(named="WORKBENCH_LIVE_VISION",matches="1")
    void liveVisionDescribesAnUnlabelledImage() throws Exception {
        settings.setBaseUrl("https://dashscope.aliyuncs.com/compatible-mode/v1");
        settings.setModel("qwen-vl-plus");
        var answer=controller(new AiClient(settings),detector).ask("Bearer local",picture(),"描述图形及颜色","auto").getData().get("answer");
        assertTrue(answer.contains("红")&&answer.contains("圆"),answer);
        verifyNoInteractions(detector);
    }
}
