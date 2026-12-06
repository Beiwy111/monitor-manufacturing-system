package com.upc.training.contracts;
import java.io.Serializable;
import java.util.List;
public record InventoryQueryResult(List<InventoryRow> rows,String serviceInstance) implements Serializable {private static final long serialVersionUID=1L;public InventoryQueryResult{rows=List.copyOf(rows);}}
