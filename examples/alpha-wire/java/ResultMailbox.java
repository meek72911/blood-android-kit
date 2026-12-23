package local.family.vault.nativebridge;
import java.util.*;

/** Bounded single-consumer transport. Lock invalidates all older private results. */
final class ResultMailbox {
    static final int LIMIT=512*1024;
    private final ArrayDeque<byte[]> queued=new ArrayDeque<>();
    synchronized void put(byte[] data,boolean reset){
        if(data==null||data.length>LIMIT)throw new IllegalArgumentException("Event exceeds bound");
        if(reset)clear();
        while(queued.size()>=4)Arrays.fill(queued.removeFirst(),(byte)0);
        queued.add(data);
    }
    synchronized byte[] poll(){return queued.poll();}
    synchronized void clear(){while(!queued.isEmpty())Arrays.fill(queued.removeFirst(),(byte)0);}
}
