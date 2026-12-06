package com.upc.training.integration;
import com.upc.training.contracts.*;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.*;
public class IntegrationQueries {
    private final JdbcTemplate db;private final String secret;
    public IntegrationQueries(JdbcTemplate db,String secret){this.db=db;this.secret=secret;}
    private void verify(SignedQuery identity,String purpose,String args)throws QueryAccessException{
        try{if(identity==null)throw new IllegalArgumentException();identity.verify(secret,purpose,args);}
        catch(IllegalArgumentException e){throw new QueryAccessException(401,"远程查询身份无效或过期");}
    }
    public InventoryQueryResult inventory(InventoryQueryRequest request)throws QueryAccessException{
        if(request==null)throw new QueryAccessException(400,"缺少查询参数");String code=request.materialCode()==null?"":request.materialCode().trim();verify(request.identity(),"inventory.query",code);
        if(!Set.of("ADMIN","PLANNER","MANAGER","WAREHOUSE").contains(request.identity().role()))throw new QueryAccessException(403,"当前角色无权查询全局库存参考");
        if(!code.isEmpty()&&!code.matches("[A-Za-z0-9_.-]{1,64}"))throw new QueryAccessException(400,"物料编码无效");
        if(!code.isEmpty()&&db.queryForObject("SELECT COUNT(*) FROM material WHERE material_code=?",Integer.class,code)==0)throw new QueryAccessException(404,"物料不存在");
        var rows=db.query("SELECT i.inventory_id,i.material_id,m.material_code,m.material_name,i.quantity_on_hand,i.quantity_reserved,i.quantity_available,m.unit,i.warehouse_code,i.location_code,i.batch_no FROM inventory i JOIN material m ON m.material_id=i.material_id "+(code.isEmpty()?"":"WHERE m.material_code=? ")+"ORDER BY i.inventory_id LIMIT 5000",(r,n)->new InventoryRow(r.getLong("inventory_id"),r.getLong("material_id"),r.getString("material_code"),r.getString("material_name"),r.getBigDecimal("quantity_on_hand"),r.getBigDecimal("quantity_reserved"),r.getBigDecimal("quantity_available"),r.getString("unit"),r.getString("warehouse_code"),r.getString("location_code"),r.getString("batch_no")),code.isEmpty()?new Object[0]:new Object[]{code});
        return new InventoryQueryResult(rows,"integration-"+ProcessHandle.current().pid());
    }
    public Map<String,Object> trace(String workOrderNo,SignedQuery authority)throws QueryAccessException{
        verify(authority,"workorder.trace",workOrderNo);
        if(workOrderNo==null||!workOrderNo.matches("[A-Za-z0-9_.-]{1,80}"))throw new QueryAccessException(400,"工单编号无效");
        if(!Set.of("ADMIN","PLANNER","MANAGER","WAREHOUSE","QC","OPERATOR").contains(authority.role()))throw new QueryAccessException(403,"当前角色无权查询生产追溯");
        var orders=rows("SELECT work_order_id,work_order_no,plan_id,material_id,status,planned_quantity,completed_quantity,qualified_quantity FROM work_order WHERE work_order_no=?",workOrderNo);
        if(orders.isEmpty())throw new QueryAccessException(404,"工单不存在");Object id=orders.get(0).get("workOrderId");
        if(authority.role().equals("OPERATOR")&&db.queryForObject("SELECT COUNT(*) FROM dispatch_task WHERE work_order_id=? AND operator_id=?",Integer.class,id,authority.userId())==0)throw new QueryAccessException(403,"只能查询分配给本人的工单");
        var result=new LinkedHashMap<String,Object>();result.put("workOrder",orders.get(0));
        result.put("reports",rows("SELECT report_id,report_no,work_order_id,dispatch_id,completed_quantity,qualified_quantity,unqualified_quantity,report_status FROM work_report WHERE work_order_id=? ORDER BY report_id",id));
        result.put("inspections",rows("SELECT inspection_id,inspection_no,work_order_id,batch_no,inspection_status,sample_quantity,qualified_quantity,unqualified_quantity FROM quality_inspection WHERE work_order_id=? ORDER BY inspection_id",id));
        result.put("receipts",rows("SELECT transaction_id,transaction_no,related_work_order_id,transaction_type,quantity,batch_no FROM inventory_transaction WHERE related_work_order_id=? AND transaction_type='PRODUCT_IN' ORDER BY transaction_id",id));return result;
    }
    private List<Map<String,Object>> rows(String sql,Object... args){
        return db.query(sql,(r,n)->{var row=new LinkedHashMap<String,Object>();var meta=r.getMetaData();for(int i=1;i<=meta.getColumnCount();i++){String[] words=meta.getColumnLabel(i).toLowerCase(Locale.ROOT).split("_");StringBuilder key=new StringBuilder(words[0]);for(int j=1;j<words.length;j++)key.append(Character.toUpperCase(words[j].charAt(0))).append(words[j].substring(1));row.put(key.toString(),r.getObject(i));}return row;},args);
    }
}
