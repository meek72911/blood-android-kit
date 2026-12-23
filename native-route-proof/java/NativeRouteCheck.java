package local.blood.sdk.diagnostic;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import dev.blood.android.integration.IntegratedActivity;

/** Optional isolated proof runner. Only run while diagnostic owns the host mailbox,
 * with no other requests or UI prompt pending. One bounded request at a time.
 * Calls are main-thread JNI; sleeps never block Android UI.
 */
public final class NativeRouteCheck {
    private final IntegratedActivity host;
    private final Handler main = new Handler(Looper.getMainLooper());
    private static long nextNonce=1;
    private boolean running;
    public interface Callback { void finished(int passedMask,String state,String detail); }
    public NativeRouteCheck(IntegratedActivity host){ this.host=host; }
    private static native int nativeStart(IntegratedActivity host,long nonce,int lane);
    private static native int nativePoll(IntegratedActivity host,long nonce,int lane);
    public void run(Callback callback){
        if(Looper.myLooper()!=Looper.getMainLooper())throw new IllegalStateException("main-thread only");
        if(running){callback.finished(0,"FAIL","native route already running");return;}
        if(host.isFinishing()||host.isDestroyed()||!host.hasWindowFocus()){callback.finished(0,"SKIP","requires resumed focused host");return;}
        running=true;
        long nonce=nextNonce++;
        runLane(callback,nonce,1,0);
    }
    private void runLane(Callback cb,long nonce,int lane,int mask){
        try{
            if(host.isFinishing()||host.isDestroyed()||!host.hasWindowFocus()){finish(cb,mask,"SKIP","host left foreground");return;}
            if(nativeStart(host,nonce,lane)!=1){finish(cb,mask,"FAIL","typed native request failed, lane "+lane);return;}
            long deadline=SystemClock.elapsedRealtime()+3500;
            waitReply(cb,nonce,lane,mask,deadline);
        }catch(UnsatisfiedLinkError e){finish(cb,mask,"NOT_IMPLEMENTED","roundtrip JNI symbols not included in current native library");}
        catch(RuntimeException e){finish(cb,mask,"FAIL","native route runner exception");}
    }
    private void waitReply(Callback cb,long nonce,int lane,int mask,long deadline){
        if(host.isFinishing()||host.isDestroyed()||!host.hasWindowFocus()){finish(cb,mask,"SKIP","host left foreground");return;}
        if(SystemClock.elapsedRealtime()>=deadline){finish(cb,mask,"FAIL","actual adapter reply timed out; lane "+lane);return;}
        int code;
        try{code=nativePoll(host,nonce,lane);}
        catch(UnsatisfiedLinkError e){finish(cb,mask,"NOT_IMPLEMENTED","roundtrip JNI symbols missing");return;}
        catch(RuntimeException e){finish(cb,mask,"FAIL","native poll exception");return;}
        if(code==0){main.postDelayed(()->waitReply(cb,nonce,lane,mask,deadline),25);return;}
        if(code!=1){finish(cb,mask,"FAIL","Blood typed decoder rejected actual adapter reply; lane "+lane);return;}
        int nextMask=mask|(1<<(lane-1));
        if(lane==3){finish(cb,nextMask,"SKIP","PARTIAL: actual Blood JNI→Java→Blood core/media/data replies decoded (mask 7); full NativeActivity lifecycle remains untested");return;}
        runLane(cb,nonce,lane+1,nextMask);
    }
    private void finish(Callback callback,int mask,String state,String detail){running=false;callback.finished(mask,state,detail);}
}
