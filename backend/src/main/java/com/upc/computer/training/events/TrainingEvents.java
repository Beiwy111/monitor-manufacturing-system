package com.upc.computer.training.events;

import org.springframework.transaction.annotation.Transactional;
import java.util.*;

/** Called inside actual workflow transitions, including reviewed assistant actions. */
public class TrainingEvents {
    private final OutboxStore store;
    public TrainingEvents(OutboxStore store){this.store=store;}
    @Transactional public void notice(String type,String aggregate,String role,String username,String title,String content,String path,String kind,Map<String,Object> detail){
        var data=new LinkedHashMap<String,Object>();data.put("title",title);data.put("content",content);data.put("targetPath",path);data.put("kind",kind);data.putAll(detail);
        store.append(BusinessEvent.create(type,aggregate,List.of(new BusinessEvent.Target(role,username==null?"":username)),data));
    }
    @Transactional public void planSubmitted(String planNo){notice("production.plan.submitted",planNo,"MANAGER","","生产计划待派工 "+planNo,"计划员已提交生产计划，请核对资源并派工。","/production/dispatch","plan",Map.of("planNo",planNo));}
}
