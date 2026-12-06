package com.upc.computer.training.datasource;
public final class ReadRoute implements AutoCloseable {
    private static final ThreadLocal<String> ROUTE=new ThreadLocal<>();private final String previous;
    private ReadRoute(String value){previous=ROUTE.get();ROUTE.set(value);}
    public static String current(){return ROUTE.get()==null?"primary":ROUTE.get();}
    static ReadRoute use(String value){return new ReadRoute(value);}
    public void close(){if(previous==null)ROUTE.remove();else ROUTE.set(previous);}
}
