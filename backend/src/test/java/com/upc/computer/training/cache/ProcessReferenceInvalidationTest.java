package com.upc.computer.training.cache;
import com.upc.computer.entity.*;
import com.upc.computer.mapper.*;
import com.upc.computer.service.ProductionProcessService;
import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.List;
import java.util.function.Supplier;
import static org.mockito.Mockito.*;
class ProcessReferenceInvalidationTest {
    @Test void everyNativeAndAssistantProcessMaintenanceEntryAdvancesTheReferenceVersion(){
        var routes=mock(ProcessRouteMapper.class);var steps=mock(ProcessStepMapper.class);var service=new ProductionProcessService();ReflectionTestUtils.setField(service,"processRouteMapper",routes);ReflectionTestUtils.setField(service,"processStepMapper",steps);
        var route=new ProcessRoute();route.setRouteId(7L);route.setMaterialId(7L);route.setRouteCode("R7");route.setRouteName("Route");when(routes.getRouteById(7L)).thenReturn(route);
        var step=new ProcessStep();step.setStepId(8L);step.setRouteId(7L);step.setStepNo(10);step.setStepCode("S8");step.setStepName("Step");when(steps.getStepById(8L)).thenReturn(step);
        var revisions=mock(ReferenceRevisionStore.class);when(revisions.mutate(any())).thenAnswer(call->((Supplier<?>)call.getArgument(0)).get());var factory=new AspectJProxyFactory(service);factory.addAspect(new ReferenceWriteAspect(revisions));ProductionProcessService api=factory.getProxy();
        api.saveRoute(route,"planner");api.saveStep(step);api.reorderSteps(7L,List.of(8L));api.disableStep(8L);api.disableRoute(7L);verify(revisions,times(5)).mutate(any());
    }
}
