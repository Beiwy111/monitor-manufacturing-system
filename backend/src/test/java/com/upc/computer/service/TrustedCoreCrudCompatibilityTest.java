package com.upc.computer.service;

import com.upc.computer.entity.*;
import com.upc.computer.mapper.*;
import com.upc.computer.service.impl.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import static org.mockito.Mockito.*;

/** The assistant's confirmed internal CRUD delegates to these actual services. */
class TrustedCoreCrudCompatibilityTest {
    @Test void internalProductionServiceRemainsAvailableToConfirmedAssistantActions() {
        var service=new ProductionServiceImpl();var mapper=mock(ProductionPlanMapper.class);
        ReflectionTestUtils.setField(service,"productionPlanMapper",mapper);
        var plan=new ProductionPlan();service.insertPlan(plan);verify(mapper).insertPlan(plan);
    }
    @Test void internalStockServiceRemainsAvailableToConfirmedAssistantActions() {
        var service=new MaterialServiceImpl();var mapper=mock(InventoryMapper.class);
        ReflectionTestUtils.setField(service,"inventoryMapper",mapper);
        var inventory=new Inventory();service.insertInventory(inventory);verify(mapper).insertInventory(inventory);
    }
}
