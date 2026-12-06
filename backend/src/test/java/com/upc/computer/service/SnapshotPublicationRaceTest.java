package com.upc.computer.service;
import com.upc.computer.training.cache.TrainingSnapshotFence;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.assertj.core.api.Assertions.*;
class SnapshotPublicationRaceTest {
    static class Fence extends TrainingSnapshotFence {
        final AtomicLong revision=new AtomicLong(1);final ThreadLocal<Long> first=new ThreadLocal<>();Fence(){super(new JdbcTemplate());}
        @Override public boolean bypass(){return false;}
        @Override public long current(){long value=revision.get();if(first.get()==null)first.set(value);return value;}
    }
    @Test void aNewVersionCannotAuthenticateAnOldSnapshotDuringConcurrentPublication()throws Exception{
        var fence=new Fence();var service=new MesSnapshotService(){@Override protected Map<String,Object> doBuildSnapshot(){return Map.of("revision",fence.revision.get());}};ReflectionTestUtils.setField(service,"trainingFence",fence);service.buildSnapshot();
        var start=new CountDownLatch(1);var failure=new AtomicReference<String>();var workers=Executors.newFixedThreadPool(7);var pending=new ArrayList<Future<?>>();
        try{
            pending.add(workers.submit(()->{start.await();for(int i=0;i<150_000;i++){fence.revision.incrementAndGet();service.invalidateSnapshotCache();service.buildSnapshot();}return null;}));
            for(int t=0;t<6;t++)pending.add(workers.submit(()->{start.await();for(int i=0;i<250_000;i++){fence.first.remove();long observed=((Number)service.buildSnapshot().get("revision")).longValue();long expected=fence.first.get();if(observed<expected)failure.compareAndSet(null,"snapshot="+observed+", required="+expected);}return null;}));
            start.countDown();for(var future:pending)future.get(30,TimeUnit.SECONDS);
        }finally{workers.shutdownNow();}
        assertThat(failure.get()).as("snapshot body, version and timestamp must be published as one value").isNull();
    }
}
