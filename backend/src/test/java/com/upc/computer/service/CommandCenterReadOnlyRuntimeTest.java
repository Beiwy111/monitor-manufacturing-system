package com.upc.computer.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class CommandCenterReadOnlyRuntimeTest {
    @Test void normalizesLegacyMaterialInMemoryWithoutChangingStoredRuntimeVersion() {
        var ds=new JdbcDataSource();ds.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1");
        var db=new JdbcTemplate(ds);
        db.execute("CREATE TABLE mes_core_runtime_state(state_key VARCHAR(30) PRIMARY KEY,state_version BIGINT,state_json CLOB,updated_at TIMESTAMP)");
        String document="{\"issueTasks\":[{\"materialCode\":\"BL-MODULE\"}]}";
        db.update("INSERT INTO mes_core_runtime_state(state_key,state_version,state_json) VALUES('core',7,?)",document);
        var store=new MesRuntimeStore();
        ReflectionTestUtils.setField(store,"durableRepository",new MesDurableRuntimeRepository(db,new ObjectMapper()));
        var state=store.loadReadOnly();
        assertEquals("MAT-002",state.getIssueTasks().get(0).get("materialCode"));
        assertEquals(7L,db.queryForObject("SELECT state_version FROM mes_core_runtime_state",Long.class));
        assertEquals(document,db.queryForObject("SELECT state_json FROM mes_core_runtime_state",String.class));
        // Existing business write path keeps its migration behavior.
        store.load();
        assertEquals(8L,db.queryForObject("SELECT state_version FROM mes_core_runtime_state",Long.class));
    }
}
