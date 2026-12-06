package com.upc.computer.assistant.v2.operations;
import com.upc.computer.assistant.v2.action.*;
import com.upc.computer.common.BusinessException;
import com.upc.computer.dto.LoginResponse;
import com.upc.computer.service.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class WarehouseInboundChoiceTest {
    final MesRuntimeStore store=mock(MesRuntimeStore.class);
    final WarehouseLocationService locations=mock(WarehouseLocationService.class);
    final WarehouseSlotService slots=mock(WarehouseSlotService.class);
    final AgentActionCatalog catalog=new AgentActionCatalog();
    final AgentActionPlanService plans=mock(AgentActionPlanService.class);
    final WarehouseInboundChoice service=new WarehouseInboundChoice(store,locations,slots,catalog,plans);
    LoginResponse user(String role){var u=new LoginResponse();u.setRoleCode(role);return u;}
    WarehouseInboundChoiceTest(){
        var state=new MesRuntimeStore.MesRuntimeState();state.getInboundTasks().add(new LinkedHashMap<>(Map.of("id","IN003","status","待入库","quantity",10,"productModel","显示器","batchNo","B1","sourceType","质检合格")));
        when(store.load()).thenReturn(state);
        when(locations.locationMap()).thenReturn(Map.of("zones",List.of(Map.of("code","FG-WH","locations",List.of(Map.of("bins",List.of(Map.of("id","FG-A01-5","occupied",0),Map.of("id","FG-A01-4","occupied",1))))),Map.of("code","RM-WH","locations",List.of()))));
        when(slots.listAvailableSlots("FINISHED",null)).thenReturn(List.of(Map.of("slotCode","FG-A01-5")));
    }
    @Test void showsActualFinishedSlotsAndRequestsTaskWithoutWriting(){
        var p=service.preview(Map.of(),user("WAREHOUSE"),"s");
        assertThat(p.status()).isEqualTo("NEEDS_INPUT");assertThat(p.missingFields()).extracting(AgentRequiredField::name).containsExactly("taskId");
        assertThat((Map<String,Object>)p.planning().get("warehouse")).containsEntry("total",2).containsEntry("free",1L).containsEntry("occupied",1L);
        verifyNoInteractions(plans);verify(store,never()).save(any());
    }
    @Test void requiresSlotThenOnlyPreparesConfirmation(){
        var selected=service.preview(Map.of("taskId","IN003"),user("ADMIN"),"s");
        assertThat(selected.missingFields()).extracting(AgentRequiredField::name).containsExactly("slotCode");
        when(plans.previewProduction(eq("confirmInbound"),anyMap(),any(),eq("s"))).thenReturn(new AgentPlanOutcome("PENDING","ok",List.of(),Map.of("proposalId","p","params",Map.of("taskId","IN003","slotCode","FG-A01-5"))));
        var result=service.preview(Map.of("taskId","IN003","slotCode","FG-A01-5"),user("ADMIN"),"s");
        assertThat(result.status()).isEqualTo("PENDING");assertThat(result.message()).contains("10","B1");verify(plans,never()).confirmProduction(any(),any(),any());
    }
    @Test void rejectsOccupiedWrongWarehouseAndStaleTask(){
        for(String slot:List.of("FG-A01-4","RM-A01-1","unknown"))assertThatThrownBy(()->service.preview(Map.of("taskId","IN003","slotCode",slot),user("ADMIN"),"s")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->service.preview(Map.of("taskId","IN999"),user("ADMIN"),"s")).isInstanceOf(BusinessException.class);verifyNoInteractions(plans);
    }
    @Test void refusesOperatorBeforeReadingAnyWarehouseData(){
        assertThatThrownBy(()->service.context(user("OPERATOR"))).isInstanceOf(BusinessException.class);verifyNoInteractions(store,locations,slots);
    }
    @Test void parsesScopedIdentifiersWithoutCapturingKnowledgeIngestion(){
        assertThat(ProductionCommand.detect("成品入库")).isEqualTo(ProductionCommand.INBOUND);
        assertThat(ProductionCommand.detect("上传PDF知识入库")).isNull();
        assertThat(ProductionCommand.INBOUND.bind("选择 IN003 存入 FG-A01-5",Map.of())).containsEntry("taskId","IN003").containsEntry("slotCode","FG-A01-5");
        assertThat(ProductionCommand.detect("成品入库情况怎么样")).isNull();
    }
}
