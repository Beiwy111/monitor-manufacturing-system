package com.upc.training.contracts;
import java.io.Serializable;
public record InventoryQueryRequest(SignedQuery identity,String materialCode) implements Serializable {private static final long serialVersionUID=1L;}
