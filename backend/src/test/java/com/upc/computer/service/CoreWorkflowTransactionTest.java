package com.upc.computer.service;

import com.upc.computer.common.BusinessException;
import com.upc.computer.dto.MesActionRequest;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.*;
import org.springframework.dao.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntFunction;
import static org.assertj.core.api.Assertions.*;

class CoreWorkflowTransactionTest {
    JdbcTemplate db;
    DataSourceTransactionManager manager;
    AtomicInteger calls;
    @BeforeEach void setup() {
        var ds=new JdbcDataSource();ds.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
        db=new JdbcTemplate(ds);db.execute("CREATE TABLE receipt(id INT PRIMARY KEY)");
        manager=new DataSourceTransactionManager(ds);calls=new AtomicInteger();
    }
    MesWorkflowService subject(IntFunction<RuntimeException> error) {
        var workflow=new MesWorkflowService(){
            @Override protected Object executeOnce(MesActionRequest request) {
                int n=calls.incrementAndGet();db.update("INSERT INTO receipt VALUES(1)");
                RuntimeException failure=error.apply(n);if(failure!=null)throw failure;return true;
            }
        };
        ReflectionTestUtils.setField(workflow,"transactionManager",manager);
        ReflectionTestUtils.setField(workflow,"durableRuntimeEnabled",true);
        return workflow;
    }
    MesActionRequest request(String action){var r=new MesActionRequest();r.setAction(action);return r;}
    int rows(){return db.queryForObject("SELECT COUNT(*) FROM receipt",Integer.class);}

    @Test void versionConflictRollsBackThenRetriesInANewTransaction() {
        var workflow=subject(n -> n==1?new CoreRuntimeVersionConflict():null);
        assertThat(workflow.execute(request("acceptDispatch"))).isEqualTo(true);
        assertThat(calls.get()).isEqualTo(2);assertThat(rows()).isEqualTo(1);
    }
    @Test void definiteDeadlockAlsoRetriesOnlyAfterRollback() {
        var workflow=subject(n -> n==1?new CannotAcquireLockException("injected deadlock"):null);
        workflow.execute(request("confirmInbound"));assertThat(calls.get()).isEqualTo(2);assertThat(rows()).isEqualTo(1);
    }
    @Test void exhaustionLeavesNoPartialBusinessWrites() {
        var workflow=subject(n -> new CoreRuntimeVersionConflict());
        assertThatThrownBy(() -> workflow.execute(request("acceptDispatch"))).isInstanceOf(CoreRuntimeVersionConflict.class);
        assertThat(calls.get()).isEqualTo(3);assertThat(rows()).isZero();
    }
    @Test void ordinaryBusinessRejectionIsNeverReplayed() {
        var workflow=subject(n -> new BusinessException(409,"real resource conflict"));
        assertThatThrownBy(() -> workflow.execute(request("acceptDispatch"))).isInstanceOf(BusinessException.class);
        assertThat(calls.get()).isEqualTo(1);assertThat(rows()).isZero();
    }
    @Test void connectionFailureWithUnknownOutcomeIsNeverBlindlyReplayed() {
        var workflow=subject(n -> new DataAccessResourceFailureException("connection lost"));
        assertThatThrownBy(() -> workflow.execute(request("acceptDispatch"))).isInstanceOf(DataAccessResourceFailureException.class);
        assertThat(calls.get()).isEqualTo(1);assertThat(rows()).isZero();
    }
    @Test void externalModelActionsAreNotAutomaticallyRepeated() {
        var workflow=subject(n -> new CoreRuntimeVersionConflict());
        assertThatThrownBy(() -> workflow.execute(request("generateQualityReport"))).isInstanceOf(CoreRuntimeVersionConflict.class);
        assertThat(calls.get()).isEqualTo(1);assertThat(rows()).isZero();
    }
    @Test void caughtFailureStillMarksAnExistingOuterTransactionForRollback() {
        var workflow=subject(n -> new CoreRuntimeVersionConflict());
        assertThatThrownBy(() -> new TransactionTemplate(manager).executeWithoutResult(outer -> {
            try {workflow.execute(request("acceptDispatch"));}catch(CoreRuntimeVersionConflict expected){}
            assertThat(outer.isRollbackOnly()).isTrue();
        })).isInstanceOf(UnexpectedRollbackException.class);
        assertThat(calls.get()).isEqualTo(1);assertThat(rows()).isZero();
    }
}
