package com.upc.computer.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.upc.computer.common.BusinessException;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import com.upc.computer.common.RedisUtil;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class DurableCoreRuntimeTest {
    JdbcTemplate db;
    TransactionTemplate tx;
    MesDurableRuntimeRepository repository;
    ObjectMapper json = new ObjectMapper();

    @BeforeEach void setup() throws Exception {
        var ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1");
        db = new JdbcTemplate(ds);
        db.execute("CREATE TABLE mes_core_runtime_state(state_key VARCHAR(40) PRIMARY KEY, state_version BIGINT NOT NULL, state_json LONGTEXT NOT NULL, updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
        db.execute("CREATE TABLE business_receipt(id BIGINT PRIMARY KEY)");
        tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        var state = new MesRuntimeStore.MesRuntimeState();
        state.getInboundTasks().add(new HashMap<>(Map.of("id","IN-old","quantity",100,"status","待入库")));
        state.getIssueTasks().add(new HashMap<>(Map.of("id","ISS-old","quantity",8)));
        state.getExtras().put("inspection:QC-old",new HashMap<>(Map.of("submitQty",100,"sampleQty",5)));
        db.update("INSERT INTO mes_core_runtime_state(state_key,state_version,state_json) VALUES('core',0,?)",json.writeValueAsString(state));
        repository = new MesDurableRuntimeRepository(db,json);
    }

    @Test void restartWithoutRedisRestoresTaskIdentityAndBatchQuantity() {
        var restored = new MesDurableRuntimeRepository(db,json).load();
        assertThat(restored.getInboundTasks()).singleElement().satisfies(t -> {
            assertThat(t.get("id")).isEqualTo("IN-old"); assertThat(t.get("quantity")).isEqualTo(100);
        });
        assertThat(restored.getIssueTasks()).hasSize(1);
        assertThat(restored.getExtras().get("inspection:QC-old")).containsEntry("submitQty",100);
    }

    @Test void completedTaskAndReceiptRemainCommittedTogether() {
        tx.executeWithoutResult(s -> {
            var state=repository.load(); state.getInboundTasks().get(0).put("status","已入库");
            db.update("INSERT INTO business_receipt VALUES(1)"); repository.save(state);
        });
        assertThat(repository.load().getInboundTasks().get(0)).containsEntry("status","已入库");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM business_receipt",Integer.class)).isEqualTo(1);
    }

    @Test void failureRollsBackBusinessAndTaskStateTogether() {
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
            var state=repository.load();state.getInboundTasks().get(0).put("status","已入库");
            db.update("INSERT INTO business_receipt VALUES(1)");repository.save(state);
            throw new IllegalStateException("injected failure after state write");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(repository.load().getInboundTasks().get(0)).containsEntry("status","待入库");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM business_receipt",Integer.class)).isZero();
    }

    @Test void staleConcurrentStateCannotOverwriteAnotherCommittedTask() {
        var a=repository.load();var b=repository.load();
        a.getIssueTasks().add(new HashMap<>(Map.of("id","ISS-new")));repository.save(a);
        b.getInboundTasks().clear();
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
            db.update("INSERT INTO business_receipt VALUES(2)");repository.save(b);
        })).isInstanceOf(BusinessException.class).hasMessageContaining("重试");
        assertThat(repository.load().getIssueTasks()).hasSize(2);
        assertThat(repository.load().getInboundTasks()).hasSize(1);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM business_receipt",Integer.class)).isZero();
    }

    @Test void oneTransactionCanSaveThenContinueAndSaveAgain() {
        tx.executeWithoutResult(s -> {
            var a=repository.load();a.getExtras().put("first",new HashMap<>());repository.save(a);
            var b=repository.load();b.getExtras().put("second",new HashMap<>());repository.save(b);
        });
        assertThat(repository.load().getExtras()).containsKeys("first","second");
        assertThat(db.queryForObject("SELECT state_version FROM mes_core_runtime_state",Long.class)).isEqualTo(2L);
    }

    @Test void missingSeedDoesNotSilentlyResetPendingTasks() {
        db.update("DELETE FROM mes_core_runtime_state");
        assertThatThrownBy(repository::load).isInstanceOf(BusinessException.class).hasMessageContaining("导入");
    }

    @Test void corruptDocumentDoesNotReturnEmptyState() {
        db.update("UPDATE mes_core_runtime_state SET state_json='broken'");
        assertThatThrownBy(repository::load).isInstanceOf(BusinessException.class);
    }

    @Test void missingTableNeverFallsBackToRedis() {
        db.execute("DROP TABLE mes_core_runtime_state");
        assertThatThrownBy(repository::load).isInstanceOf(RuntimeException.class);
    }

    @Test void enabledStoreNeverNeedsOrWritesTheLegacyRedisAggregate() {
        var store=new MesRuntimeStore();var redis=mock(RedisUtil.class);
        ReflectionTestUtils.setField(store,"redisUtil",redis);
        ReflectionTestUtils.setField(store,"durableRepository",repository);
        var state=store.load();state.getInboundTasks().get(0).put("quantity",99);store.save(state);
        assertThat(store.load().getInboundTasks().get(0)).containsEntry("quantity",99);
        verifyNoInteractions(redis);
    }

    @Test void disabledStoreKeepsExistingRedisContract() {
        var store=new MesRuntimeStore();var redis=mock(RedisUtil.class);
        ReflectionTestUtils.setField(store,"redisUtil",redis);
        var state=new MesRuntimeStore.MesRuntimeState();store.save(state);
        verify(redis).setJson(MesRuntimeStore.REDIS_KEY,state);
    }

    @Test void parallelDashboardReadOnlyLoaderDoesNotPersistLegacyNormalization() {
        var state=repository.load();state.getIssueTasks().get(0).put("materialCode","BL-MODULE");repository.save(state);
        long before=db.queryForObject("SELECT state_version FROM mes_core_runtime_state",Long.class);
        var store=new MesRuntimeStore();ReflectionTestUtils.setField(store,"durableRepository",repository);
        assertThat(store.loadReadOnly().getIssueTasks().get(0)).containsEntry("materialCode","MAT-002");
        assertThat(db.queryForObject("SELECT state_version FROM mes_core_runtime_state",Long.class)).isEqualTo(before);
        assertThat(repository.load().getIssueTasks().get(0)).containsEntry("materialCode","BL-MODULE");
        store.load();
        assertThat(repository.load().getIssueTasks().get(0)).containsEntry("materialCode","MAT-002");
    }
}
