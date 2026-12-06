package com.upc.computer.assistant.v2.runtime;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/** Typed predicates run only on registered, freshly authorized read models. No SQL is accepted. */
final class GeneralBusinessQuery {
    private GeneralBusinessQuery() {}

    /** Keep the full predicate recipe visible to later replacement/replay turns. Flatten AND chains. */
    static BusinessQuerySpec inherit(BusinessQuerySpec spec,Map<String,Object> previous) {
        if(!spec.mode().equals("REFINE")||previous==null||!(previous.get("plan") instanceof Map<?,?> plan)||plan.get("querySpec")==null)return spec;
        var json=new com.fasterxml.jackson.databind.ObjectMapper();
        var before=BusinessQuerySpec.parse(json.valueToTree(plan.get("querySpec")));
        var merged=spec.json();
        for(var current:merged.path("queries")) {
            String domain=current.path("domain").asText();if(!before.domains().contains(domain))continue;
            var terms=new LinkedHashSet<com.fasterxml.jackson.databind.JsonNode>();
            for(var where:List.of(before.query(domain).where(),current.path("where"))) {
                if(where.isNull())continue;
                if(where.has("and"))where.get("and").forEach(terms::add);else terms.add(where);
            }
            var node=(com.fasterxml.jackson.databind.node.ObjectNode)current;
            if(terms.size()==1)node.set("where",terms.iterator().next());
            else if(!terms.isEmpty())node.set("where",json.createObjectNode().set("and",json.valueToTree(terms)));
        }
        return BusinessQuerySpec.parse(merged);
    }

    static Map<String,Object> selections(Map<String,Object> facts) {
        var result=new LinkedHashMap<String,Object>();
        for(var entry:facts.entrySet()) {
            if(!(entry.getValue() instanceof Map<?,?> f)||!(f.get("overview") instanceof Map<?,?> overview)
                    ||!(overview.get("domain") instanceof String domain)||!(overview.get("rows") instanceof List<?> rows))continue;
            boolean complete=overview.get("totalRecords") instanceof Number &&
                (Boolean.FALSE.equals(overview.get("truncated"))||overview.containsKey("appliedQuery")&&Boolean.TRUE.equals(overview.get("sourceComplete")));
            var ids=new LinkedHashSet<Long>();
            if(rows.size()>500)complete=false;
            else for(Object item:rows) {
                try {long id=Long.parseLong(String.valueOf(((Map<?,?>)item).get("record_id")));if(id<=0||!ids.add(id))complete=false;}
                catch(RuntimeException bad){complete=false;}
            }
            result.put(domain,Map.of("ids",complete?List.copyOf(ids):List.of(),"complete",complete));
        }
        return result;
    }

    static Map<String,List<Long>> bind(BusinessQuerySpec spec,Map<String,Object> previous) {
        if(spec.mode().equals("NEW"))return Map.of();
        if(previous==null||!(previous.get("scope") instanceof Map<?,?> scope)||!Boolean.TRUE.equals(scope.get("confirmed")))
            throw new IllegalArgumentException("请先查询一组记录，再在该范围内追问或修改条件。");
        if(!(previous.get("querySelections") instanceof Map<?,?> selections))
            throw new IllegalArgumentException("上一轮没有可核验的查询集合，请重新说明查询对象和条件。");
        if(spec.mode().equals("REPLACE")&&!Boolean.TRUE.equals(scope.get("queryReplaceable")))
            throw new IllegalArgumentException("上一轮沿用了旧查询的记录集合，无法完整还原其全部筛选条件。请重新提供要保留的条件后发起新查询，避免扩大范围。");
        var result=new LinkedHashMap<String,List<Long>>();
        for(String domain:spec.domains()) {
            if(!(selections.get(domain) instanceof Map<?,?> selection))
                throw new IllegalArgumentException("上一轮没有该业务领域的结果。切换领域时请发起新查询。");
            if(spec.mode().equals("REPLACE"))continue;
            if(!Boolean.TRUE.equals(selection.get("complete"))||!(selection.get("ids") instanceof List<?> ids)||ids.size()>500)
                throw new IllegalArgumentException("上一轮结果范围过大或不完整，请先缩小范围，再继续筛选。");
            result.put(domain,ids.stream().map(id->Long.valueOf(id.toString())).toList());
        }
        return Map.copyOf(result);
    }

