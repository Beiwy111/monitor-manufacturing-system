package com.upc.computer.training.datasource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import javax.sql.DataSource;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class ReplicaFenceRaceTest {
    @Test void everyHistoryRequestUsesItsOwnGtidProbeResultEvenWhenProbesCompleteConcurrently()throws Exception{
        var expected=new ThreadLocal<Boolean>();var fence=new ReplicaHealth(mock(DataSource.class),mock(DataSource.class));
        var primary=new JdbcTemplate(){@Override public <T>T queryForObject(String sql,Class<T> type){return type.cast("training-gtid");}};
        var replica=new JdbcTemplate(){@Override public <T>T queryForObject(String sql,Class<T> type,Object...arguments){return type.cast(expected.get()?Integer.valueOf(0):Integer.valueOf(1));}};
        ReflectionTestUtils.setField(fence,"primary",primary);ReflectionTestUtils.setField(fence,"replica",replica);
        var workers=Executors.newFixedThreadPool(8);var start=new CountDownLatch(1);var errors=new AtomicInteger();var pending=new ArrayList<Future<?>>();
        try{
            for(int n=0;n<8;n++){final boolean caughtUp=n%2==0;pending.add(workers.submit(()->{expected.set(caughtUp);start.await();for(int i=0;i<150_000;i++)if(fence.getAsBoolean()!=caughtUp)errors.incrementAndGet();return null;}));}
            start.countDown();for(var future:pending)future.get(30,TimeUnit.SECONDS);
        }finally{workers.shutdownNow();}
        assertThat(errors.get()).as("a shared operational status must never replace a request's GTID fence result").isZero();
    }
}
