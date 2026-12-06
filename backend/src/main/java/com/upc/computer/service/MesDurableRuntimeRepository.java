package com.upc.computer.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.upc.computer.common.BusinessException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Database adapter for the existing runtime shape. */
@Repository
@ConditionalOnProperty(prefix="mes.runtime", name="persistence-enabled", havingValue="true")
public class MesDurableRuntimeRepository {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    public MesDurableRuntimeRepository(JdbcTemplate db, ObjectMapper json) {this.db=db;this.json=json;}

    @Transactional(readOnly=true)
    public MesRuntimeStore.MesRuntimeState load() {
        var rows=db.query("SELECT state_version,state_json FROM mes_core_runtime_state WHERE state_key='core'", (r,n) -> {
            try {
                var state=json.readValue(r.getString("state_json"),MesRuntimeStore.MesRuntimeState.class);
                if (state==null) throw new IllegalArgumentException("null runtime");
                state.persistedVersion=r.getLong("state_version");
                return state;
            } catch(Exception e) {throw new BusinessException(503,"持久化待办数据损坏，请核对备份，禁止自动清空");}
        });
        if(rows.isEmpty()) throw new BusinessException(503,"尚未导入原待办数据，请先执行持久化迁移");
        return rows.get(0);
    }

    @Transactional
    public void save(MesRuntimeStore.MesRuntimeState state) {
        if(state==null || state.persistedVersion<0) throw new BusinessException(409,"待办版本缺失，请重新加载后重试");
        final String document;
        try {document=json.writeValueAsString(state);} catch(Exception e) {throw new BusinessException(400,"待办数据无法序列化");}
        int updated=db.update("UPDATE mes_core_runtime_state SET state_json=?,state_version=state_version+1,updated_at=CURRENT_TIMESTAMP WHERE state_key='core' AND state_version=?",document,state.persistedVersion);
        if(updated!=1) throw new CoreRuntimeVersionConflict();
        state.persistedVersion++;
    }
}
