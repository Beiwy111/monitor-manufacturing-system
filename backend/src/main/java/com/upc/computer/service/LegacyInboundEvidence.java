package com.upc.computer.service;

import com.upc.computer.entity.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Read-only proof. A reused IN number or a shared batch alone is insufficient. */
public final class LegacyInboundEvidence {
    private LegacyInboundEvidence(){}
    public record Receipt(long transactionId,long inspectionId,String barcodeNo) {}
    public static Optional<Receipt> resolve(QualityInspection qi,List<InventoryTransaction> flows,List<InventoryBarcode> barcodes,List<Map<String,Object>> tasks,Map<Long,String> workOrders){
        if(qi==null||qi.getInspectionId()==null||qi.getCreatedAt()==null||qi.getInspectedAt()==null)return Optional.empty();
        var matches=new LinkedHashSet<Receipt>();
        for(var task:tasks){
            if(!"已入库".equals(task.get("status"))||!Objects.equals(qi.getInspectionNo(),task.get("refNo"))||!Objects.equals(workOrders.get(qi.getWorkOrderId()),task.get("workOrderId")))continue;
            if(task.get("inspectionId")!=null&&!qi.getInspectionId().toString().equals(task.get("inspectionId").toString()))continue;
            LocalDateTime created;
            BigDecimal qty;
            try{created=LocalDateTime.parse(Objects.toString(task.get("createdAt")),DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));qty=new BigDecimal(Objects.toString(task.get("quantity")));}catch(Exception invalid){continue;}
            if(created.isBefore(qi.getCreatedAt())||qty.signum()<=0||!Objects.equals(qi.getBatchNo(),task.get("batchNo")))continue;
            for(var barcode:barcodes){
                if(!Objects.equals(barcode.getBarcodeNo(),task.get("barcodeNo"))||!"PRODUCT_IN".equals(barcode.getSourceType())||!Objects.equals(barcode.getSourceNo(),task.get("id"))||!Objects.equals(barcode.getRelatedWorkOrderId(),qi.getWorkOrderId())||!Objects.equals(barcode.getMaterialId(),qi.getMaterialId())||!Objects.equals(barcode.getBatchNo(),qi.getBatchNo())||!same(qty,barcode.getQuantity()))continue;
                for(var flow:flows){
                    if(flow.getTransactionNo()!=null&&flow.getTransactionNo().startsWith("ITQI"))continue;
                    if(flow.getTransactionId()==null||!"PRODUCT_IN".equals(flow.getTransactionType())||!Objects.equals(flow.getInventoryId(),barcode.getInventoryId())||!Objects.equals(flow.getRelatedWorkOrderId(),qi.getWorkOrderId())||!Objects.equals(flow.getMaterialId(),qi.getMaterialId())||!Objects.equals(flow.getBatchNo(),qi.getBatchNo())||!same(qty,flow.getQuantity())||flow.getHandledAt()==null||flow.getHandledAt().isBefore(qi.getInspectedAt())||flow.getHandledAt().isBefore(created)||barcode.getCreatedAt()==null||!barcode.getCreatedAt().equals(flow.getHandledAt()))continue;
                    matches.add(new Receipt(flow.getTransactionId(),qi.getInspectionId(),barcode.getBarcodeNo()));
                }
            }
        }
        return matches.size()==1?Optional.of(matches.iterator().next()):Optional.empty();
    }
    private static boolean same(BigDecimal a,BigDecimal b){return b!=null&&a.compareTo(b)==0;}
}
