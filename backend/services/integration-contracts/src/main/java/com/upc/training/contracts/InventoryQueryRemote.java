package com.upc.training.contracts;
import java.rmi.Remote;
import java.rmi.RemoteException;
public interface InventoryQueryRemote extends Remote {InventoryQueryResult query(InventoryQueryRequest request)throws RemoteException,QueryAccessException;}
