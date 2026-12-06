package com.upc.computer.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.upc.computer.common.BusinessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** Conservative revision of shared production conditions; no credentials or login metadata. */
@Service
public class CoreReviewVersions {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private static final Map<String,String> TABLES=new TreeMap<>(Map.ofEntries(
        Map.entry("role","role_id"),Map.entry("customer_order","order_id"),Map.entry("customer_order_item","order_item_id"),
        Map.entry("inventory","inventory_id"),Map.entry("bom","bom_id"),Map.entry("process_route","route_id"),
        Map.entry("process_step","step_id"),Map.entry("equipment","equipment_id"),Map.entry("material","material_id"),
        Map.entry("production_plan","plan_id"),Map.entry("production_plan_item","plan_item_id"),
        Map.entry("production_plan_schedule","schedule_id"),Map.entry("dispatch_task","dispatch_id"),Map.entry("work_order","work_order_id")));
    public CoreReviewVersions(JdbcTemplate jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json;}
    @Transactional(readOnly=true)
    public String current(){
        var facts=new TreeMap<String,Object>();
        TABLES.forEach((table,key)->facts.put(table,jdbc.queryForList("SELECT * FROM `"+table+"` ORDER BY "+key).stream().map(row->{
            var normalized=new TreeMap<String,Object>();
            row.forEach((k,v)->{String name=k.toLowerCase(Locale.ROOT);if(!Set.of("created_at","updated_at","last_login_at").contains(name))normalized.put(name,v instanceof java.math.BigDecimal n?n.stripTrailingZeros():v);});return normalized;
        }).toList()));
        facts.put("staff",jdbc.queryForList("SELECT user_id,username,role_id,status,department FROM `user` ORDER BY user_id"));
        try{return "CV1-"+HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(facts)));}
        catch(Exception error){throw new BusinessException(503,"无法核对方案版本，请稍后重新预览");}
    }
    @Transactional(readOnly=true)
    public void requireCurrent(String expected){
        if(expected==null||!expected.matches("CV1-[a-f0-9]{64}")||!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),current().getBytes(StandardCharsets.UTF_8)))
            throw new BusinessException(409,"订单、库存、工艺或资源条件已变化，请重新预览方案后确认");
    }
    public void lockPendingOrders(){jdbc.queryForList("SELECT order_id FROM customer_order WHERE audit_status IN ('APPROVED','PLAN_PENDING') ORDER BY order_id FOR UPDATE");}
    public void lockPlanOrder(String planNo){jdbc.queryForList("SELECT o.order_id FROM customer_order o JOIN production_plan p ON p.source_order_id=o.order_id WHERE p.plan_no=? FOR UPDATE",planNo);}
    public void lockOrders(List<String> orders){
        for(String order:orders.stream().filter(Objects::nonNull).distinct().sorted().toList())
            jdbc.queryForList("SELECT order_id FROM customer_order WHERE order_no=? FOR UPDATE",order);
    }
}
