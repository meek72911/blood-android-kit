package dev.blood.android.data;
import android.app.Activity;
import android.app.KeyguardManager;
import android.os.Handler;
import android.os.Looper;
import org.json.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
/**
 * Optional explicit opt-in adapter for typed Blood requests 221-227. Host must dispatch from
 * a foreground user action, register with its existing request fence, and call onPause/close.
 * Never registered by the one-click diagnostic. No upload, bearer token, or cloud account crosses JSON.
 */
public final class ExtendedBridge implements AutoCloseable{
 private final Activity activity;private final Handler main=new Handler(Looper.getMainLooper());
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private boolean busy,closed;private long generation;
 private final Map<String,ExtendedRecords> open=new HashMap<>();
 public ExtendedBridge(Activity a){activity=a;}
 public synchronized void onPause(){generation++;}
 public synchronized void close(){closed=true;generation++;worker.shutdownNow();}
 private boolean foreground(){KeyguardManager k=activity.getSystemService(KeyguardManager.class);return activity.hasWindowFocus()&&!activity.isFinishing()&&k!=null&&!k.isDeviceLocked();}
 private static String kind(int op){return new String[]{"wss_binary","https_retry","http_resume","record_create","record_read","record_rotate","record_revoke"}[op-221];}
 private static byte[] b64(JSONObject q,String name,int cap)throws Exception{String v=q.getString(name);if(v.length()>((cap+2)/3)*4)throw new IllegalArgumentException();byte[] b=Base64.getDecoder().decode(v);if(b.length>cap)throw new IllegalArgumentException();return b;}
 private static String reply(String id,int op,String status,String handle,byte[] body,int code){
   try{return new JSONObject().put("requestId",id).put("kind",kind(op)).put("status",status).put("message","").put("data",new JSONObject().put("handle",handle).put("bodyBase64",Base64.getEncoder().encodeToString(body)).put("byteCount",body.length).put("httpCode",code)).toString();}catch(JSONException e){throw new IllegalStateException(e);}
 }
 public synchronized boolean dispatch(int op,String raw,Consumer<String> sink){
   if(op<221||op>227)return false;
   if(Looper.myLooper()!=Looper.getMainLooper()||raw==null||raw.getBytes(StandardCharsets.UTF_8).length>4096)return false;
   final JSONObject q;final String id;
   try{q=new JSONObject(raw);id=q.getString("requestId");if(!id.matches("[A-Za-z0-9_-]{1,64}"))return false;}catch(Exception e){return false;}
   if(closed||busy||!foreground()){sink.accept(reply(id,op,"unavailable","",new byte[0],0));return true;}
   busy=true;long gen=generation;
   worker.execute(()->{
      String status="ok",handle="";byte[] body=new byte[0];int code=0;
      try{
         switch(op){
            case 221:body=DataExtended.websocket(q.getString("url"),q.getInt("timeoutMs"),b64(q,"bodyBase64",2048));break;
            case 222:{DataExtended.Response r=DataExtended.get(q.getString("url"),q.getInt("timeoutMs"),q.getInt("retries"),null);body=r.body;code=r.status;break;}
            case 223:body=DataExtended.resumeBounded(q.getString("url"),q.getInt("timeoutMs"),b64(q,"bodyBase64",2048),q.getString("etag"),q.getString("sha256"),DataExtendedPolicy.MAX);break;
            case 224:{if(open.size()>=16)throw new IllegalArgumentException("scope limit");handle=UUID.randomUUID().toString();ExtendedRecords r=new ExtendedRecords(activity,handle);byte[] plain=b64(q,"bodyBase64",2048);try{r.create(plain);open.put(handle,r);}finally{Arrays.fill(plain,(byte)0);}break;}
            default:{
              handle=q.getString("handle");ExtendedRecords r=open.get(handle);if(r==null)throw new SecurityException("only scoped session handles");
              if(op==225)body=r.read();else if(op==226)r.rotate();else{r.revoke();open.remove(handle);}break;
            }
         }
         if(body.length>DataExtendedPolicy.MAX)throw new IOExceptionLimit();
      }catch(SecurityException e){status="denied";handle="";Arrays.fill(body,(byte)0);body=new byte[0];}
       catch(Exception e){status="error";handle="";Arrays.fill(body,(byte)0);body=new byte[0];}
      final String s=status,h=handle;final byte[] b=body;final int c=code;
      main.post(()->{synchronized(ExtendedBridge.this){busy=false;try{if(closed)return;if(gen!=generation||!foreground()){sink.accept(reply(id,op,"cancelled","",new byte[0],0));return;}sink.accept(reply(id,op,s,h,b,c));}finally{Arrays.fill(b,(byte)0);}}});
   });return true;
 }
 private static final class IOExceptionLimit extends Exception{}
}
