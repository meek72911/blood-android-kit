package dev.blood.android.integration;

import android.app.NativeActivity;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Looper;
import dev.blood.android.data.DataServices;
import dev.blood.android.media.MediaDeviceService;
import local.family.vault.nativebridge.CoreServices;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.json.JSONObject;
import org.json.JSONException;

/** Combined adapter, not a launcher app. JNI request and poll are main-Activity-thread only. */
public class IntegratedActivity extends NativeActivity {
    private final Object transfer=new Object();
    private final ResponseQueue output=new ResponseQueue();
    private final RequestGate gate=new RequestGate();
    private CoreServices core;
    private MediaDeviceService media;
    private DataServices data;
    private volatile boolean destroyed,resumed;

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        core=new CoreServices(this);
        media=new MediaDeviceService(this,this::acceptResult);
        data=new DataServices(this);
    }
    @Override protected void onResume(){super.onResume();resumed=true;if(core!=null)core.onResume();if(media!=null)media.onResume();}
    @Override protected void onPause(){
        // Core.poll() deliberately only works while resumed. Drain completed replies before its onPause/onStop
        // can invalidate the internal mailbox; redact queued data before hiding the Activity.
        if(core!=null)for(int i=0;i<ResponseQueue.MAX_QUEUED;i++){byte[] b=core.poll();if(b==null)break;acceptResult(b);}
        synchronized(transfer){resumed=false;redactQueued();}
        if(core!=null)core.onPause();if(media!=null)media.onPause();if(data!=null)data.cancelPending();super.onPause();
    }
    @Override protected void onStop(){if(core!=null)core.onStop();super.onStop();}
    @Override protected void onDestroy(){
        synchronized(transfer){destroyed=true;resumed=false;gate.clear();output.close();}
        if(core!=null)core.onDestroy();if(media!=null)media.onDestroy();if(data!=null)data.close();
        super.onDestroy();
    }
    @Override public void onConfigurationChanged(Configuration c){super.onConfigurationChanged(c);if(core!=null)core.onConfigurationChanged(c);}
    @Override protected void onActivityResult(int code,int result,Intent intent){
        if(core!=null&&core.onActivityResult(code,result,intent))return;
        if(media!=null&&media.onActivityResult(code,result,intent))return;
        super.onActivityResult(code,result,intent);
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] grants){
        if(core!=null&&core.onRequestPermissionsResult(code,permissions,grants))return;
        super.onRequestPermissionsResult(code,permissions,grants);
    }
    // No unbounded Handler ingress. Native UI requests are synchronous to the host gate and service enqueue.
    public final void request(int op,byte[] bytes){
        if(Looper.myLooper()!=Looper.getMainLooper()||!Route.validRequest(bytes)||destroyed||!resumed)return;
        byte[] copy=bytes.clone();try{dispatch(op,copy);}finally{Arrays.fill(copy,(byte)0);}
    }
    private void dispatch(int op,byte[] bytes){
        String id="";boolean accepted=false;
        try{
            String utf8=StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString();
            JSONObject req=new JSONObject(utf8);
            id=req.optString("requestId","");if(!Route.validId(id))return;
            Route.Lane lane=Route.lane(op);
            synchronized(transfer){
                // Reserve one terminal response slot for every accepted call. When saturated reject ingress
                // without executing any module side effect; caller's documented deadline handles no reply.
                if(destroyed||!resumed||!TransferBudget.canReserve(output.size(),gate.pendingCount()))return;
                RequestGate.Decision decision=gate.begin(id,op,req.optString("targetRequestId",""));
                if(decision==RequestGate.Decision.DUPLICATE)return;
                if(decision!=RequestGate.Decision.ACCEPTED){reject(id,decision==RequestGate.Decision.INVALID?"invalid":"unavailable","Busy, unsupported opcode, exhausted IDs or no matching cancellation target.");return;}
                accepted=true;
            }
            boolean claimed;
            switch(lane){
                case CORE:core.request(op,bytes);claimed=true;break;
                case MEDIA:claimed=media.dispatch(op,bytes);break;
                case DATA:claimed=data.dispatch(op,utf8,s->acceptResult(s.getBytes(StandardCharsets.UTF_8)));break;
                default:claimed=false;
            }
            if(!claimed)completeError(id,"unavailable","Opcode not implemented by module.");
        }catch(JSONException|java.nio.charset.CharacterCodingException|RuntimeException invalid){if(accepted)completeError(id,"invalid","Invalid SDK request.");}
    }
    private static byte[] error(String id,String status,String message){
        try{
            JSONObject r=new JSONObject().put("requestId",id).put("kind","host_error").put("status",status).put("message",message).put("data",new JSONObject());
            return r.toString().getBytes(StandardCharsets.UTF_8);
        }catch(JSONException impossible){return null;}
    }
    // Called under transfer lock; consumes unreserved capacity only.
    private void reject(String id,String status,String message){
        if(TransferBudget.canReserve(output.size(),gate.pendingCount()))output.offer(error(id,status,message));
    }
    private void completeError(String id,String status,String message){acceptResult(error(id,status,message));}
    private static String resultId(byte[] bytes){
        try{return new JSONObject(new String(bytes,StandardCharsets.UTF_8)).optString("requestId","");}catch(JSONException e){return "";}
    }
    private static byte[] redacted(byte[] bytes){
        String id="",reason=RedactionReason.DEFAULT;
        try{
            JSONObject r=new JSONObject(new String(bytes,StandardCharsets.UTF_8));
            id=r.optString("requestId","");
            reason=RedactionReason.sanitized(r.optString("kind",""),r.optString("status",""),r.optString("message",""));
        }catch(JSONException ignored){}finally{Arrays.fill(bytes,(byte)0);}
        return Route.validId(id)?error(id,"unavailable",reason):null;
    }
    private void redactQueued(){
        int count=output.size();for(int i=0;i<count;i++){byte[] b=output.poll();if(b!=null)output.offer(redacted(b));}
    }
    private void acceptResult(byte[] bytes){
        if(Route.validResponse(bytes)){
            String id=resultId(bytes);
            synchronized(transfer){
                if(!destroyed&&Route.validId(id)&&gate.pending(id)){
                    byte[] deliver=resumed?bytes:redacted(bytes);
                    // Enqueue before releasing the reserved terminal slot. No other producer can reserve/offer while locked.
                    if(TransferBudget.hasReservedTerminal(output.size(),gate.pendingCount())&&output.offer(deliver)){gate.finish(id);return;}
                }
            }
        }
        if(bytes!=null)Arrays.fill(bytes,(byte)0);
    }
    public final byte[] poll(){
        if(destroyed||!resumed||Looper.myLooper()!=Looper.getMainLooper())return null;
        if(core!=null){byte[] incoming=core.poll();if(incoming!=null)acceptResult(incoming);}
        synchronized(transfer){return resumed?output.poll():null;}
    }
}
