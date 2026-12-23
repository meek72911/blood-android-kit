package local.family.vault.nativebridge;
import java.io.*;

/** Pure bound and exactly-once terminal state for read/write streams. */
public final class StreamBudget {
    private final long max;private long total;private boolean finished,aborted;
    public StreamBudget(long limit){if(limit<1||limit>CoreContract.MAX_STREAM_BYTES)throw new IllegalArgumentException();max=limit;}
    public long remaining(){return max-total;}
    public long total(){return total;}
    public void reserve(int count)throws IOException{if(finished||aborted||count<0||count>remaining())throw new IOException("Stream limit or terminal state");total+=count;}
    public void finish()throws IOException{if(finished||aborted)throw new IOException("Stream already terminal");finished=true;}
    public void abort(){aborted=true;}
    public boolean terminal(){return finished||aborted;}
}
