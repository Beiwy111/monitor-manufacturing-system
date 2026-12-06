package com.upc.computer.assistant.v2.operations;

import com.upc.computer.assistant.v2.action.AgentRequiredField;
import com.upc.computer.common.BusinessException;
import java.util.*;

/** Read-only order fulfilment arithmetic. Stock use is an intention, never a reservation. */
final class ProductionInventoryChoice {
    record Choice(int productionQty, Map<String,Object> summary, String message,
                  List<AgentRequiredField> missing, Map<String,List<Map<String,Object>>> options) {}

    static Choice resolve(String orderId, Map<String,Object> context, Map<String,Object> fields) {
        if(context==null || !(context.get("inventory") instanceof Map<?,?> stock)
                || !(stock.get("finishedGoodsStock") instanceof Number)) return null;
        int demand=integer(context.get("orderQuantity")),available=integer(stock.get("finishedGoodsStock"));
        if(demand<=0 || available<0) throw new BusinessException(409,"订单或成品库存数量无效，请核查原始记录");
        String mode=Objects.toString(fields.get("fulfillment"),"STOCK_FIRST");
        int qty=fields.containsKey("plannedQty")?integer(fields.get("plannedQty")):-1;
        int fromStock=fields.containsKey("stockQty")?integer(fields.get("stockQty")):-1;
        if(fields.containsKey("plannedQty") && qty<=0)throw new BusinessException(400,"新生产数量须为正整数；全用库存请选择库存优先");
        if(fields.containsKey("stockQty") && (fromStock<0 || fromStock>demand))throw new BusinessException(400,"库存使用数量须在 0 与订单需求之间");
        if(fromStock>=0 && qty>=0 && fromStock+qty!=demand)throw new BusinessException(400,"库存使用数量与新生产数量之和必须等于订单需求");
        if(fromStock>=0 && qty<0)qty=demand-fromStock;
        if("NEW_PRODUCTION".equals(mode) && qty<0)qty=demand;
        if("STOCK_ONLY".equals(mode)){qty=0;fromStock=demand;}
        boolean askQuantity="MIXED".equals(mode)&&qty<0;
        if(qty<0&&!askQuantity)qty=Math.max(0,demand-available);
        if(qty>demand)throw new BusinessException(400,"新生产数量不能超过当前订单需求");
        if(!askQuantity) {
            fromStock=demand-qty;
            if(fromStock>available)throw new BusinessException(409,"计划使用库存 "+fromStock+" 台，但当前账面可用仅 "+available+" 台；请增加新生产数量后重新预览");
        }
        var summary=new LinkedHashMap<String,Object>();
        summary.put("orderId",orderId);summary.put("productName",context.get("productModel"));
        summary.put("demand",demand);summary.put("onHand",stock.get("finishedGoodsOnHand"));
        summary.put("reserved",stock.get("finishedGoodsReserved"));summary.put("available",available);
        summary.put("stockQty",askQuantity?null:fromStock);summary.put("productionQty",askQuantity?null:qty);
        summary.put("remainingStock",askQuantity?null:available-fromStock);
        summary.put("records",stock.getOrDefault("finishedGoodsRecords",null));
        summary.put("checkedAt",java.time.LocalDateTime.now().toString());
        String message="订单 **"+orderId+"** 需求 **"+demand+" 台**，同产品成品账面可用 **"+available+" 台**。";
        if(askQuantity)return new Choice(0,summary,message+"请选择本次新生产数量，剩余部分由库存覆盖。",
            List.of(new AgentRequiredField("plannedQty","新生产数量（剩余需求使用库存）")),Map.of());
        if("STOCK_ONLY".equals(mode))return new Choice(0,summary,message+" 已选择本订单全部使用库存 **"+demand+" 台**，新生产 **0 台**，预计剩余可用 **"+(available-demand)+" 台**。**这是履约选择，未扣库存、未预留、未发货；实际发运请在现有发货业务中另行办理。**",List.of(),Map.of());
        if(qty==0)return new Choice(0,summary,message+"\n\n库存优先方案为：使用库存 **"+fromStock+" 台**、新生产 **0 台**，预计剩余可用库存 **"+(available-fromStock)+" 台**。你也可以选择部分新生产或全部新生产。**未预留、未扣库存、未发货，也未派工。**",
            List.of(new AgentRequiredField("fulfillment","履约方式")),Map.of("fulfillment",List.of(
                option("STOCK_ONLY","全部用库存满足本订单","按订单需求使用库存，发运另行办理"),
                option("MIXED","部分库存 + 部分新生产","下一步填写新生产数量"),
                option("NEW_PRODUCTION","全部新生产","现有成品库存保留"))));
        return new Choice(qty,summary,message+" 本次拟使用库存 **"+fromStock+" 台**、新生产 **"+qty+" 台**。",List.of(),Map.of());
    }
    private static int integer(Object value) {
        try{return new java.math.BigDecimal(Objects.toString(value,"")).intValueExact();}
        catch(RuntimeException e){throw new BusinessException(400,"数量必须为有效整数");}
    }
    private static Map<String,Object> option(String value,String label,String description){return Map.of("value",value,"label",label,"description",description);}
}
