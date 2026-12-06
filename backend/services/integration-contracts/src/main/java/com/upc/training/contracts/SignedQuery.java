package com.upc.training.contracts;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
public record SignedQuery(long userId,String username,String role,long issuedAt,String nonce,String purpose,String argumentsHash,String traceId,String signature) implements Serializable {
    private static final long serialVersionUID=1L;
    public static SignedQuery issue(long id,String username,String role,String purpose,String arguments,String trace,String secret){
        if(trace==null||!trace.matches("[0-9a-f]{32}"))trace=UUID.randomUUID().toString().replace("-","");
        var query=new SignedQuery(id,username,role,Instant.now().getEpochSecond(),UUID.randomUUID().toString(),purpose,hash(arguments),trace,"");
        return new SignedQuery(id,username,role,query.issuedAt(),query.nonce(),purpose,query.argumentsHash(),trace,mac(secret,query.canonical()));
    }
    public void verify(String secret,String expectedPurpose,String arguments){
        long now=Instant.now().getEpochSecond();
        if(userId<=0||!AccountNames.valid(username)||role==null||!role.matches("[A-Z_]{2,30}")||nonce==null||!nonce.matches("[0-9a-f-]{36}")||traceId==null||!traceId.matches("[0-9a-f]{32}")||now-issuedAt>30||issuedAt-now>5||!Objects.equals(purpose,expectedPurpose)||!Objects.equals(argumentsHash,hash(arguments))||signature==null||!signature.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Invalid or expired query authority");
        if(!MessageDigest.isEqual(HexFormat.of().parseHex(mac(secret,canonical())),HexFormat.of().parseHex(signature)))throw new IllegalArgumentException("Invalid query signature");
    }
    private String canonical(){return userId+"\n"+username+"\n"+role+"\n"+issuedAt+"\n"+nonce+"\n"+purpose+"\n"+argumentsHash+"\n"+traceId;}
    private static String hash(String value){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest((value==null?"":value).getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
    private static String mac(String secret,String value){
        if(secret==null||secret.length()<32)throw new IllegalArgumentException("Private service secret required");
        try{var mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}
    }
}
