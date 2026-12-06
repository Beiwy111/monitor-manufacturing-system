package com.upc.computer.assistant.v2.runtime;

import java.util.*;
import java.util.regex.Pattern;

/** A derived condition over verified order-line fulfillment, independent of stored audit status. */
record OrderDeliveryCondition(int minimumDays, int maximumDays, boolean ascending) {
    private static final Pattern TERMS=Pattern.compile("逾期|超期|过了交期|超过交期|已过交期|交期已过|超过交付日期|到期(?:仍|还)?未(?:交付|交货|发货)");
    private static final Pattern NEGATED=Pattern.compile("(?:未|非|不|没有|不是|不属于|排除|不要|不含|除了|不看|不包括|剔除)\\s*(?:所有|全部|已经|已)?\\s*(?:"+TERMS.pattern()+")");
    private static final Pattern DAYS=Pattern.compile("(?:逾期|超期)(?:天数)?\\s*(大于等于|小于等于|不少于|不低于|不超过|超过|大于|至少|最多|小于|少于|不到|等于|为|>=|<=|>|<)?\\s*(\\d{1,4})(?:\\s*(?:到|至|[-~])\\s*(\\d{1,4}))?\\s*天\\s*(以上|以内|以下)?");
    private static final Pattern SORT=Pattern.compile("按(?:逾期|超期)天数(?:从大到小|从小到大|倒序|降序|升序)?(?:排序)?");
    static boolean requested(String query) {return TERMS.matcher(query).find();}
    static OrderDeliveryCondition parse(String query) {
        if(!requested(query))return null;
        if(NEGATED.matcher(query.replace("有没有","是否有")).find())
            throw new IllegalArgumentException("请区分已逾期与未逾期订单");
        if(Pattern.compile("或|任一").matcher(query).find())
            throw new IllegalArgumentException("逾期与其他条件当前按同时满足筛选，请将多个可选条件分别查询。");
        if(Pattern.compile("曾经|历史逾期|历史超期|(?:截至|截止)(?:昨天|前天|[0-9])").matcher(query).find())
            throw new IllegalArgumentException("当前逾期按现有发货记录核对；历史时点的欠交需要该时点记录，请明确是查当前逾期还是历史履约。");
        if(Pattern.compile("本月|上月|上个月|本周|上周|昨天|前天|最近|近[0-9]|[0-9]{4}[-年/]|[0-9]{1,2}月").matcher(query).find()
            &&!Pattern.compile("下单|创建|订单日期|下单日期").matcher(query).find())
            throw new IllegalArgumentException("请明确日期条件指下单日期还是要求交付日期；也可以直接查询截至今天的全部逾期订单。");
        int minimum=1,maximum=Integer.MAX_VALUE;
        var match=DAYS.matcher(query);
        while(match.find()) {
            int days=Integer.parseInt(match.group(2));
            if(match.group(3)!=null) {
                if(match.group(1)!=null||match.group(4)!=null)throw new IllegalArgumentException("请使用明确的逾期天数区间");
                minimum=Math.max(minimum,days);maximum=Math.min(maximum,Integer.parseInt(match.group(3)));continue;
            }
            if(match.group(1)!=null&&match.group(4)!=null)throw new IllegalArgumentException("请使用一个明确的逾期天数比较条件");
            String operator=match.group(4)!=null?(match.group(4).equals("以上")?">=":"<="):Objects.toString(match.group(1),"等于");
            switch(operator) {
                case "超过","大于",">" -> minimum=Math.max(minimum,days+1);
                case "至少","不少于","不低于","大于等于",">=" -> minimum=Math.max(minimum,days);
                case "最多","不超过","小于等于","<=" -> maximum=Math.min(maximum,days);
                case "小于","少于","不到","<" -> maximum=Math.min(maximum,days-1);
                default -> {minimum=Math.max(minimum,days);maximum=Math.min(maximum,days);}
            }
        }
        String remaining=DAYS.matcher(query).replaceAll(" ").replaceAll("(?:最近|近|过去)\\s*\\d+\\s*天","");
        if(Pattern.compile("(?:[0-9一二三四五六七八九十两]+|半)\\s*(?:天|周)|以上|以下|以内").matcher(remaining).find())
            throw new IllegalArgumentException("请使用明确的逾期天数条件，例如超过7天、7天以上或3到7天。");
        if(maximum<minimum)throw new IllegalArgumentException("逾期天数条件相互矛盾");
        return new OrderDeliveryCondition(minimum,maximum,query.contains("升序")||query.contains("从小到大"));
    }
    static String removeCondition(String text) {
        return TERMS.matcher(DAYS.matcher(SORT.matcher(text).replaceAll(" ")).replaceAll(" ")).replaceAll(" ");
    }
    static boolean filterKeyword(String keyword) {
        return keyword!=null&&requested(keyword)&&removeCondition(keyword).replaceAll("订单|的|查询|查|列出|哪些|还没交完|未交付|未交货|未发货","").isBlank();
    }
    static String dateScopeText(String text) {
        return Pattern.compile("下单|创建|订单日期|下单日期").matcher(text).find()?text:
            text.replaceAll("(?:截至|截止)?(?:今天|今日)"," ");
    }
    List<Map<String,Object>> apply(List<Map<String,Object>> rows) {
        var comparator=Comparator.<Map<String,Object>>comparingLong(row->((Number)row.get("overdue_days")).longValue());
        if(!ascending)comparator=comparator.reversed();
        return rows.stream().filter(row->"OVERDUE".equals(row.get("risk_status"))&&row.get("overdue_days") instanceof Number n
            &&n.longValue()>=minimumDays&&n.longValue()<=maximumDays).sorted(comparator).toList();
    }
}
