package com.upc.computer.training.graph;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.time.Duration;
import static org.assertj.core.api.Assertions.*;
class GraphResponseBodyTest {
    @Test void aGraphThatSendsHeadersButStallsItsBodyCannotHoldTheRequestThread()throws Exception{
        var stalled=new InputStream(){volatile boolean closed;public synchronized int read()throws IOException{while(!closed){try{wait();}catch(InterruptedException ignored){}}throw new IOException("closed");}public synchronized void close(){closed=true;notifyAll();}};
        long start=System.nanoTime();assertThatThrownBy(()->GraphResponseBody.read(stalled,100,Duration.ofMillis(80))).isInstanceOf(IOException.class);assertThat(Duration.ofNanos(System.nanoTime()-start)).isLessThan(Duration.ofSeconds(2));
    }
    @Test void responseSizeIsBoundedBeforeJsonParsing()throws Exception{
        assertThat(GraphResponseBody.read(new ByteArrayInputStream(new byte[]{1,2}),2,Duration.ofSeconds(1))).hasSize(2);
        assertThatThrownBy(()->GraphResponseBody.read(new ByteArrayInputStream(new byte[]{1,2,3}),2,Duration.ofSeconds(1))).isInstanceOf(IOException.class);
    }
}
