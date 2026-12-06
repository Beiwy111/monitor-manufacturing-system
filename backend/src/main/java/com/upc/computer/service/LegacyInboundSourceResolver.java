package com.upc.computer.service;
import com.upc.computer.entity.QualityInspection;
import com.upc.computer.mapper.*;
import org.springframework.stereotype.Service;
import java.util.*;
import java.util.stream.Collectors;
@Service
public class LegacyInboundSourceResolver {
    private final InventoryTransactionMapper flows;
    private final InventoryBarcodeMapper barcodes;
    private final WorkOrderMapper orders;
    private final MesRuntimeStore runtime;
    public LegacyInboundSourceResolver(InventoryTransactionMapper flows,InventoryBarcodeMapper barcodes,WorkOrderMapper orders,MesRuntimeStore runtime){this.flows=flows;this.barcodes=barcodes;this.orders=orders;this.runtime=runtime;}
    public boolean hasVerifiedReceipt(QualityInspection qi){
        var tasks=runtime.loadReadOnly().getInboundTasks();
        if(qi==null||tasks.stream().noneMatch(t->Objects.equals(t.get("refNo"),qi.getInspectionNo())&&"已入库".equals(t.get("status"))))return false;
        var names=orders.workOrderList().stream().collect(Collectors.toMap(o->o.getWorkOrderId(),o->o.getWorkOrderNo(),(a,b)->a));
        return LegacyInboundEvidence.resolve(qi,flows.transactionList(),barcodes.barcodeList(),tasks,names).isPresent();
    }
}
