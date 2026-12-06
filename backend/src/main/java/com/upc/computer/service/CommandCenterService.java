package com.upc.computer.service;

import com.upc.computer.mapper.CommandCenterMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

@Service
public class CommandCenterService {
    private final CommandCenterMapper mapper;
    private final BusinessGeography geography;
    private final MesPlannerAgentService production;
    @Value("${mes.command-center.origin.name:}") private String originName;
    @Value("${mes.command-center.origin.longitude:0}") private double originLongitude;
    @Value("${mes.command-center.origin.latitude:0}") private double originLatitude;
    private static final Set<String> EXCLUDED = Set.of("REJECTED","CANCELLED","CANCELED","CANCEL");

    public CommandCenterService(CommandCenterMapper mapper, BusinessGeography geography, MesPlannerAgentService production) {
        this.mapper=mapper; this.geography=geography; this.production=production;
    }

    @Transactional(readOnly=true)
    public Map<String,Object> snapshot() {
        var data=aggregate(mapper.orders(),mapper.customers(),mapper.deliveries(),LocalDate.now(ZoneId.of("Asia/Shanghai")));
        // The old dashboard snapshot can seed demo metrics. This overview path only reads business data.
        data.put("production",Map.of("productionOverview",production.buildReadOnlyProductionOverview()));
        data.put("refreshTime",OffsetDateTime.now(ZoneId.of("Asia/Shanghai")).toString());
        if(originName!=null && !originName.isBlank() && originLongitude>=73 && originLongitude<=136 && originLatitude>=3 && originLatitude<=54)
            data.put("origin",Map.of("name",originName,"longitude",originLongitude,"latitude",originLatitude));
        return data;
    }

