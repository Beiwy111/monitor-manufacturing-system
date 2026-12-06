package com.upc.computer.training.datasource;
import com.upc.computer.common.*;
import com.upc.computer.training.security.TrainingIdentity;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import java.util.*;
@RestController @ConditionalOnProperty(name="mes.training.datasource.enabled",havingValue="true")
public class TrainingHistoryController {
    private final TrainingIdentity identity;private final TrainingHistory history;
    public TrainingHistoryController(TrainingIdentity identity,TrainingHistory history){this.identity=identity;this.history=history;}
    @GetMapping("/training/history/{kind}") public Result<Map<String,Object>> history(@PathVariable String kind){
        var actor=identity.requireCurrent();String role=actor.getRoleCode().toUpperCase(Locale.ROOT);
        Set<String> roles=switch(kind){case "production"->Set.of("ADMIN","MANAGER","PLANNER","OPERATOR");case "quality"->Set.of("ADMIN","MANAGER","PLANNER","QC");case "inventory"->Set.of("ADMIN","WAREHOUSE","PLANNER","MANAGER");default->Set.of();};
        if(!roles.contains(role))throw new BusinessException(403,"当前角色无权查询该历史记录");
        return Result.success(history.history(kind,role,actor.getUserId()));
    }
}
