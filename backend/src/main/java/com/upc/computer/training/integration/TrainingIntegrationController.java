package com.upc.computer.training.integration;
import com.upc.computer.common.Result;
import com.upc.training.contracts.InventoryQueryResult;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import java.util.*;
@RestController
@ConditionalOnProperty(name="mes.training.integration.enabled",havingValue="true")
public class TrainingIntegrationController {
    private final TrainingIntegrationClient queries;
    public TrainingIntegrationController(TrainingIntegrationClient queries){this.queries=queries;}
    @GetMapping("/training/inventory-reference") public Result<InventoryQueryResult> inventory(@RequestParam(defaultValue="")String materialCode){return Result.success(queries.inventory(materialCode));}
    @GetMapping("/training/work-order-trace") public Result<Map<String,Object>> trace(@RequestParam String workOrderNo){return Result.success(queries.trace(workOrderNo));}
}
