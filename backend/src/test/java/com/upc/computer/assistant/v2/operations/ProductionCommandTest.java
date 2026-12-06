package com.upc.computer.assistant.v2.operations;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProductionCommandTest {
    @Test void inventoryAndProductionQuantitiesHaveDifferentMeanings() {
        var mixed=ProductionCommand.SCHEDULE.bind("用库存10台，新生产15台",java.util.Map.of("orderId","CO123"));
        assertEquals("15",mixed.get("plannedQty"));assertEquals("10",mixed.get("stockQty"));assertEquals("MIXED",mixed.get("fulfillment"));
        var changed=ProductionCommand.SCHEDULE.bind("全部新生产",mixed);
        assertEquals("NEW_PRODUCTION",changed.get("fulfillment"));assertFalse(changed.containsKey("plannedQty"));assertFalse(changed.containsKey("stockQty"));
    }
    @Test void investigatingProductionRecordsDoesNotRequestAWrite() {
        for (String text : java.util.List.of("请分析报工记录中的质量异常", "请设备专家协查报工记录", "请复核报工数量", "请核查派工与设备报警的关系"))
            assertFalse(ProductionCommand.matchesRequest(text), text);
    }

    @Test void explicitReportingStillCreatesAProposal() {
        assertEquals(ProductionCommand.REPORT, ProductionCommand.detect("请帮我报工 DT123，完成了10台"));
        assertEquals(ProductionCommand.DISPATCH, ProductionCommand.detect("请把主板装配派给张三"));
    }
}
