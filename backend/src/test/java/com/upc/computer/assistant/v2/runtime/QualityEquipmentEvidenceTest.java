package com.upc.computer.assistant.v2.runtime;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class QualityEquipmentEvidenceTest {
    @Test void requiresAnomalyAndConcreteLinkedEquipment(){
        var trace=new LinkedHashMap<String,Object>();
        trace.put("inspection",List.of(Map.of("unqualified_quantity",0,"inspection_result","QUALIFIED")));
        trace.put("equipmentRows",List.of(Map.of("equipment_id",1)));
        assertFalse(QualityEquipmentEvidence.eligible(trace));
        trace.put("inspection",List.of(Map.of("unqualified_quantity",1)));
        assertTrue(QualityEquipmentEvidence.eligible(trace));
        trace.put("equipmentRows",List.of());assertFalse(QualityEquipmentEvidence.eligible(trace));
    }
    @Test void projectsOnlyScopedEquipmentFieldsAndExplicitlyRetainsUncertainty(){
        var trace=Map.<String,Object>of("equipmentRows",List.of(Map.of("equipment_id",1,"equipment_code","EQ1","link_basis","同工单设备","operator_phone","private")),
            "inspection",List.of(Map.of("inspection_no","QI1","inspector_phone","private")),"customer",Map.of("secret","private"));
        var output=QualityEquipmentEvidence.project(trace);
        assertFalse(output.toString().contains("private"));
        assertTrue(output.toString().contains("同工单设备"));
        assertFalse(((List<?>)output.get("missing")).isEmpty());
    }
    @Test void preservesActualMapperTimeAndAlarmStateColumns(){
        var trace=Map.<String,Object>of("alarmRows",List.of(Map.of("alarm_no","AL1","alarm_status","RESOLVED","reported_at","2026-11-20 10:00:00","work_order_id",7)),
            "reportRows",List.of(Map.of("report_no","WR1","report_date","2026-11-20","report_status","APPROVED","equipment_id",1)),
            "dispatchRows",List.of(Map.of("dispatch_no","DP1","status","COMPLETED","equipment_id",1)));
        var output=QualityEquipmentEvidence.project(trace);
        assertEquals(trace.get("alarmRows"),output.get("alarmRows"));
        assertEquals(trace.get("reportRows"),output.get("reportRows"));
        assertEquals(trace.get("dispatchRows"),output.get("dispatchRows"));
    }
}
