package com.upc.computer.service;

import com.upc.computer.config.DashboardInitRunner;
import com.upc.computer.task.*;
import com.upc.computer.service.impl.MesDashboardSeedServiceImpl;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class DemoDataIsolationTest {
    @Test void ordinaryStartupNeverRepairsHistoricalProduction() {
        var runner=new DashboardInitRunner();var seed=mock(MesDashboardSeedService.class);
        var repair=mock(DispatchProgressRepairTask.class);
        ReflectionTestUtils.setField(runner,"seedService",seed);
        ReflectionTestUtils.setField(runner,"dispatchProgressRepairTask",repair);
        runner.onReady(); verifyNoInteractions(seed,repair);
    }
    @Test void ordinaryDashboardReadDoesNotSeedBusinessTables() {
        assertThatCode(() -> new MesDashboardSeedServiceImpl().seedIfEmpty()).doesNotThrowAnyException();
    }
    @Test void ordinaryScheduledTickDoesNotCreateRandomProduction() {
        assertThatCode(() -> new MesDashboardLiveTask().refreshLiveData()).doesNotThrowAnyException();
    }
}