    static Map<String,Object> read(NaturalLanguageRuntime.Data data,BusinessQuerySpec spec,Map<String,List<Long>> bindings,
                                    String domain,LocalDate referenceDay) {
        data.policy().require(domain);
        BusinessToolRegistry.Result raw;
        if(spec.mode().equals("REFINE")) {
            List<Long> ids=Objects.requireNonNull(bindings.get(domain));
            var rows=new ArrayList<Map<String,Object>>();
            for(int start=0;start<ids.size();start+=100)
                rows.addAll(data.overview().selectedRows(domain,ids.subList(start,Math.min(start+100,ids.size())),data.policy().customer(),data.policy().operator(),Map.of(),null,null,null));
            // Do not trust an accidental mapper widening of the server-bound ID set.
            var selected=rows.stream().filter(row->ids.contains(Long.valueOf(row.get("record_id").toString()))).toList();
            raw=new BusinessToolRegistry.Result(selected.size(),selected);
        } else raw=BusinessToolRegistry.execute(data.overview(),new BusinessToolRegistry.Request(domain,null,null,null,null),data.policy());
        var candidates=raw.rows();
        boolean derived=domain.equals("ORDER")&&(spec.usesField(domain,"overdue_days")||spec.usesField(domain,"delivery_risk"));
        List<Map<String,Object>> risks=List.of();
        if(derived) {
            var lines=new ArrayList<Map<String,Object>>();var deliveries=new ArrayList<Map<String,Object>>();
            for(int start=0;start<candidates.size();start+=100) {
                var ids=candidates.subList(start,Math.min(start+100,candidates.size())).stream().map(row->Long.valueOf(row.get("record_id").toString())).toList();
                lines.addAll(data.overview().riskLines(ids,data.policy().customer()));deliveries.addAll(data.overview().riskDeliveries(ids,data.policy().customer()));
            }
            risks=CrossOrderRiskAnalysis.summarize(candidates,lines,deliveries,referenceDay);
            candidates=enrichOrders(candidates,risks);
        }
        var matched=spec.apply(domain,candidates);boolean sourceComplete=raw.total()==raw.rows().size();
        var rows=matched.rows().stream().map(row->{var out=new LinkedHashMap<String,Object>();row.forEach((key,value)->{if(!key.equals("search_text"))out.put(key,value==null?null:String.valueOf(value));});return out;}).toList();
        var overview=new LinkedHashMap<String,Object>();
        overview.put("domain",domain);overview.put("rows",rows);overview.put("totalRecords",sourceComplete?matched.matched():null);
        overview.put("returnedRecords",rows.size());overview.put("truncated",!sourceComplete||matched.matched()>rows.size());
        overview.put("sourceComplete",sourceComplete);overview.put("limit",spec.query(domain).limit());overview.put("period","CURRENT");
        overview.put("dateField",dateField(domain));overview.put("timeZone","Asia/Shanghai");overview.put("startInclusive",null);overview.put("endExclusive",null);
        overview.put("keyword",null);overview.put("selectors",Map.of());overview.put("filter","STRUCTURED");
        overview.put("countBasis",spec.mode().equals("REFINE")?"CURRENT_ROWS_OF_PREVIOUSLY_DISPLAYED_RECORDS":"MATCHING_DATABASE_RECORDS");
        overview.put("quantityBasis","PER_RECORD_PER_MATERIAL_UNIT; NO_CROSS_MATERIAL_TOTAL; CURRENT_RECORDS_NOT_HISTORICAL_SNAPSHOTS");
        overview.put("appliedQuery",spec.json());overview.put("querySummary",spec.describe(domain));overview.put("queryMode",spec.mode());
        overview.put("unknownPredicateRecords",matched.unknown());
        String scope=spec.mode().equals("REFINE")?"上一轮已展示的记录范围内":spec.mode().equals("REPLACE")?"按修改后的完整条件重新查询":"当前授权范围内";
        String conclusion=scope+"，"+(sourceComplete?"符合条件 "+matched.matched()+" 条":"读取范围尚不完整，无法确定全部匹配数量")+"，本次返回 "+rows.size()+" 条。";
        if(matched.unknown()>0)conclusion+="另有 "+matched.unknown()+" 条记录因字段缺失或无效无法判定是否符合条件，未计入匹配。";
        var facts=new LinkedHashMap<String,Object>();facts.put("overview",overview);facts.put("queryConclusion",conclusion);
        if(derived) {
            var ids=rows.stream().map(row->String.valueOf(row.get("record_id"))).collect(java.util.stream.Collectors.toSet());
            facts.put("crossOrderRisk",risks.stream().filter(row->ids.contains(String.valueOf(row.get("order_id")))).toList());
            facts.put("riskBasis","截至 "+referenceDay+"（上海时区）；按订单行交期与已记录有效发货核对。overdue_days 为已证实逾期行的最大天数，缺少归属或数量时保持未知。");
        }
        return facts;
    }

    private static String dateField(String domain){return switch(domain){case "ORDER"->"order_date";case "QUALITY"->"inspected_at";case "AFTERSALES"->"opened_at";case "MAINTENANCE"->"start_time";case "ALARMS"->"reported_at";case "STOCK_MOVEMENT"->"handled_at";default->"updated_at";};}
    private static List<Map<String,Object>> enrichOrders(List<Map<String,Object>> orders,List<Map<String,Object>> risks) {
        return orders.stream().map(order->{
            var own=risks.stream().filter(row->String.valueOf(order.get("record_id")).equals(String.valueOf(row.get("order_id")))).toList();
            var overdue=own.stream().filter(row->"OVERDUE".equals(row.get("risk_status"))).toList();
            boolean unknown=own.isEmpty()||own.stream().anyMatch(row->"UNKNOWN".equals(row.get("risk_status")));
            var out=new LinkedHashMap<>(order);out.put("delivery_risk",!overdue.isEmpty()?"OVERDUE":unknown?"UNKNOWN":"CLEAR");
            out.put("overdue_days",!overdue.isEmpty()?overdue.stream().map(row->new BigDecimal(row.get("overdue_days").toString())).max(BigDecimal::compareTo).orElseThrow():unknown?null:BigDecimal.ZERO);
            return (Map<String,Object>)out;
        }).toList();
    }
}
