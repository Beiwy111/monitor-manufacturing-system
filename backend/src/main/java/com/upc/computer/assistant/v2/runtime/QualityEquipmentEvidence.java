package com.upc.computer.assistant.v2.runtime;

import java.math.BigDecimal;
import java.util.*;

/** Only follows the already authorized exact inspection. Never falls back to an equipment overview. */
public final class QualityEquipmentEvidence {
    private QualityEquipmentEvidence(){}
    static final class Unavailable extends IllegalStateException {
        Unavailable(){super("Inspection equipment relation unavailable");}
    }
    public static boolean hasAnomaly(Map<String,Object> trace){
        for(var row:rows(trace.get("inspection"))) {
            try{if(new BigDecimal(String.valueOf(row.getOrDefault("unqualified_quantity",0))).signum()>0)return true;}catch(NumberFormatException ignored){}
            if(Set.of("UNQUALIFIED","FAILED").contains(String.valueOf(row.get("inspection_result"))))return true;
        }
        return !rows(trace.get("defects")).isEmpty()||rows(trace.get("items")).stream().anyMatch(r->"FAILED".equals(r.get("result")));
    }
    public static boolean eligible(Map<String,Object> trace){return rows(trace.get("inspection")).size()==1&&hasAnomaly(trace)&&!rows(trace.get("equipmentRows")).isEmpty();}
    public static void requireAccess(AssistantReadPolicy policy){
        policy.require("QUALITY");policy.require("PRODUCTION");policy.require("EQUIPMENT");
        if(policy.customer()!=null||policy.operator()!=null)throw new IllegalArgumentException("Unrelated scope");
    }
    public static Map<String,Object> read(NaturalLanguageRuntime.Data data,String inspectionNo){
        requireAccess(data.policy());
        var trace=InspectionTrace.read(data,inspectionNo,(tool,read)->read.get());
        if(rows(trace.get("inspection")).size()!=1||rows(trace.get("equipmentRows")).isEmpty())throw new Unavailable();
        return project(trace);
    }
    public static Map<String,Object> project(Map<String,Object> trace){
        var out=new LinkedHashMap<String,Object>();
        var fields=Map.of("inspection",Set.of("inspection_id","inspection_no","inspected_at","work_report_id","work_order_id","batch_no"),
            "equipmentRows",Set.of("equipment_id","equipment_code","equipment_name","status","link_basis","report_no","dispatch_no","step_name"),
            "alarmRows",Set.of("alarm_id","alarm_no","equipment_id","alarm_type","alarm_level","alarm_status","reported_at","work_order_id","dispatch_id"),
            "reportRows",Set.of("report_id","report_no","work_order_id","step_id","step_name","equipment_id","dispatch_id","report_status","report_date","link_basis"),
            "dispatchRows",Set.of("dispatch_id","dispatch_no","work_order_id","step_id","step_name","equipment_id","status"));
        for(var entry:fields.entrySet())if(trace.containsKey(entry.getKey())){
            var list=rows(trace.get(entry.getKey()));if(list.size()>500)throw new IllegalStateException("Equipment evidence exceeds bounded scope");
            out.put(entry.getKey(),list.stream().map(row->{var item=new LinkedHashMap<String,Object>();for(String field:entry.getValue())if(row.containsKey(field))item.put(field,row.get(field));return item;}).toList());
        }
        var missing=new ArrayList<String>(List.of("同工单设备和派工仅为背景关联，需核对逐件生产对应；报警范围为关联工单检验时刻以前的记录，不等于已确认发生在本产品生产时段。","当前设备状态不能替代历史生产状态；未查询维修记录时不能推断无维修。"));
        if(!trace.containsKey("alarmRows"))missing.add("当前权限未读取报警记录，不代表没有报警。");
        if(!trace.containsKey("dispatchRows"))missing.add("当前权限未读取派工记录，不代表没有派工。");
        out.put("missing",missing);
        out.put("authority","BUSINESS_EVIDENCE_SNAPSHOT");return out;
    }
    @SuppressWarnings("unchecked") private static List<Map<String,Object>> rows(Object value){return value instanceof List<?> list?(List<Map<String,Object>>)list:List.of();}
}
