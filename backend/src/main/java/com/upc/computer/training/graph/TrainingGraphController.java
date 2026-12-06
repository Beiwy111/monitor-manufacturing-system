package com.upc.computer.training.graph;
import com.upc.computer.assistant.v2.tools.graphexport.GraphExportService;
import com.upc.computer.common.*;
import com.upc.computer.training.security.TrainingIdentity;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController @ConditionalOnProperty(name="mes.training.graph.enabled",havingValue="true")
public class TrainingGraphController {
    private final TrainingIdentity identity;private final GraphExportService exports;private final TrainingGraphReader graphs;private final JdbcTemplate db;private final Set<String> allowed;
    public TrainingGraphController(TrainingIdentity identity,GraphExportService exports,TrainingGraphReader graphs,JdbcTemplate db,@Value("${assistant.v2.graph-export.allowed-order-ids}")String ids){this.identity=identity;this.exports=exports;this.graphs=graphs;this.db=db;this.allowed=Set.copyOf(Arrays.asList(ids.split(",")));}
    private void authorize(){if(!Set.of("ADMIN","MANAGER","PLANNER").contains(identity.requireCurrent().getRoleCode().toUpperCase(Locale.ROOT)))throw new BusinessException(403,"该角色无权查看生产关系追溯");}
    private long scope(String order){authorize();if(!order.matches("[1-9][0-9]{0,18}"))throw new BusinessException(400,"订单编号无效");if(!allowed.contains(order))throw new BusinessException(403,"订单不在已配置追溯样本中");try{return Long.parseLong(order);}catch(NumberFormatException bad){throw new BusinessException(400,"订单编号无效");}}
    @GetMapping("/training/graph/samples") public Result<List<Map<String,Object>>> samples(){authorize();var rows=new ArrayList<Map<String,Object>>();for(var id:allowed)rows.addAll(db.queryForList("SELECT DISTINCT o.order_id AS orderId,o.order_no AS orderNo,w.work_order_no AS workOrderNo FROM customer_order o JOIN customer_order_item oi ON oi.order_id=o.order_id JOIN production_plan_item pi ON pi.order_item_id=oi.order_item_id JOIN work_order w ON w.plan_item_id=pi.plan_item_id AND w.plan_id=pi.plan_id WHERE o.order_id=? ORDER BY w.work_order_no LIMIT 100",Long.parseLong(id)));return Result.success(rows);}
    @GetMapping("/training/graph/export/{order}") public Result<Map<String,Object>> export(@PathVariable String order){long id=scope(order);if(!"ADMIN".equalsIgnoreCase(identity.requireCurrent().getRoleCode()))throw new BusinessException(403,"仅管理员可导出维护快照");var packet=exports.export(id);TrainingGraphBudget.require(packet);if(!packet.complete())throw new BusinessException(409,"来源不完整，禁止发布");return Result.success(Map.of("export",packet,"fingerprint",GraphSnapshotHash.of(packet)));}
    @GetMapping("/training/graph/{order}") public Result<Map<String,Object>> graph(@PathVariable String order){long id=scope(order);var before=exports.export(id);var graph=graphs.read(before);if(!GraphSnapshotHash.of(before).equals(GraphSnapshotHash.of(exports.export(id))))throw new BusinessException(409,"业务数据在核对期间变化，请重新核对");return Result.success(graph);}
}
