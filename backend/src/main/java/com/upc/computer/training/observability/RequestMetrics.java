package com.upc.computer.training.observability;
import java.util.*;
import java.util.concurrent.atomic.*;
/** Fixed-size latency window; never retain request text, credentials, IDs or SQL. */
public final class RequestMetrics {
    private final AtomicLong requests=new AtomicLong(),errors=new AtomicLong(),totalNanos=new AtomicLong();
    private final AtomicLongArray recent=new AtomicLongArray(1024);
    public void record(String path,int businessOrHttpCode,long nanos){long index=requests.getAndIncrement();recent.set((int)(index%1024),nanos);totalNanos.addAndGet(nanos);if(businessOrHttpCode>=400)errors.incrementAndGet();}
    public Map<String,Object> snapshot(){long count=requests.get();int size=(int)Math.min(count,1024);long[] values=new long[size];for(int i=0;i<size;i++)values[i]=recent.get(i);Arrays.sort(values);var result=new LinkedHashMap<String,Object>();result.put("requests",count);result.put("errors",errors.get());result.put("errorRate",count==0?0:(double)errors.get()/count);result.put("meanMs",count==0?0:totalNanos.get()/1e6/count);result.put("p95Ms",size==0?0:values[Math.max(0,(int)Math.ceil(size*.95)-1)]/1e6);result.put("latencySamples",size);result.put("scope","current MES instance, latest 1024 completed requests for p95");return result;}
}
