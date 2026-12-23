package local.family.vault.nativebridge;
import java.util.*;

/** Bounded reply transport with explicit backpressure: no silent terminal reply eviction. */
final class CoreMailbox {
    private final ArrayDeque<byte[]> queue=new ArrayDeque<>();
    synchronized boolean offer(byte[] bytes){
        if(bytes==null||bytes.length>CoreContract.MAX_EVENT)throw new IllegalArgumentException("Event bound");
        if(queue.size()>=8)return false;
        queue.add(bytes);return true;
    }
    synchronized byte[] poll(){return queue.poll();}
    synchronized void clear(){while(!queue.isEmpty())Arrays.fill(queue.removeFirst(),(byte)0);}
}
