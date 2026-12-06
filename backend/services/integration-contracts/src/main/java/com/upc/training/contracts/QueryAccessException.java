package com.upc.training.contracts;
public class QueryAccessException extends Exception {
    private static final long serialVersionUID=1L;private final int code;
    public QueryAccessException(int code,String message){super(message);this.code=code;}
    public int getCode(){return code;}
}
