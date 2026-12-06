package com.upc.training.notification;
import com.fasterxml.jackson.databind.ObjectMapper;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
public class PrincipalVerifier {
    public record Principal(String username,String role){}
    private final String secret;private final ObjectMapper json;
    public PrincipalVerifier(String secret,ObjectMapper json){if(secret==null||secret.length()<32)throw new IllegalArgumentException("A private service secret is required");this.secret=secret;this.json=json;}
    public Principal verify(String encoded,String signature){
        try{
            if(encoded==null||encoded.length()>4096||signature==null||!signature.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Missing service identity");
            var mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
            if(!MessageDigest.isEqual(mac.doFinal(encoded.getBytes(StandardCharsets.UTF_8)),HexFormat.of().parseHex(signature)))throw new IllegalArgumentException("Invalid service signature");
            var claim=json.readTree(Base64.getUrlDecoder().decode(encoded));long issued=claim.path("issuedAt").asLong(0),now=Instant.now().getEpochSecond();
            String username=claim.path("username").asText(""),role=claim.path("role").asText("");
            if(now-issued>30||issued-now>5||!claim.path("purpose").asText().equals("notifications.read")||!com.upc.training.contracts.AccountNames.valid(username)||!Set.of("ADMIN","PLANNER","MANAGER","OPERATOR","QC","WAREHOUSE","ORDER","PURCHASER","DEVICE","SERVICE","COST").contains(role))throw new IllegalArgumentException("Expired or invalid service identity");
            return new Principal(username,role);
        }catch(IllegalArgumentException e){throw e;}catch(Exception e){throw new IllegalArgumentException("Invalid service identity",e);}
    }
}
