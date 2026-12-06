package com.upc.computer.training.datasource;
import com.upc.computer.common.BusinessException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.util.*;
@Service @ConditionalOnProperty(name="mes.training.datasource.enabled",havingValue="true")
public class TrainingHistory {
    private final JdbcTemplate db;public TrainingHistory(JdbcTemplate db){this.db=db;}
    @ReadReplica public Map<String,Object> history(String kind,String role,long user){
        String query=switch(kind){
            case "production" -> "SELECT report_id,report_no,work_order_id,completed_quantity,qualified_quantity,report_status FROM work_report "+(role.equals("OPERATOR")?"WHERE operator_id=? ":"")+"ORDER BY report_id DESC LIMIT 100";
            case "quality" -> "SELECT inspection_id,inspection_no,work_order_id,inspection_status,inspection_result,batch_no FROM quality_inspection WHERE inspection_status IN ('CLOSED','PASSED','FAILED') ORDER BY inspection_id DESC LIMIT 100";
            case "inventory" -> "SELECT transaction_id,transaction_no,transaction_type,material_id,quantity,batch_no,related_work_order_id FROM inventory_transaction ORDER BY transaction_id DESC LIMIT 100";
            default -> throw new BusinessException(400,"历史记录类别无效");
        };
        var rows=kind.equals("production")&&role.equals("OPERATOR")?db.queryForList(query,user):db.queryForList(query);
        return Map.of("rows",rows,"serverId",db.queryForObject("SELECT @@server_id",Integer.class),"route",ReadRoute.current());
    }
}
