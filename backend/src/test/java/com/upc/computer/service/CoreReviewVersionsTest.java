package com.upc.computer.service;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.upc.computer.common.BusinessException;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class CoreReviewVersionsTest {
    JdbcTemplate db;CoreReviewVersions versions;
    static final Map<String,String> TABLES=Map.ofEntries(Map.entry("role","role_id"),Map.entry("customer_order","order_id"),Map.entry("customer_order_item","order_item_id"),Map.entry("inventory","inventory_id"),Map.entry("bom","bom_id"),Map.entry("process_route","route_id"),Map.entry("process_step","step_id"),Map.entry("equipment","equipment_id"),Map.entry("production_plan","plan_id"),Map.entry("production_plan_item","plan_item_id"),Map.entry("production_plan_schedule","schedule_id"),Map.entry("dispatch_task","dispatch_id"),Map.entry("work_order","work_order_id"),Map.entry("material","material_id"));
    @BeforeEach void setup(){
        var ds=new JdbcDataSource();ds.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1");db=new JdbcTemplate(ds);
        TABLES.forEach((t,k)->{db.execute("CREATE TABLE `"+t+"`("+k+" BIGINT PRIMARY KEY, fact VARCHAR(50),updated_at TIMESTAMP)");db.update("INSERT INTO `"+t+"`("+k+",fact) VALUES(1,'initial')");});
        db.execute("CREATE TABLE `user`(user_id BIGINT PRIMARY KEY,username VARCHAR(40),role_id BIGINT,status INT,department VARCHAR(40),last_login_at TIMESTAMP,password_hash VARCHAR(100))");
        db.update("INSERT INTO `user`(user_id,username,role_id,status) VALUES(1,'operator',3,1)");
        versions=new CoreReviewVersions(db,new ObjectMapper().findAndRegisterModules());
    }
    @Test void unchangedFactsKeepTheSameOpaqueVersion(){var a=versions.current();assertThat(a).matches("CV1-[a-f0-9]{64}");assertThat(versions.current()).isEqualTo(a);}
    @ParameterizedTest @ValueSource(strings={"customer_order","customer_order_item","inventory","bom","process_route","process_step","equipment","production_plan","production_plan_item","production_plan_schedule","dispatch_task","work_order","material"})
    void changedBusinessFactRejectsThePreview(String table){var old=versions.current();db.update("UPDATE `"+table+"` SET fact='changed'");assertThatThrownBy(()->versions.requireCurrent(old)).isInstanceOf(BusinessException.class).hasMessageContaining("重新预览");}
    @Test void changedStaffStatusInvalidatesAssignments(){var old=versions.current();db.update("UPDATE `user` SET status=0");assertThatThrownBy(()->versions.requireCurrent(old)).isInstanceOf(BusinessException.class);}
    @Test void timestampsAndLoginSecretsAreNotReviewConditions(){var old=versions.current();db.update("UPDATE inventory SET updated_at=CURRENT_TIMESTAMP");db.update("UPDATE `user` SET last_login_at=CURRENT_TIMESTAMP,password_hash='changed-secret'");assertThat(versions.current()).isEqualTo(old);}
    @Test void missingVersionRequiresAFreshPreview(){assertThatThrownBy(()->versions.requireCurrent(null)).isInstanceOf(BusinessException.class);}
}
