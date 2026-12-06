package com.upc.computer.training.graph;
import java.io.*;
import java.time.Duration;
import java.util.concurrent.*;

/** HttpClient's InputStream handler completes on headers; bound body time separately. */
final class GraphResponseBody {
    private static final ExecutorService READERS=new ThreadPoolExecutor(0,4,10,TimeUnit.SECONDS,new SynchronousQueue<>(),task->{var thread=new Thread(task,"training-graph-body");thread.setDaemon(true);return thread;},new ThreadPoolExecutor.AbortPolicy());
    private GraphResponseBody() {}
    static byte[] read(InputStream input,int limit,Duration timeout)throws IOException{
        Future<byte[]> reading=null;
        try{
            reading=READERS.submit(()->input.readNBytes(limit+1));byte[] bytes=reading.get(timeout.toMillis(),TimeUnit.MILLISECONDS);
            if(bytes.length>limit)throw new IOException("Graph response exceeds budget");return bytes;
        }catch(TimeoutException timeoutReached){throw new IOException("Graph response body timeout",timeoutReached);}
        catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new IOException("Graph response interrupted",interrupted);}
        catch(ExecutionException failure){throw new IOException("Graph response unavailable",failure.getCause());}
        catch(RejectedExecutionException busy){throw new IOException("Graph response readers busy",busy);}
        finally{if(reading!=null&&!reading.isDone())reading.cancel(true);input.close();}
    }
}
