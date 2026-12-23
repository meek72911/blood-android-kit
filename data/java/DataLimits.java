package dev.blood.android.data;

import java.net.URI;
import java.net.SocketTimeoutException;
import java.io.*;
import java.util.function.LongSupplier;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicLong;

/** Pure Java request guard and cancellation gate; independently host-tested. */
public final class DataLimits {
    public static final int REQUEST_BYTES=4096, VALUE_BYTES=2048, MAX_BATCH=16,
        MAX_KEYS=100, MAX_RECORDS=10000, MAX_PREFS=128, MAX_CACHE=32, MAX_BODY=96*1024, MAX_DOWNLOAD=8*1024*1024, MAX_ACTIVE=16;
    private DataLimits(){}
    public static boolean id(String value){
        return value!=null && value.matches("[A-Za-z0-9_-]{1,64}");
    }
    public static boolean key(String value){ return id(value); }
    public static boolean text(String value, int maxBytes){
        if(value==null || value.length()>maxBytes) return false;
        // Do not allow malformed UTF-16 to silently become replacement bytes.
        for(int i=0;i<value.length();i++){
            char c=value.charAt(i);
            if(Character.isHighSurrogate(c)){
                if(++i==value.length() || !Character.isLowSurrogate(value.charAt(i)))return false;
            }else if(Character.isLowSurrogate(c))return false;
        }
        return value.getBytes(StandardCharsets.UTF_8).length<=maxBytes;
    }
    public static URI https(String value){
        if(!text(value,2048)) throw new IllegalArgumentException("invalid URL");
        URI u=URI.create(value);
        if(!"https".equalsIgnoreCase(u.getScheme()) || u.getHost()==null
            || u.getRawUserInfo()!=null || u.getRawFragment()!=null || u.getPort()==0 || u.getPort()>65535)
            throw new IllegalArgumentException("HTTPS URL without userinfo or fragment required");
        return u;
    }
    public static int timeout(int value){
        if(value<1000 || value>30000) throw new IllegalArgumentException("timeout must be 1000..30000 ms");
        return value;
    }
    public static int number(int value,int min,int max){
        if(value<min||value>max) throw new IllegalArgumentException("numeric limit");
        return value;
    }
    public static int checkedCount(int total,int next,int limit){
        if(total<0 || next<0 || limit<0 || total>limit || next>limit-total)
            throw new IllegalArgumentException("size limit exceeded");
        return total+next;
    }
    /** Bound bytes and deadline without allocating a full response. */
    public static int copyBounded(InputStream in,OutputStream out,int limit,long declared,long deadline,LongSupplier now,Token token)throws IOException{
        if(declared>limit)throw new IllegalArgumentException("size limit exceeded");
        int total=0;byte[] buffer=new byte[8192];
        for(;;){
            if(token.cancelled())throw new InterruptedIOException("cancelled");
            if(now.getAsLong()>=deadline)throw new SocketTimeoutException();
            int n=in.read(buffer);
            if(n<0)break;if(n==0)continue;
            total=checkedCount(total,n,limit);out.write(buffer,0,n);token.bytes(total);
        }
        if(declared>=0&&declared!=total)throw new IOException("truncated");
        if(token.cancelled())throw new InterruptedIOException("cancelled");
        if(now.getAsLong()>=deadline)throw new SocketTimeoutException();
        return total;
    }
    // Reserved positive Android JobScheduler IDs for this module only.
    public static int jobId(int value){
        return 0x424D0000+number(value,1,65535);
    }
    /** Cancellation only accepted before a commit gate. */
    public static final class Token{
        private int state=0; // 0 pending, 1 cancelled, 2 committing, 3 finished
        private final AtomicLong bytes=new AtomicLong();
        public synchronized boolean cancel(){ if(state!=0)return false;state=1;return true; }
        public synchronized boolean commit(){ if(state!=0)return false;state=2;return true; }
        public synchronized boolean cancelled(){return state==1;}
        public synchronized boolean finish(){ boolean cancelled=state==1;state=3;return cancelled;}
        public void bytes(long value){bytes.set(value);}
        public long bytes(){return bytes.get();}
    }
}
