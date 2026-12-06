package com.upc.computer.training.cache;
import com.upc.computer.common.*;
import com.upc.computer.training.security.TrainingIdentity;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import java.util.*;
@RestController
@ConditionalOnProperty(name="mes.training.cache.enabled",havingValue="true")
public class ReferenceCacheController {
    private final ProductionReferenceCache cache;private final TrainingIdentity auth;
    public ReferenceCacheController(ProductionReferenceCache cache,TrainingIdentity auth){this.cache=cache;this.auth=auth;}
    @GetMapping("/training/reference-cache") public Result<Map<String,Long>> metrics(){if(!"ADMIN".equals(auth.requireCurrent().getRoleCode()))throw new BusinessException(403,"仅管理员可查看组件指标");return Result.success(cache.stats());}
}
