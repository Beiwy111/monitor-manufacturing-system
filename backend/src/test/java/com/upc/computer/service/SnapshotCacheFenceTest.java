package com.upc.computer.service;
import com.upc.computer.training.cache.TrainingSnapshotFence;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class SnapshotCacheFenceTest {
    static class Fence extends TrainingSnapshotFence {long revision=1;Fence(){super(mock(JdbcTemplate.class));}@Override public long current(){return revision;}}
    static class Snapshot extends MesSnapshotService {int builds;@Override protected Map<String,Object> doBuildSnapshot(){return Map.of("build",++builds);}}
    @Test void anotherNodesCommittedVersionInvalidatesCachedTasksAndUncommittedSnapshotsNeverPublish(){
        var fence=new Fence();var service=new Snapshot();ReflectionTestUtils.setField(service,"trainingFence",fence);
        var first=service.buildSnapshot();assertThat(service.buildSnapshot()).isSameAs(first);fence.revision=2;var second=service.buildSnapshot();assertThat(second).isNotSameAs(first);
        try{TransactionSynchronizationManager.setActualTransactionActive(true);TransactionSynchronizationManager.setCurrentTransactionReadOnly(false);assertThat(service.buildSnapshot()).isNotSameAs(second);}finally{TransactionSynchronizationManager.clear();}
        assertThat(service.buildSnapshot()).isSameAs(second);
    }
}
