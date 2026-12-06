package com.upc.computer.config;

import com.upc.computer.common.BusinessException;
import com.upc.computer.dto.*;
import org.springframework.core.MethodParameter;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import java.lang.reflect.Type;
import java.util.*;

@ControllerAdvice
public class CoreBusinessIdentityAdvice extends RequestBodyAdviceAdapter {
    @Override public boolean supports(MethodParameter p,Type t,Class<? extends HttpMessageConverter<?>> c){return true;}
    @Override public Object afterBodyRead(Object body,HttpInputMessage input,MethodParameter p,Type t,Class<? extends HttpMessageConverter<?>> c) {
        var request=input instanceof ServletServerHttpRequest servlet?servlet.getServletRequest():
                RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs?attrs.getRequest():null;
        if(request==null) return body;
        var session=request.getAttribute(CoreBusinessAccessInterceptor.SESSION_ATTRIBUTE);
        if(!(session instanceof LoginResponse user)) return body;
        String role=CoreBusinessAccessInterceptor.roleKey(user);
        if(body instanceof MesActionRequest action) {
            requireAction(action.getAction(),role);
            action.setOperator(user.getUsername());action.setRoleKey(role);
        } else if(body instanceof QualityActionRequest quality) {
            quality.setOperator(user.getUsername());
        } else if(body instanceof Map<?,?> map) {
            var trusted=new LinkedHashMap<Object,Object>(map);
            trusted.put("operator",user.getUsername());trusted.put("roleKey",role);
            return trusted;
        }
        return body;
    }
    static void requireAction(String action,String role) {
        if("admin".equals(role)) return;
        String owner=switch(action==null?"":action) {
            case "createOrder","auditOrder","recognizeOrderOcr","submitOrder","submitOrderToPlanner","deleteOrder" -> "order";
            case "createPlan","updatePlan","previewPlanAgent","agentCreatePlan","previewSmartPlans","generateSmartPlans","previewOrderPlanning","comparePlanSchemes","validateProductionPlan","saveProductionPlan","saveBatchProductionPlans","copyProductionPlan","loadManualPlanWizard","publishPlan","submitPlanToManager","deletePlan" -> "planner";
            case "agentBatchDispatch","previewSmartDispatch","confirmSmartDispatch","createWorkOrder","releaseWorkOrder","createDispatch","confirmReport","deleteWorkOrder","deleteDispatch","deleteReport" -> "manager";
            case "acceptDispatch","startDispatch","pickMaterial","pickAllMaterials","submitReport","submitToInspection" -> "operator";
            case "submitInspection","generateQualityReport","scrapDefect","reworkDefect","deleteInspection","deleteDefect" -> "quality";
            case "confirmInbound","issueMaterial","shipDelivery","receivePurchase","deleteInboundTask","deleteIssueTask","deleteDelivery" -> "warehouse";
            case "createPurchaseOrder","deletePurchaseOrder" -> "purchase";
            case "handleAlarm","updateEquipment","deleteAlarm" -> "device";
            case "createAftersale","processAftersale","deleteAftersale" -> "aftersale";
            case "confirmCostSettlement","exportCostSettlement","deleteCostSettlement" -> "cost";
            default -> "";
        };
        boolean shared=Set.of("listPickTasks","listPlanSchedules","listPlanHistory","qualityReportDetail","createAlarm").contains(action==null?"":action)
                &&Set.of("planner","manager","operator","quality","warehouse","device").contains(role);
        if(!role.equals(owner)&&!shared) throw new BusinessException(403,"当前登录角色无权执行该业务动作");
    }
}