    /** Pure aggregation shared by runtime and boundary tests; never writes business records. */
    public Map<String,Object> aggregate(List<Map<String,Object>> orders, List<Map<String,Object>> profiles,
                                        List<Map<String,Object>> deliveries, LocalDate today) {
        Map<String,Set<String>> profileRegions=new HashMap<>();
        Map<String,BusinessGeography.Region> regions=new HashMap<>();
        Set<String> customers=new HashSet<>();
        Map<String,Set<String>> cityCustomers=new HashMap<>();
        for(var p:profiles) {
            String name=str(p.get("customerName")); if(name.isEmpty()) continue;
            customers.add(name);
            var r=geography.resolve(str(p.get("address")));
            profileRegions.computeIfAbsent(name,k->new HashSet<>()).add(r==null?"":r.code());
            if(r!=null) regions.put(r.code(),r);
        }
        // Resolve at enterprise level before putting any customer on the map.
        profileRegions.forEach((name,codes)->{
            if(codes.size()==1 && !codes.contains(""))cityCustomers.computeIfAbsent(codes.iterator().next(),k->new HashSet<>()).add(name);
        });
        Map<String,List<Map<String,Object>>> byOrder=new HashMap<>();
        deliveries.stream().sorted(Comparator.comparingLong((Map<String,Object> d)->number(d.get("deliveryId"))).reversed())
            .forEach(d->byOrder.computeIfAbsent(str(d.get("orderId")),k->new ArrayList<>()).add(d));
        Map<String,Map<String,Object>> cities=new HashMap<>();
        Map<String,Map<String,Object>> months=new LinkedHashMap<>();
        for(int i=5;i>=0;i--) {String month=YearMonth.from(today).minusMonths(i).toString();months.put(month,mutable("month",month,"orderCount",0,"quantity",BigDecimal.ZERO,"amount",BigDecimal.ZERO));}
        List<Map<String,Object>> rows=new ArrayList<>();
        int unlocated=0, training=0; BigDecimal amount=BigDecimal.ZERO, quantity=BigDecimal.ZERO, shipped=BigDecimal.ZERO, prepared=BigDecimal.ZERO;
        for(var o:orders) {
            if(EXCLUDED.contains(str(o.get("status")).toUpperCase(Locale.ROOT))) continue;
            String customer=str(o.get("customerName")); if(!customer.isEmpty())customers.add(customer);
            if(customer.contains("实训") || customer.contains("演示") || str(o.get("orderNo")).toUpperCase(Locale.ROOT).startsWith("DEMO")) training++;
            var ds=byOrder.getOrDefault(str(o.get("orderId")),List.of());
            BusinessGeography.Region region=null;
            for(var d:ds) {
                if("CANCELLED".equals(d.get("status")) || "CANCELED".equals(d.get("status")))continue;
                // An explicit but unrecognized latest address must not silently fall back to an old destination.
                if(!str(d.get("address")).isEmpty()) {region=geography.resolve(str(d.get("address")));break;}
            }
            boolean hasAddress=ds.stream().filter(d->!Set.of("CANCELLED","CANCELED").contains(str(d.get("status"))))
                .anyMatch(d->!str(d.get("address")).isEmpty());
            if(region==null && !hasAddress) {
                var codes=profileRegions.getOrDefault(customer,Set.of());
                if(codes.size()==1)region=regions.get(codes.iterator().next());
            }
            BigDecimal q=decimal(o.get("quantity")), a=decimal(o.get("amount"));
            quantity=quantity.add(q);amount=amount.add(a);
            for(var d:ds) {
                if(Set.of("SHIPPED","DELIVERED","RECEIVED","COMPLETED").contains(str(d.get("status"))))shipped=shipped.add(decimal(d.get("quantity")));
                if("PREPARED".equals(d.get("status")))prepared=prepared.add(decimal(d.get("quantity")));
            }
            var row=mutable("orderNo",o.get("orderNo"),"customerName",customer,"orderDate",o.get("orderDate"),
                "status",o.get("status"),"amount",a,"quantity",q,"productNames",o.get("productNames"),
                "city",region==null?"未定位":region.name(),"cityCode",region==null?"":region.code());
            rows.add(row);
            String date=str(o.get("orderDate"));var month=months.get(date.length()>=7?date.substring(0,7):"");
            if(month!=null) {increment(month,"orderCount"); add(month,"quantity",q);add(month,"amount",a);}
            if(region==null) {unlocated++;continue;}
            regions.put(region.code(),region);
            if(!customer.isEmpty())cityCustomers.computeIfAbsent(region.code(),k->new HashSet<>()).add(customer);
            var city=cities.computeIfAbsent(region.code(),k->cityRow(regions.get(k)));
            increment(city,"orderCount");add(city,"quantity",q);add(city,"amount",a);
        }
        for(var entry:cityCustomers.entrySet()) {
            var city=cities.computeIfAbsent(entry.getKey(),k->cityRow(regions.get(k)));
            city.put("customerCount",entry.getValue().size());
        }
        var sorted=cities.values().stream().sorted(Comparator.comparing((Map<String,Object> c)->decimal(c.get("amount"))).reversed()
            .thenComparing(c->str(c.get("code")))).toList();
        for(var city:sorted)city.put("recentOrders",rows.stream().filter(o->city.get("code").equals(o.get("cityCode"))).limit(12).toList());
        Set<String> locatedCustomers=new HashSet<>();cityCustomers.values().forEach(locatedCustomers::addAll);
        var summary=mutable("orderCount",rows.size(),"customerCount",customers.size(),"registeredCustomerCount",profiles.size(),
            "cityCount",sorted.size(),"mappedCustomerCount",locatedCustomers.size(),"unlocatedCustomers",customers.size()-locatedCustomers.size(),
            "unlocatedOrders",unlocated,"amount",amount,"orderedQty",quantity,"shippedQty",shipped,"pendingShipQty",prepared,"trainingOrderCount",training);
        return mutable("summary",summary,"cities",sorted,"recentOrders",rows.stream().limit(12).toList(),"monthlyOrders",new ArrayList<>(months.values()),
            "scope","累计业务 · 已剔除驳回/取消订单","dataSource","business-database");
    }

    private static Map<String,Object> cityRow(BusinessGeography.Region r) {return mutable("code",r.code(),"name",r.name(),"province",r.province(),"longitude",r.longitude(),"latitude",r.latitude(),"resolution",r.resolution(),"orderCount",0,"customerCount",0,"quantity",BigDecimal.ZERO,"amount",BigDecimal.ZERO);}
    private static void increment(Map<String,Object> m,String key) {m.put(key,((Number)m.getOrDefault(key,0)).intValue()+1);}
    private static void add(Map<String,Object> m,String key,BigDecimal value) {m.put(key,decimal(m.get(key)).add(value));}
    private static long number(Object v) {try{return Long.parseLong(str(v));}catch(NumberFormatException e){return 0;}}
    private static BigDecimal decimal(Object v) {return v==null?BigDecimal.ZERO:new BigDecimal(v.toString());}
    private static String str(Object v) {return v==null?"":v.toString().trim();}
    private static Map<String,Object> mutable(Object... pairs) {var m=new LinkedHashMap<String,Object>();for(int i=0;i<pairs.length;i+=2)m.put(pairs[i].toString(),pairs[i+1]);return m;}
}
