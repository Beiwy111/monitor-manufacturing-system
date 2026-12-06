package com.upc.training.integration;
import com.upc.training.contracts.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
class IntegrationQueriesTest {
    final String secret="s".repeat(64);JdbcTemplate db;IntegrationQueries queries;
    SignedQuery auth(long id,String role,String purpose,String args){return SignedQuery.issue(id,"user"+id,role,purpose,args,"a".repeat(32),secret);}
    @BeforeEach void init(){
        db=new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1","sa",""));
        db.execute("CREATE TABLE material(material_id BIGINT PRIMARY KEY,material_code VARCHAR(40),material_name VARCHAR(100),unit VARCHAR(20))");db.execute("CREATE TABLE inventory(inventory_id BIGINT PRIMARY KEY,material_id BIGINT,quantity_on_hand DECIMAL(12,4),quantity_reserved DECIMAL(12,4),quantity_available DECIMAL(12,4),warehouse_code VARCHAR(40),location_code VARCHAR(40),batch_no VARCHAR(80))");
        db.update("INSERT INTO material VALUES(7,'PRD-001','display','unit')");db.update("INSERT INTO inventory VALUES(1,7,10,2,8,'WH','A1','B1')");
        db.execute("CREATE TABLE work_order(work_order_id BIGINT PRIMARY KEY,work_order_no VARCHAR(40),plan_id BIGINT,material_id BIGINT,status VARCHAR(30),planned_quantity DECIMAL(12,4),completed_quantity DECIMAL(12,4),qualified_quantity DECIMAL(12,4))");db.update("INSERT INTO work_order VALUES(1,'WO1',1,7,'PRODUCING',10,5,0)");
        db.execute("CREATE TABLE dispatch_task(dispatch_id BIGINT PRIMARY KEY,work_order_id BIGINT,operator_id BIGINT)");db.update("INSERT INTO dispatch_task VALUES(1,1,2)");
        db.execute("CREATE TABLE work_report(report_id BIGINT,report_no VARCHAR(40),work_order_id BIGINT,dispatch_id BIGINT,completed_quantity DECIMAL(12,4),qualified_quantity DECIMAL(12,4),unqualified_quantity DECIMAL(12,4),report_status VARCHAR(30))");
        db.execute("CREATE TABLE quality_inspection(inspection_id BIGINT,inspection_no VARCHAR(40),work_order_id BIGINT,batch_no VARCHAR(80),inspection_status VARCHAR(30),sample_quantity DECIMAL(12,4),qualified_quantity DECIMAL(12,4),unqualified_quantity DECIMAL(12,4))");
        db.execute("CREATE TABLE inventory_transaction(transaction_id BIGINT,transaction_no VARCHAR(80),related_work_order_id BIGINT,transaction_type VARCHAR(40),quantity DECIMAL(12,4),batch_no VARCHAR(80))");queries=new IntegrationQueries(db,secret);
    }
    @Test void realInventoryQueryReturnsExactAuthorisedDatabaseQuantities()throws Exception{var data=queries.inventory(new InventoryQueryRequest(auth(1,"PLANNER","inventory.query","PRD-001"),"PRD-001"));assertThat(data.rows()).hasSize(1);assertThat(data.rows().get(0).available()).isEqualByComparingTo("8");}
    @Test void queryRoleAndUnknownMaterialAreRejected(){assertThatThrownBy(()->queries.inventory(new InventoryQueryRequest(auth(2,"OPERATOR","inventory.query",""),""))).isInstanceOfSatisfying(QueryAccessException.class,e->assertThat(e.getCode()).isEqualTo(403));assertThatThrownBy(()->queries.inventory(new InventoryQueryRequest(auth(1,"PLANNER","inventory.query","MISSING"),"MISSING"))).isInstanceOfSatisfying(QueryAccessException.class,e->assertThat(e.getCode()).isEqualTo(404));}
    @Test void operatorTraceScopeUsesPersistedAssignment()throws Exception{assertThat(queries.trace("WO1",auth(2,"OPERATOR","workorder.trace","WO1"))).containsKey("workOrder");assertThatThrownBy(()->queries.trace("WO1",auth(3,"OPERATOR","workorder.trace","WO1"))).isInstanceOfSatisfying(QueryAccessException.class,e->assertThat(e.getCode()).isEqualTo(403));}
    @Test void unsignedAndInvalidQueriesDoNotReachDatabase(){assertThatThrownBy(()->queries.inventory(new InventoryQueryRequest(null,"PRD-001"))).isInstanceOf(QueryAccessException.class);assertThatThrownBy(()->queries.trace("bad' OR 1=1",auth(1,"MANAGER","workorder.trace","bad' OR 1=1"))).isInstanceOfSatisfying(QueryAccessException.class,e->assertThat(e.getCode()).isEqualTo(400));}
}
