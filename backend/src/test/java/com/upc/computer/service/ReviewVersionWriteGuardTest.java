package com.upc.computer.service;
import com.upc.computer.common.BusinessException;
import com.upc.computer.dto.MesActionRequest;
import com.upc.computer.mapper.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;
class ReviewVersionWriteGuardTest {
    @Test void sameOrderConfirmationLoserReturnsConflictWithoutWriting(){
        var service=spy(new MesPlannerSchedulingService());var orders=mock(CustomerOrderMapper.class);var plans=mock(ProductionPlanMapper.class);
        ReflectionTestUtils.setField(service,"customerOrderMapper",orders);ReflectionTestUtils.setField(service,"productionPlanMapper",plans);
        var order=new com.upc.computer.entity.CustomerOrder();order.setOrderNo("CO1");order.setAuditStatus("PLANNED");
        when(orders.customerOrderList()).thenReturn(new ArrayList<>(List.of(order)));doReturn(Map.of("conflicts",List.of())).when(service).validatePlan(anyMap());
        assertThatThrownBy(()->service.savePlanWithSchedule(Map.of("orderId","CO1"),"planner"))
            .isInstanceOfSatisfying(BusinessException.class,error->assertThat(error.getCode()).isEqualTo(409));
        verifyNoInteractions(plans);
    }
    @ParameterizedTest @ValueSource(strings={"createPlan","agentCreatePlan","generateSmartPlans"})
    void legacyPlanCreatorsCannotSkipTheReviewedVersion(String action){
        var service=new MesWorkflowService();var versions=mock(CoreReviewVersions.class);var orders=mock(CustomerOrderMapper.class);var agent=mock(MesPlannerAgentService.class);
        ReflectionTestUtils.setField(service,"reviewVersions",versions);ReflectionTestUtils.setField(service,"customerOrderMapper",orders);ReflectionTestUtils.setField(service,"plannerAgentService",agent);
        when(agent.analyze(anyString(),any(),any())).thenReturn(new HashMap<>());when(agent.generateSmartPlanProposals()).thenReturn(new HashMap<>(Map.of("proposals",List.of())));
        doThrow(new BusinessException(409,"重新预览")).when(versions).requireCurrent("old");
        var req=new MesActionRequest();req.setAction(action);req.setPayload(Map.of("orderId","CO1","orderIds",List.of("CO1"),"reviewVersion","old","planStart","2027-01-01","planEnd","2027-02-01"));
        assertThatThrownBy(()->service.execute(req)).isInstanceOf(BusinessException.class).hasMessageContaining("重新预览");
        verifyNoInteractions(orders);
    }
    @Test void stalePlanPreviewStopsBeforeAnyPlanOrOrderWrite(){
        var service=new MesPlannerSchedulingService();var versions=mock(CoreReviewVersions.class);
        var plans=mock(ProductionPlanMapper.class);var orders=mock(CustomerOrderMapper.class);
        ReflectionTestUtils.setField(service,"reviewVersions",versions);ReflectionTestUtils.setField(service,"productionPlanMapper",plans);ReflectionTestUtils.setField(service,"customerOrderMapper",orders);
        doThrow(new BusinessException(409,"重新预览")).when(versions).requireCurrent("old");
        assertThatThrownBy(()->service.savePlanWithSchedule(Map.of("orderId","CO1","reviewVersion","old"),"planner")).isInstanceOf(BusinessException.class);
        verifyNoInteractions(plans,orders);
    }
    @Test void staleBatchPreviewCannotPartiallyCreatePlans(){
        var service=new MesPlannerSchedulingService();var versions=mock(CoreReviewVersions.class);
        var plans=mock(ProductionPlanMapper.class);ReflectionTestUtils.setField(service,"reviewVersions",versions);ReflectionTestUtils.setField(service,"productionPlanMapper",plans);
        doThrow(new BusinessException(409,"重新预览")).when(versions).requireCurrent("old");
        assertThatThrownBy(()->service.saveBatchPlans(Map.of("orders",List.of(Map.of("orderId","CO1"),Map.of("orderId","CO2")),"reviewVersion","old"),"planner")).isInstanceOf(BusinessException.class);
        verifyNoInteractions(plans);verify(versions).lockOrders(List.of("CO1","CO2"));
    }
    @Test void staleDispatchPreviewCannotCreateWorkOrdersOrTasks(){
        var service=new MesWorkflowService();var versions=mock(CoreReviewVersions.class);var plans=mock(ProductionPlanMapper.class);var dispatch=mock(DispatchTaskMapper.class);var orders=mock(WorkOrderMapper.class);
        ReflectionTestUtils.setField(service,"reviewVersions",versions);ReflectionTestUtils.setField(service,"productionPlanMapper",plans);ReflectionTestUtils.setField(service,"dispatchTaskMapper",dispatch);ReflectionTestUtils.setField(service,"workOrderMapper",orders);
        when(plans.lockPlanForDispatch("PP1")).thenReturn(1L);doThrow(new BusinessException(409,"重新预览")).when(versions).requireCurrent("old");
        var req=new MesActionRequest();req.setAction("confirmSmartDispatch");req.setPayload(Map.of("planId","PP1","reviewVersion","old"));
        assertThatThrownBy(()->service.execute(req)).isInstanceOf(BusinessException.class);verifyNoInteractions(dispatch,orders);
    }
}
