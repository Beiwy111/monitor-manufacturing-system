package com.upc.computer.training.cache;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
@EnabledIfEnvironmentVariable(named="TRAINING_CACHE_LIVE",matches="1")
class MemcachedWireTest {
    @Test void actualMemcachedStoresDeletesAndExpiresBoundedJsonBytes()throws Exception{
        var client=new MemcachedBackend("127.0.0.1",21211);String key="mes-training-test:"+UUID.randomUUID();byte[] bytes="{\"label\":\"bom\"}".getBytes(StandardCharsets.UTF_8);
        client.set(key,bytes,30);assertThat(client.get(key)).isEqualTo(bytes);client.delete(key);assertThat(client.get(key)).isNull();
        client.set(key,bytes,1);long deadline=System.currentTimeMillis()+3500;
        while(client.get(key)!=null&&System.currentTimeMillis()<deadline)Thread.sleep(100);
        assertThat(client.get(key)).isNull();
    }
}
