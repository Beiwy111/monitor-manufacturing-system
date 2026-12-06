package com.upc.computer.assistant.v2.operations;

import com.upc.computer.assistant.v2.action.*;
import com.upc.computer.common.BusinessException;
import com.upc.computer.dto.LoginResponse;
import com.upc.computer.service.*;
import org.springframework.stereotype.Service;
import java.util.*;

/** Read actual warehouse state; all writes remain in the existing confirmed MES action. */
@Service
public class WarehouseInboundChoice {
    private final MesRuntimeStore runtime;
    private final WarehouseLocationService locations;
    private final WarehouseSlotService slots;
    private final AgentActionCatalog catalog;
    private final AgentActionPlanService plans;
    public WarehouseInboundChoice(MesRuntimeStore runtime, WarehouseLocationService locations,
            WarehouseSlotService slots, AgentActionCatalog catalog, AgentActionPlanService plans) {
        this.runtime=runtime;this.locations=locations;this.slots=slots;this.catalog=catalog;this.plans=plans;
    }
    @SuppressWarnings("unchecked")
    public Map<String,Object> context(LoginResponse user) {
        catalog.requireAllowed("confirmInbound",user.getRoleCode());
        var tasks=runtime.load().getInboundTasks().stream().filter(t->"待入库".equals(t.get("status"))).toList();
        var zones=((List<Map<String,Object>>)locations.locationMap().get("zones")).stream()
                .filter(z->"FG-WH".equals(z.get("code"))).toList();
        var bins=zones.stream().flatMap(z->((List<Map<String,Object>>)z.get("locations")).stream())
                .flatMap(l->((List<Map<String,Object>>)l.get("bins")).stream()).toList();
        long occupied=bins.stream().filter(b->((Number)b.get("occupied")).intValue()>0).count();
        return Map.of("tasks",tasks,"zones",zones,"total",bins.size(),"occupied",occupied,"free",bins.size()-occupied);
    }
    @SuppressWarnings("unchecked")
    public ProductionOperationService.Preview preview(Map<String,Object> fields,LoginResponse user,String sessionId) {
        var map=context(user);
        var tasks=(List<Map<String,Object>>)map.get("tasks");
        var planning=new LinkedHashMap<String,Object>();planning.put("warehouse",map);
        if(tasks.isEmpty())return new ProductionOperationService.Preview("COMPLETED","当前没有待入库的成品任务。请先完成成品质检放行，再办理入库。","confirmInbound",fields,List.of(),null,Map.of(),List.of(),null,planning);
        var options=new LinkedHashMap<String,List<Map<String,Object>>>();
        options.put("taskId",tasks.stream().map(t->Map.<String,Object>of("value",t.get("id"),"label",t.get("id")+" · "+t.get("productModel"),"description",t.get("quantity")+" 件 · 批次 "+Objects.toString(t.get("batchNo"),"未记录")+" · "+t.get("sourceType"))).toList());
        if(!fields.containsKey("taskId"))return need(fields,"请选择待入库成品。下方显示成品仓的实际占用和空闲库位。","taskId","待入库任务",options,planning);
        var task=tasks.stream().filter(t->Objects.equals(t.get("id"),fields.get("taskId"))).findFirst().orElseThrow(()->new BusinessException(409,"该入库任务不存在或已入库，请重新选择"));
        planning.put("inboundTask",task);
        if(!fields.containsKey("slotCode"))return need(fields,"已选择 **"+task.get("id")+"**："+task.get("productModel")+"，**"+task.get("quantity")+" 件**。请选择绿色空闲库位，或输入库位编码；红色库位已占用。","slotCode","成品库位",options,planning);
        String slot=fields.get("slotCode").toString();
        if(slots.listAvailableSlots("FINISHED",null).stream().noneMatch(s->slot.equals(s.get("slotCode"))))throw new BusinessException(409,"所选库位不属于可用成品库位或已占用，请重新选择");
        var outcome=plans.previewProduction("confirmInbound",fields,user,sessionId);
        var card=new LinkedHashMap<>(outcome.confirmation());
        card.put("title","确认成品入库 · "+task.get("id"));
        card.put("adjustmentHint","确认后按现有仓储流程登记库存、生成入库记录并占用库位。可在对话中修改库位后重新确认。");
        return new ProductionOperationService.Preview(outcome.status(),"请核对 **"+task.get("productModel")+" · "+task.get("quantity")+" 件**，批次 **"+Objects.toString(task.get("batchNo"),"未记录")+"**，存入 **"+slots.formatSlotLabel(slot)+"**。确认后执行入库。","confirmInbound",fields,outcome.missingFields(),card,options,List.of(),null,planning);
    }
    private ProductionOperationService.Preview need(Map<String,Object> fields,String text,String key,String label,Map<String,List<Map<String,Object>>> options,Map<String,Object> planning){
        return new ProductionOperationService.Preview("NEEDS_INPUT",text,"confirmInbound",fields,List.of(new AgentRequiredField(key,label)),null,options,List.of(),null,planning);
    }
}
