package com.upc.computer.training.export;
import com.upc.computer.common.BusinessException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service @ConditionalOnProperty(name="mes.training.exports.enabled",havingValue="true")
public class QualityExcelExporter {
    private final JdbcTemplate db;public QualityExcelExporter(JdbcTemplate db){this.db=db;}
    @Transactional(readOnly=true) public byte[] export(long id){
        if(id<=0)throw new BusinessException(400,"检验单编号无效");
        var rows=db.queryForList("SELECT qi.inspection_no,qi.batch_no,qi.inspection_result,qi.inspection_status,qi.sample_quantity,qi.qualified_quantity,qi.unqualified_quantity,qi.inspected_at,qi.updated_at,wo.work_order_no,pp.plan_no,(SELECT COALESCE(MAX(round_id),0) FROM quality_inspection_round r WHERE r.inspection_id=qi.inspection_id) AS revision FROM quality_inspection qi LEFT JOIN work_order wo ON wo.work_order_id=qi.work_order_id LEFT JOIN production_plan pp ON pp.plan_id=wo.plan_id WHERE qi.inspection_id=?",id);
        if(rows.isEmpty())throw new BusinessException(404,"检验单不存在");
        Integer itemCount=db.queryForObject("SELECT COUNT(*) FROM quality_inspection_item WHERE inspection_id=?",Integer.class,id);Integer rounds=db.queryForObject("SELECT COUNT(*) FROM quality_inspection_round WHERE inspection_id=?",Integer.class,id);
        if(itemCount>5000||rounds>200)throw new BusinessException(400,"检验记录超过单次导出范围，请联系管理员");
        var items=db.queryForList("SELECT item_code,item_name,standard_value,measured_value,unit,result,defect_level,remark FROM quality_inspection_item WHERE inspection_id=? ORDER BY sort_order,inspection_item_id",id);
        var history=db.queryForList("SELECT round_id,event_type,recorded_at,operator_name,inspection_type,inspection_status,inspection_result,sample_quantity,qualified_quantity,unqualified_quantity FROM quality_inspection_round WHERE inspection_id=? ORDER BY round_id",id);
        try{return QualityWorkbook.render(rows.get(0),items,history);}catch(java.io.IOException unavailable){throw new BusinessException(503,"报表暂时无法生成，请重试");}
    }
}
