package com.upc.computer.service;
import com.upc.computer.service.impl.QualityServiceImpl;
import com.upc.computer.mapper.*;
import com.upc.computer.entity.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;
class QualityListReadCostTest {
    @Test void oneListUsesOneBatchQuantityReadAndDeduplicatesRepeatedMaterialAndWorkOrderLookups(){
        var mapper=mock(QualityInspectionMapper.class);var materials=mock(MaterialMapper.class);var orders=mock(WorkOrderMapper.class);var workflow=mock(MesWorkflowService.class);var service=new QualityServiceImpl();
        ReflectionTestUtils.setField(service,"inspectionMapper",mapper);ReflectionTestUtils.setField(service,"materialMapper",materials);ReflectionTestUtils.setField(service,"workOrderMapper",orders);ReflectionTestUtils.setField(service,"mesWorkflowService",workflow);
        var rows=new ArrayList<Map<String,Object>>();for(int i=1;i<=100;i++)rows.add(new HashMap<>(Map.of("inspectionNo","QI-"+i,"materialId",1L,"workOrderId",2L,"inspectionCategory","FINISHED_PRODUCT","inspectionStatus","PENDING","sampleQuantity",2)));
        when(mapper.listInspectionViews()).thenReturn(rows);var material=new Material();material.setMaterialCode("M1");material.setMaterialName("产品");when(materials.getMaterialById(1L)).thenReturn(material);var order=new WorkOrder();order.setWorkOrderNo("WO-2");when(orders.getWorkOrderById(2L)).thenReturn(order);
        when(workflow.inspectionSubmitQuantities(anyCollection())).thenReturn(Map.of("QI-1",100));var actual=service.listInspectionViews();assertThat(actual).hasSize(100);assertThat(actual.get(0)).containsEntry("submitQty",100).containsEntry("workOrderNo","WO-2").containsEntry("materialName","产品");assertThat(actual.get(1)).containsEntry("submitQty",2);
        verify(workflow,times(1)).inspectionSubmitQuantities(anyCollection());verify(workflow,never()).inspectionSubmitQty(anyString());verify(materials,times(1)).getMaterialById(1L);verify(orders,times(1)).getWorkOrderById(2L);
    }
    @Test void runtimeBatchQuantityKeepsEarliestOpenedEvidenceFallbackAndDoesNotWriteMigrations(){
        var runtime=mock(MesRuntimeStore.class);var mapper=mock(QualityInspectionMapper.class);var service=new MesWorkflowService();ReflectionTestUtils.setField(service,"mesRuntimeStore",runtime);ReflectionTestUtils.setField(service,"qualityInspectionMapper",mapper);var state=new MesRuntimeStore.MesRuntimeState();state.getExtras().put("inspection:QI-A",new HashMap<>(Map.of("submitQty",100)));when(runtime.loadReadOnly()).thenReturn(state);when(mapper.openedBatchQuantities(anyCollection())).thenReturn(List.of(Map.of("inspectionNo","QI-B","batchQuantity",20)));
        assertThat(service.inspectionSubmitQuantities(List.of("QI-A","QI-B","QI-C"))).containsEntry("QI-A",100).containsEntry("QI-B",20).containsEntry("QI-C",0);verify(runtime,times(1)).loadReadOnly();verify(runtime,never()).load();verify(mapper,times(1)).openedBatchQuantities(anyCollection());
    }
}
