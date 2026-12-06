package com.upc.computer.assistant.v2.runtime;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

/** Validated, bounded predicates over freshly authorized rows. Never accepts SQL or model-supplied row scopes. */
public final class BusinessQuerySpec {
    public record OrderBy(String field,String direction) {}
    public record Query(String domain,JsonNode where,List<OrderBy> orderBy,Integer limit) {
        public Query {where=where.deepCopy();orderBy=List.copyOf(orderBy);}
        @Override public JsonNode where() {return where.deepCopy();}
    }
    /** unknown counts rows whose whole predicate is UNKNOWN, not individual missing field occurrences. */
    public record Result(List<Map<String,Object>> rows,long matched,int unknown) {
        public Result {rows=List.copyOf(rows);}
    }
    private enum Truth { TRUE,FALSE,UNKNOWN;
        Truth not() {return this==UNKNOWN?UNKNOWN:this==TRUE?FALSE:TRUE;}
    }
    @FunctionalInterface private interface Predicate {Truth test(Map<String,Object> row);}
    private record Compiled(Query query,Predicate predicate,Set<String> fields) {}
    private static final Set<String> OPS=Set.of("EQ","NE","GT","GTE","LT","LTE","IN","NOT_IN","CONTAINS","BETWEEN","IS_NULL","NOT_NULL");
    private static final Set<String> ORDERED_OPS=Set.of("GT","GTE","LT","LTE","BETWEEN");
    private final JsonNode source;
    private final String mode;
    private final Map<String,Compiled> queries;
    private BusinessQuerySpec(JsonNode source,String mode,Map<String,Compiled> queries) {
        this.source=source.deepCopy();this.mode=mode;this.queries=Collections.unmodifiableMap(queries);
    }
    public static BusinessQuerySpec parse(JsonNode node) {
        keys(node,Set.of("version","mode","queries","unresolved"));
        if(node.toString().length()>16000)throw invalid("查询条件总长度不能超过 16000 字符，请缩小查询范围");
        JsonNode version=required(node,"version");
        if(!version.isIntegralNumber()||!version.canConvertToInt()||version.intValue()!=1)throw invalid("仅支持查询版本 1");
        String mode=text(required(node,"mode"));
        if(!Set.of("NEW","REFINE","REPLACE").contains(mode))throw invalid("不支持的查询模式："+mode);
        JsonNode unresolved=required(node,"unresolved");
        array(unresolved,0,16,"未明确条件"); List<String> clarification=new ArrayList<>();
        for(JsonNode value:unresolved)clarification.add(text(value));
        if(!clarification.isEmpty())throw invalid("请明确以下查询条件："+String.join("、",clarification));
        JsonNode list=required(node,"queries"); array(list,1,9,"查询领域");
        Map<String,Compiled> queries=new LinkedHashMap<>();
        for(JsonNode item:list) {
            keys(item,Set.of("domain","where","orderBy","limit"));
            String domain=text(required(item,"domain"));
            if(!BusinessQueryCatalog.hasDomain(domain))throw invalid("不支持的查询领域："+domain);
            if(queries.containsKey(domain))throw invalid("同一领域不能重复查询："+domain);
            JsonNode where=required(item,"where"); Set<String> fields=new LinkedHashSet<>();
            Predicate predicate=where.isNull()?row->Truth.TRUE:compile(domain,where,1,new int[]{0},fields);
            JsonNode ordering=required(item,"orderBy");array(ordering,0,3,"排序字段");
            List<OrderBy> orderBy=new ArrayList<>();Set<String> sorted=new HashSet<>();
            for(JsonNode order:ordering) {
                keys(order,Set.of("field","direction"));
                String field=text(required(order,"field")); BusinessQueryCatalog.field(domain,field);
                if(!sorted.add(field))throw invalid("排序字段不能重复："+field);
                String direction=text(required(order,"direction"));
                if(!Set.of("ASC","DESC").contains(direction))throw invalid("排序方向必须为 ASC 或 DESC");
                fields.add(field);orderBy.add(new OrderBy(field,direction));
            }
            JsonNode max=required(item,"limit"); Integer limit=null;
            if(!max.isNull()) {
                if(!max.isIntegralNumber()||!max.canConvertToInt()||max.intValue()<1||max.intValue()>500)throw invalid("返回条数必须为 1 到 500，或为空");
                limit=max.intValue();
            }
            queries.put(domain,new Compiled(new Query(domain,where,orderBy,limit),predicate,Set.copyOf(fields)));
        }
        return new BusinessQuerySpec(node,mode,queries);
    }
    public String mode() {return mode;}
    public List<String> domains() {return List.copyOf(queries.keySet());}
    public JsonNode json() {return source.deepCopy();}
    public Query query(String domain) {return compiled(domain).query;}
    public boolean usesField(String domain,String field) {return compiled(domain).fields.contains(field);}
    public Result apply(String domain,List<Map<String,Object>> rows) {
        Compiled compiled=compiled(domain); List<Map<String,Object>> matches=new ArrayList<>();int unknown=0;
        for(Map<String,Object> row:rows) {
            Truth truth=compiled.predicate.test(row);
            if(truth==Truth.TRUE)matches.add(row);else if(truth==Truth.UNKNOWN)unknown++;
        }
        List<OrderBy> ordering=new ArrayList<>(compiled.query.orderBy);
        if(ordering.stream().noneMatch(o->o.field.equals("record_id")))ordering.add(new OrderBy("record_id","ASC"));
        matches.sort((left,right)->{
            for(OrderBy order:ordering) {
                var field=BusinessQueryCatalog.field(domain,order.field);
                Object a=rowValue(field,left.get(order.field)),b=rowValue(field,right.get(order.field));
                // Null/invalid values sort last for both directions; identical IDs retain input order.
                int comparison=a==null?(b==null?0:1):b==null?-1:compare(a,b)*(order.direction.equals("DESC")?-1:1);
                if(comparison!=0)return comparison;
            }
            return 0;
        });
        long matched=matches.size(); Integer limit=compiled.query.limit;
        if(limit!=null&&matches.size()>limit)matches=new ArrayList<>(matches.subList(0,limit));
        return new Result(matches,matched,unknown);
    }
    /** Human-readable applied conditions, preserving Boolean grouping and literal business values. */
    public String describe(String domain) {
        Query query=query(domain); String result=query.where.isNull()?"全部已授权记录":describeWhere(domain,query.where);
        if(!query.orderBy.isEmpty())result+="；排序："+String.join("、",query.orderBy.stream().map(o->summaryLabel(BusinessQueryCatalog.field(domain,o.field))+" "+(o.direction.equals("ASC")?"升序":"降序")).toList());
        if(query.limit!=null)result+="；最多返回 "+query.limit+" 条";
        return result;
    }
    private Compiled compiled(String domain) {
        Compiled result=queries.get(domain);if(result==null)throw invalid("本次查询不包含领域："+domain);return result;
    }
    private static Predicate compile(String domain,JsonNode node,int depth,int[] leaves,Set<String> fields) {
        if(depth>5)throw invalid("查询条件嵌套不能超过 5 层");
        if(!node.isObject())throw invalid("查询条件必须是条件对象，不能省略子条件");
        for(String connective:List.of("and","or","not"))if(node.has(connective)) {
            keys(node,Set.of(connective)); JsonNode children=node.get(connective);
            if(connective.equals("not")) {Predicate child=compile(domain,children,depth+1,leaves,fields);return row->child.test(row).not();}
            array(children,1,32,"逻辑子条件");List<Predicate> predicates=new ArrayList<>();
            for(JsonNode child:children)predicates.add(compile(domain,child,depth+1,leaves,fields));
            boolean and=connective.equals("and");
            return row->{
                boolean unknown=false;
                for(Predicate predicate:predicates) {
                    Truth truth=predicate.test(row);
                    if(and&&truth==Truth.FALSE)return Truth.FALSE;
                    if(!and&&truth==Truth.TRUE)return Truth.TRUE;
                    unknown|=truth==Truth.UNKNOWN;
                }
                return unknown?Truth.UNKNOWN:and?Truth.TRUE:Truth.FALSE;
            };
        }
        keys(node,Set.of("field","op","value"));
        if(++leaves[0]>32)throw invalid("每个领域最多支持 32 个筛选条件");
        String name=text(required(node,"field")),op=text(required(node,"op"));
        var field=BusinessQueryCatalog.field(domain,name);fields.add(name);
        if(!OPS.contains(op))throw invalid("不支持的比较操作："+op);
        if(op.equals("CONTAINS")&&field.type()!=BusinessQueryCatalog.Type.STRING)throw invalid("包含匹配只适用于文本字段："+name);
        if(ORDERED_OPS.contains(op)&&Set.of(BusinessQueryCatalog.Type.STRING,BusinessQueryCatalog.Type.ENUM).contains(field.type()))throw invalid("大小或范围比较只适用于数值和日期字段："+name);
        JsonNode value=required(node,"value");List<Object> operands=new ArrayList<>();
        if(op.equals("IS_NULL")||op.equals("NOT_NULL")) {
            if(!value.isNull())throw invalid("空值判断的 value 必须为空");
        } else if(op.equals("IN")||op.equals("NOT_IN")||op.equals("BETWEEN")) {
            array(value,op.equals("BETWEEN")?2:1,op.equals("BETWEEN")?2:16,"比较值");
            for(JsonNode element:value)operands.add(operand(field,element));
            if(op.equals("BETWEEN")&&compare(operands.get(0),operands.get(1))>0)throw invalid("范围下限不能大于上限："+name);
        } else operands.add(operand(field,value));
        return row->{
            Object raw=row.get(name),actual=rowValue(field,raw);
            if(raw==null) return op.equals("IS_NULL")?Truth.TRUE:op.equals("NOT_NULL")?Truth.FALSE:Truth.UNKNOWN;
            if(actual==null)return Truth.UNKNOWN;
            if(op.equals("IS_NULL"))return Truth.FALSE;
            if(op.equals("NOT_NULL"))return Truth.TRUE;
            boolean matched=switch(op) {
                case "EQ" -> compare(actual,operands.get(0))==0;
                case "NE" -> compare(actual,operands.get(0))!=0;
                case "GT" -> compare(actual,operands.get(0))>0;
                case "GTE" -> compare(actual,operands.get(0))>=0;
                case "LT" -> compare(actual,operands.get(0))<0;
                case "LTE" -> compare(actual,operands.get(0))<=0;
                case "IN" -> operands.stream().anyMatch(v->compare(actual,v)==0);
                case "NOT_IN" -> operands.stream().noneMatch(v->compare(actual,v)==0);
                case "CONTAINS" -> ((String)actual).contains((String)operands.get(0));
                case "BETWEEN" -> compare(actual,operands.get(0))>=0&&compare(actual,operands.get(1))<=0;
                default -> throw new IllegalStateException(op);
            };
            return matched?Truth.TRUE:Truth.FALSE;
        };
    }
    private static Object operand(BusinessQueryCatalog.Field field,JsonNode value) {
        boolean number=field.type()==BusinessQueryCatalog.Type.DECIMAL||field.type()==BusinessQueryCatalog.Type.INTEGER;
        if(number?!value.isNumber():!value.isTextual())throw invalid("字段“"+field.label()+"”的比较值类型不正确");
        Object raw=number?value.decimalValue():text(value);
        Object converted=rowValue(field,raw);
        if(converted==null)throw invalid("字段“"+field.label()+"”的比较值不合法："+value);
        return converted;
    }
    /** JDBC/local timestamps have no offset: compare business wall-clock time, never the host default timezone. */
    private static Object rowValue(BusinessQueryCatalog.Field field,Object raw) {
        if(raw==null)return null;
        try {
            return switch(field.type()) {
                case STRING -> raw instanceof String s?s:null;
                case ENUM -> raw instanceof String s&&field.values().containsKey(s)?s:null;
                case DECIMAL,INTEGER -> {
                    if(!(raw instanceof Number)&&!(raw instanceof String))yield null;
                    String value=raw.toString();if(value.length()>128)yield null;
                    BigDecimal decimal=new BigDecimal(value);
                    if(decimal.precision()>38||decimal.scale()>18||decimal.scale() < -18)yield null;
                    if(field.type()==BusinessQueryCatalog.Type.INTEGER&&decimal.stripTrailingZeros().scale()>0)yield null;
                    yield decimal;
                }
                case DATE -> {
                    if(raw instanceof java.sql.Date d)yield d.toLocalDate();
                    if(raw instanceof LocalDate d)yield d;
                    if(!(raw instanceof String s)||s.length()!=10)yield null;
                    yield LocalDate.parse(s);
                }
                case DATETIME -> {
                    if(raw instanceof java.sql.Timestamp t)yield t.toLocalDateTime();
                    if(raw instanceof LocalDateTime t)yield t;
                    if(raw instanceof java.sql.Date d)yield d.toLocalDate().atStartOfDay();
                    if(raw instanceof LocalDate d)yield d.atStartOfDay();
                    if(!(raw instanceof String s)||s.length()>40)yield null;
                    yield s.length()==10?LocalDate.parse(s).atStartOfDay():LocalDateTime.parse(s.replace(' ','T'));
                }
            };
        } catch(IllegalArgumentException|java.time.DateTimeException exception) {return null;}
    }
    @SuppressWarnings({"rawtypes","unchecked"}) private static int compare(Object a,Object b) {return ((Comparable)a).compareTo(b);}
    private static String describeWhere(String domain,JsonNode node) {
        for(String connective:List.of("and","or","not"))if(node.has(connective)) {
            if(connective.equals("not"))return "非（"+describeWhere(domain,node.get(connective))+"）";
            List<String> descriptions=new ArrayList<>();for(JsonNode child:node.get(connective))descriptions.add(describeWhere(domain,child));
            return "（"+String.join(connective.equals("and")?" 且 ":" 或 ",descriptions)+"）";
        }
        var field=BusinessQueryCatalog.field(domain,node.get("field").textValue());
        String op=node.get("op").textValue();
        String label=switch(op) {case "EQ"->"等于";case "NE"->"不等于";case "GT"->"大于";case "GTE"->"大于等于";case "LT"->"小于";case "LTE"->"小于等于";case "IN"->"属于";case "NOT_IN"->"不属于";case "CONTAINS"->"包含";case "BETWEEN"->"介于（含边界）";case "IS_NULL"->"为空";case "NOT_NULL"->"非空";default->throw new IllegalStateException(op);};
        JsonNode value=node.get("value");List<String> values=new ArrayList<>();
        if(value.isArray())for(JsonNode v:value)values.add(display(field,v)); else if(!value.isNull())values.add(display(field,value));
        return summaryLabel(field)+" "+label+(values.isEmpty()?"":" "+String.join(op.equals("BETWEEN")?" 至 ":"、",values));
    }
    private static String summaryLabel(BusinessQueryCatalog.Field field) {
        String label=field.label();int end=label.length();
        for(char separator:new char[]{'（','；'}) {int index=label.indexOf(separator);if(index>=0)end=Math.min(end,index);}
        return label.substring(0,end).trim();
    }
    private static String display(BusinessQueryCatalog.Field field,JsonNode value) {return value.isTextual()?field.values().getOrDefault(value.textValue(),"“"+value.textValue()+"”"):value.toString();}
    private static void keys(JsonNode node,Set<String> allowed) {
        if(node==null||!node.isObject())throw invalid("查询结构必须为对象");
        node.fieldNames().forEachRemaining(key->{if(!allowed.contains(key))throw invalid("不支持的查询属性："+key);});
    }
    private static JsonNode required(JsonNode node,String key) {JsonNode value=node.get(key);if(value==null)throw invalid("缺少查询属性："+key);return value;}
    private static String text(JsonNode node) {if(!node.isTextual()||node.textValue().isBlank()||node.textValue().length()>256)throw invalid("查询文本必须为 1 到 256 字符的非空字符串");return node.textValue();}
    private static void array(JsonNode node,int min,int max,String label) {if(!node.isArray()||node.size()<min||node.size()>max)throw invalid(label+"必须包含 "+min+" 到 "+max+" 项");}
    private static IllegalArgumentException invalid(String message) {return new IllegalArgumentException(message);}
}
