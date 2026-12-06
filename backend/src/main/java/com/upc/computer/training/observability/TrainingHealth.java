package com.upc.computer.training.observability;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.Map;
@RestController @ConditionalOnProperty(name="mes.training.enabled",havingValue="true")
public class TrainingHealth {
    private final JdbcTemplate db;public TrainingHealth(JdbcTemplate db){this.db=db;}
    @GetMapping("/training/health") public Map<String,String> health(){db.queryForObject("SELECT 1",Integer.class);return Map.of("status","ready");}
}
