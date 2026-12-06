package com.upc.training.contracts;
import java.io.Serializable;
import java.math.BigDecimal;
public record InventoryRow(long inventoryId,long materialId,String materialCode,String materialName,BigDecimal onHand,BigDecimal reserved,BigDecimal available,String unit,String warehouseCode,String locationCode,String batchNo) implements Serializable {private static final long serialVersionUID=1L;}
