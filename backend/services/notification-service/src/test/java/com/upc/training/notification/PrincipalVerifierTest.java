package com.upc.training.notification;
import com.fasterxml.jackson.databind.ObjectMapper;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.time.Instant;
import java.util.*;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
class PrincipalVerifierTest {
    @Test void signedUnicodeAccountIsAcceptedWithoutTrustingAnUnverifiedReplacement()throws Exception{String value=Base64.getUrlEncoder().withoutPadding().encodeToString(json.writeValueAsBytes(Map.of("username","张 操作员","role","OPERATOR","issuedAt",Instant.now().getEpochSecond(),"purpose","notifications.read")));assertThat(new PrincipalVerifier(secret,json).verify(value,sign(value)).username()).isEqualTo("张 操作员");}
    final String secret="s".repeat(64);final ObjectMapper json=new ObjectMapper();
    String claim(String role,long time)throws Exception{return Base64.getUrlEncoder().withoutPadding().encodeToString(json.writeValueAsBytes(Map.of("username","operator-a","role",role,"issuedAt",time,"purpose","notifications.read","nonce",UUID.randomUUID().toString())));}
    String sign(String data)throws Exception{var mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));}
    @Test void trustedSignatureBindsTheActualAccountAndRole()throws Exception{String value=claim("OPERATOR",Instant.now().getEpochSecond());var actor=new PrincipalVerifier(secret,json).verify(value,sign(value));assertThat(actor.username()).isEqualTo("operator-a");assertThat(actor.role()).isEqualTo("OPERATOR");}
    @Test void roleTamperingAndExpiredClaimsAreRejected()throws Exception{
        String original=claim("OPERATOR",Instant.now().getEpochSecond()),tampered=claim("ADMIN",Instant.now().getEpochSecond());
        assertThatThrownBy(()->new PrincipalVerifier(secret,json).verify(tampered,sign(original))).isInstanceOf(IllegalArgumentException.class);
        String expired=claim("OPERATOR",Instant.now().minusSeconds(120).getEpochSecond());assertThatThrownBy(()->new PrincipalVerifier(secret,json).verify(expired,sign(expired))).isInstanceOf(IllegalArgumentException.class);
    }
}
