package dev.blood.android.integration;
import java.util.ArrayDeque;
import java.util.Arrays;

/** Bounded transfer ownership. No payload is logged. The caller must close its data on lifecycle end. */
public final class ResponseQueue {
    public static final int MAX_QUEUED=16;
    private final ArrayDeque<byte[]> values=new ArrayDeque<>();
    private boolean closed;
    public synchronized boolean offer(byte[] value){
        if(closed||!Route.validResponse(value)||values.size()>=MAX_QUEUED){if(value!=null)Arrays.fill(value,(byte)0);return false;}
        values.addLast(value);return true;
    }
    public synchronized int size(){return values.size();}
    public synchronized byte[] poll(){return closed?null:values.pollFirst();}
    public synchronized void clear(){while(!values.isEmpty())Arrays.fill(values.removeFirst(),(byte)0);}
    public synchronized void close(){closed=true;clear();}
}
