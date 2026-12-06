package com.upc.training.contracts;
import org.junit.jupiter.api.Test;
import java.net.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
class RmiTransportTimeoutTest {
    @Test void anAcceptedButSilentPeerCannotHoldAnRmiSocketForever()throws Exception{
        var release=new CountDownLatch(1);var worker=Executors.newSingleThreadExecutor();
        try(var server=new ServerSocket(0,1,InetAddress.getLoopbackAddress())){
            worker.submit(()->{try(var accepted=server.accept()){release.await(5,TimeUnit.SECONDS);}catch(Exception ignored){}});
            try(var socket=new TimeoutRmiSocketFactory().createSocket(server.getInetAddress().getHostAddress(),server.getLocalPort())){
                long start=System.nanoTime();assertThatThrownBy(()->socket.getInputStream().read()).isInstanceOf(SocketTimeoutException.class);
                assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start)).isBetween(1000L,4000L);
            }
        }finally{release.countDown();worker.shutdownNow();}
    }
}
