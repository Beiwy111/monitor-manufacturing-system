package com.upc.computer.assistant.v2.runtime;

import java.util.*;

/** Closed projection catalog for NaturalBusinessReadMapper.SOURCE, not arbitrary database columns. */
public final class BusinessQueryCatalog {
    enum Type { STRING, DECIMAL, INTEGER, DATE, DATETIME, ENUM }
    record Field(String label, Type type, Map<String,String> values) {}
    private record Domain(String label, Map<String,Field> fields) {}
    private static final Map<String,Domain> DOMAINS = build();
    private BusinessQueryCatalog() {}

    /** Only publish domains the current server-derived policy permits. No customer or operator identity. */
    public static Map<String,Object> catalog(AssistantReadPolicy policy) {
        Objects.requireNonNull(policy,"policy");
        Map<String,Object> result=new LinkedHashMap<>();
        DOMAINS.forEach((name,domain)->{
            if (!policy.allows(name)) return;
            Map<String,Object> fields=new LinkedHashMap<>();
            domain.fields.forEach((key,field)->{
                Map<String,Object> description=new LinkedHashMap<>();
                description.put("label",field.label); description.put("type",field.type.name());
                if(!field.values.isEmpty()) description.put("values",field.values);
                fields.put(key,Collections.unmodifiableMap(description));
            });
            result.put(name,Map.of("label",domain.label,"fields",Collections.unmodifiableMap(fields)));
        });
        return Collections.unmodifiableMap(result);
    }
    static Field field(String domain,String name) {
        Domain d=DOMAINS.get(domain);
        if(d==null) throw new IllegalArgumentException("不支持的查询领域："+domain);
        Field field=d.fields.get(name);
        if(field==null) throw new IllegalArgumentException("领域 "+domain+" 不支持字段："+name);
        return field;
    }
    static boolean hasDomain(String domain) {return DOMAINS.containsKey(domain);}
    private static Map<String,Domain> build() {
        Map<String,Domain> domains=new LinkedHashMap<>();
        Map<String,Field> f=base("下单日期（order_date，不是交期或发货日期）",Type.DATE);
        strings(f,"order_no:订单号","customer_name:客户名称");
        add(f,Type.DATE,"required_delivery_date:要求交货日期");
        enums(f,"status","订单审核/流转状态（不是交付风险）","PENDING=待审核,APPROVED=已审核,REJECTED=已作废,CANCELLED=已取消,PLAN_PENDING=待计划,PLANNED=已计划,PRODUCING=生产中,SHIPPED=已发货");
        add(f,Type.DECIMAL,"overdue_days:截至业务当天未完成交付的最大已证实逾期天数；按订单明细及发货证据计算；无已证实逾期且证据不足时为空");
        enums(f,"delivery_risk","截至业务当天按订单明细及发货证据计算，不由审核状态推断","OVERDUE=已逾期且尚未完成交付,CLEAR=未见当前逾期交付风险,UNKNOWN=交付证据不足");
        domain(domains,"ORDER","客户订单",f);

        f=base("库存记录更新时间（updated_at，不是入库时间）",Type.DATETIME); material(f,true);
        strings(f,"warehouse_code:仓库编码","location_code:库位编码","batch_no:批次号");
        add(f,Type.DECIMAL,"quantity_on_hand:在库数量","quantity_reserved:预留数量","quantity_available:可用数量");
        enums(f,"material_type","物料类型","RAW=原材料,SEMI=半成品,FINISHED=成品,PACK=包装材料,SPARE=备件");
        enums(f,"status","库存状态","NORMAL=正常,FROZEN=冻结,INSPECTING=待检,ISOLATED=隔离"); domain(domains,"INVENTORY","库存",f);

        f=base("工单记录更新时间（updated_at，不是计划起止时间）",Type.DATETIME); material(f,false); strings(f,"work_order_no:工单号");
        add(f,Type.DECIMAL,"planned_quantity:计划数量","completed_quantity:完成数量","qualified_quantity:合格数量","unqualified_quantity:不合格数量");
        enums(f,"status","工单状态","DRAFT=草稿,RELEASED=已下达,DISPATCHED=已派工,PRODUCING=生产中,QC_PENDING=待质检,COMPLETED=已完成,CANCELLED=已取消,RUNNING=运行中,PAUSED=已暂停"); domain(domains,"PRODUCTION","生产工单",f);

        f=base("检验时间（inspected_at）",Type.DATETIME); material(f,false); strings(f,"inspection_no:检验单号","batch_no:批次号");
        add(f,Type.DECIMAL,"sample_quantity:抽样数量","qualified_quantity:合格数量","unqualified_quantity:不合格数量");
        add(f,Type.INTEGER,"detail_count_conflict:质检明细冲突标记（0无已知冲突，1有冲突）");
        enums(f,"status","检验结果（inspection_result，区别于检验流程状态）","PENDING=待检,QUALIFIED=合格,UNQUALIFIED=不合格,CONCESSION=让步接收");
        enums(f,"inspection_type","检验类型","INCOMING=来料检验,PROCESS=过程检验,FINAL=最终检验,RECHECK=复检");
        enums(f,"inspection_category","检验分类","SEMI_FINISHED=半成品质检,FINISHED_PRODUCT=成品质检,RAW_MATERIAL=物料来料检");
        enums(f,"inspection_status","检验流程状态","PENDING=待检,PASSED=已通过,FAILED=未通过,RECHECK_REQUIRED=需复检,CLOSED=已关闭"); domain(domains,"QUALITY","质量检验",f);

        f=base("设备记录更新时间（updated_at，不是运行时长）",Type.DATETIME);
        strings(f,"equipment_code:设备编码","equipment_name:设备名称","equipment_type:设备类型","workshop:车间","workstation:工位");
        enums(f,"status","设备状态","IDLE=空闲,RUNNING=运行中,FAULT=故障,MAINTAINING=维护中,SCRAPPED=已报废"); domain(domains,"EQUIPMENT","设备",f);

        f=base("售后工单创建时间（opened_at）",Type.DATETIME); add(f,Type.INTEGER,"order_id:关联订单ID","material_id:物料ID");
        strings(f,"case_no:售后单号","material_name:物料名称","problem_type:问题类型");
        enums(f,"case_level","工单等级","GENERAL=一般,IMPORTANT=重要,URGENT=紧急");
        enums(f,"status","售后工单状态","OPEN=待受理,ACCEPTED=已受理,PENDING_PLAN=待方案,PENDING_APPROVAL=待审批,EXECUTING=执行中,PENDING_RECHECK=待复检,PENDING_CONFIRM=待确认,RESOLVED=已解决,CLOSED=已关闭,PROCESSING=处理中,TRACING=追溯中,CANCELLED=已取消"); domain(domains,"AFTERSALES","售后",f);

        f=base("维护开始时间（start_time）",Type.DATETIME); equipment(f);
        strings(f,"maintenance_no:维护单号","fault_description:故障描述","maintenance_content:维护内容");
        add(f,Type.DATETIME,"start_time:维护开始时间","end_time:维护结束时间"); add(f,Type.DECIMAL,"downtime_minutes:停机分钟数");
        enums(f,"maintenance_type","维护类型","INSPECTION=点检,REPAIR=维修,MAINTENANCE=保养,OVERHAUL=大修");
        enums(f,"status","维护结果","COMPLETED=完成,UNRESOLVED=未解决,TEMPORARY_FIXED=临时修复"); domain(domains,"MAINTENANCE","设备维护",f);

        f=base("报警上报时间（reported_at）",Type.DATETIME); equipment(f); add(f,Type.INTEGER,"work_order_id:关联工单ID");
        strings(f,"alarm_no:报警编号","alarm_description:报警描述"); add(f,Type.DATETIME,"closed_at:报警关闭时间");
        enums(f,"alarm_type","报警类型","EQUIPMENT=设备,QUALITY=质量,MATERIAL=物料,PROCESS=工艺,SAFETY=安全,OTHER=其他");
        enums(f,"alarm_level","报警等级","GENERAL=一般,IMPORTANT=重要,URGENT=紧急");
        enums(f,"status","报警状态","OPEN=待接收,RECEIVED=已接收,PROCESSING=处理中,CLOSED=已关闭,CANCELLED=已取消"); domain(domains,"ALARMS","安灯报警",f);

        f=base("库存流水处理时间（handled_at）",Type.DATETIME); material(f,true);
        strings(f,"transaction_no:流水号","warehouse_code:仓库编码","location_code:库位编码","batch_no:批次号");
        add(f,Type.INTEGER,"inventory_id:库存记录ID","related_purchase_order_id:关联采购单ID","related_work_order_id:关联工单ID"); add(f,Type.DECIMAL,"quantity:发生数量");
        enums(f,"status","库存流水类型（不是库存状态）","PURCHASE_IN=采购入库,MATERIAL_OUT=生产领料,PRODUCT_IN=成品入库,SALE_OUT=销售出库,ADJUST_IN=调整入库,ADJUST_OUT=调整出库,ISOLATE_IN=隔离入库,ISOLATE_OUT=隔离出库"); domain(domains,"STOCK_MOVEMENT","库存流水",f);
        return Collections.unmodifiableMap(domains);
    }
    private static Map<String,Field> base(String eventLabel,Type type) {
        Map<String,Field> fields=new LinkedHashMap<>(); add(fields,Type.INTEGER,"record_id:记录ID");
        fields.put("event_at",new Field(eventLabel,type,Map.of())); strings(fields,"search_text:业务编号及名称搜索文本"); return fields;
    }
    private static void material(Map<String,Field> f,boolean code) {add(f,Type.INTEGER,"material_id:物料ID"); strings(f,"material_name:物料名称","unit:计量单位"); if(code)strings(f,"material_code:物料编码");}
    private static void equipment(Map<String,Field> f) {add(f,Type.INTEGER,"equipment_id:设备ID"); strings(f,"equipment_code:设备编码","equipment_name:设备名称");}
    private static void strings(Map<String,Field> f,String... descriptors) {add(f,Type.STRING,descriptors);}
    private static void add(Map<String,Field> f,Type type,String... descriptors) {for(String descriptor:descriptors) {String[] p=descriptor.split(":",2);f.put(p[0],new Field(p[1],type,Map.of()));}}
    private static void enums(Map<String,Field> f,String name,String label,String descriptors) {
        Map<String,String> values=new LinkedHashMap<>(); for(String descriptor:descriptors.split(",")) {String[] p=descriptor.split("=",2);values.put(p[0],p[1]);}
        f.put(name,new Field(label,Type.ENUM,Collections.unmodifiableMap(values)));
    }
    private static void domain(Map<String,Domain> domains,String name,String label,Map<String,Field> fields) {domains.put(name,new Domain(label,Collections.unmodifiableMap(fields)));}
}
