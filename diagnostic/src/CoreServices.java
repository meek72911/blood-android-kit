package local.family.vault.nativebridge;

import android.app.Activity;
import android.content.*;
import android.content.pm.*;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.*;
import org.json.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Reusable main-thread Android SDK dispatcher. No Family Vault profile, UI or storage model.
 * Native callers pass bounded UTF-8 JSON and receive opaque IDs, never raw URIs/keys/FDs.
 */
public final class CoreServices {
    private static final int PICK_BASE=7100,AUTH_BASE=8200;
    private static final byte[] DEMO="BLOOD-ANDROID-CORE-SYNTHETIC".getBytes(StandardCharsets.UTF_8);
    private final Activity activity;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService workers=new ThreadPoolExecutor(0,2,30,TimeUnit.SECONDS,new SynchronousQueue<Runnable>());
    private final CoreMailbox mailbox=new CoreMailbox();
    private final AtomicInteger queuedRequests=new AtomicInteger();
    private final AtomicBoolean queuedOverflow=new AtomicBoolean();
    private final Presence presence;
    private final SessionWindow authSession=new SessionWindow();
    private final RequestFence externalCodes=new RequestFence(PICK_BASE,1000);
    private final ScopedHandles<CoreSaf.Resource> handles=new ScopedHandles<>(CoreContract.MAX_HANDLES);
    private final Map<String,ProviderStream> streams=new LinkedHashMap<>();
    private final String instanceId=UUID.randomUUID().toString();
    private volatile int epoch=1;
    private int configurationEpoch=1;
    private volatile boolean resumed,disposed;
    private boolean authReady,overflowing;
    private long authAt;
    private Pending pending;
    private final Runnable authExpiry=()->{authSession.clear();};
    private final BroadcastReceiver screenOff=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){if(Intent.ACTION_SCREEN_OFF.equals(i.getAction()))invalidate("Device locked.");}
    };
    static final class Pending {
        final String id,kind;final int epoch;boolean external;
        final CancellationSignal signal=new CancellationSignal();
        volatile boolean cancelled;
        Runnable deferred;
        Runnable discard;
        ProviderStream stream;
        String permission;
        boolean multiple,writable;
        int op,code;
        Pending(String id,String kind,int epoch){this.id=id;this.kind=kind;this.epoch=epoch;}
    }
    private interface Outcome {void apply()throws Exception;default void discard(){}}
    private interface Job {Outcome run(Pending p)throws Exception;}
    public CoreServices(Activity activity){
        this.activity=Objects.requireNonNull(activity);presence=new Presence(activity,main,AUTH_BASE);
        if(Build.VERSION.SDK_INT>=33)activity.registerReceiver(screenOff,new IntentFilter(Intent.ACTION_SCREEN_OFF),Context.RECEIVER_NOT_EXPORTED);
        else activity.registerReceiver(screenOff,new IntentFilter(Intent.ACTION_SCREEN_OFF));
    }
    public void onResume(){
        resumed=true;
        if(authReady){finishAuth();return;}
        if(authSession.active()&&(!authSession.enter(SystemClock.elapsedRealtime())||!presence.notLocked()))authSession.clear();
        Pending p=pending;if(p!=null&&p.deferred!=null){
            Runnable r=p.deferred;p.deferred=null;p.discard=null;r.run();
        }
    }
    public void onPause(){resumed=false;}
    public void onStop(){
        // System-controlled permission/picker/presence UI is the only allowed temporary leave.
        if(pending!=null&&pending.external){
            if(authSession.active())authSession.leave(SystemClock.elapsedRealtime(),true);
        }else invalidate("Activity left foreground; transient resources released.");
    }
    public void onConfigurationChanged(Configuration ignored){configurationEpoch++;}
    public void onDestroy(){
        disposed=true;invalidate("Activity destroyed.");mailbox.clear();
        activity.unregisterReceiver(screenOff);workers.shutdown();main.removeCallbacks(authExpiry);
    }
    public void request(int op,byte[] raw){
        final int submitted=epoch;
        if(queuedRequests.incrementAndGet()>16){
            queuedRequests.decrementAndGet();
            if(queuedOverflow.compareAndSet(false,true))main.post(()->{
                queuedOverflow.set(false);if(disposed)return;
                boolean wasResumed=resumed;invalidate("Dispatch queue overflow.");resumed=wasResumed;
                mailbox.clear();emit("core-overflow","lifecycle","error","Dispatch queue overflow. Reset pending requests and handles.",blank());
            });
            return;
        }
        byte[] copy=raw!=null&&raw.length<=CoreContract.MAX_REQUEST?raw.clone():null;
        if(!main.post(()->{
            String id="";
            try{
                if(disposed)return;
                if(copy==null){emit("","error","invalid","Request exceeds transport bound.",blank());return;}
                JSONObject q=new JSONObject(new String(copy,StandardCharsets.UTF_8));id=q.getString("requestId");
                if(!CoreContract.validId(id))throw new IOException("Invalid ID");
                if(submitted!=epoch&&op!=5){emit(id,"error","cancelled","Request belongs to an earlier lifecycle epoch.",blank());return;}
                dispatch(id,op,q);
            }catch(Exception e){if(!disposed)emit(CoreContract.validId(id)?id:"","error","invalid","Invalid request or argument.",blank());}
            finally{if(copy!=null)Arrays.fill(copy,(byte)0);queuedRequests.decrementAndGet();}
        })){if(copy!=null)Arrays.fill(copy,(byte)0);queuedRequests.decrementAndGet();}
    }
    public byte[] poll(){return resumed&&!disposed?mailbox.poll():null;}
    public boolean onActivityResult(int request,int result,Intent data){
        if(presence.activityResult(request,result))return true;
        if(!externalCodes.owns(request))return false;
        Pending p=pending;
        if(p==null||p.code!=request||p.op<14||p.op>16||!externalCodes.accept(request))return true;
        p.external=true;
        if(result!=Activity.RESULT_OK){deferOrRun(p,()->finish(p,"cancelled","Selection canceled.",blank()));return true;}
        final int required=p.op==15?Intent.FLAG_GRANT_WRITE_URI_PERMISSION:Intent.FLAG_GRANT_READ_URI_PERMISSION|(p.op==16&&p.writable?Intent.FLAG_GRANT_WRITE_URI_PERMISSION:0);
        final List<Uri> selection;
        try{selection=CoreSaf.parseSelection(activity,data,p.multiple,required);}
        catch(IOException|RuntimeException e){deferOrRun(p,()->finish(p,"denied","No valid provider grant.",blank()));return true;}
        deferOrRun(p,()->{
            p.external=false;
            final boolean isFolder=p.op==16,created=p.op==15;
            work(p,task->{
                List<CoreSaf.Resource> resultSet=new ArrayList<>();
                for(Uri uri:selection){
                    if(task.cancelled||task.signal.isCanceled())throw new IOException("Canceled");
                    resultSet.add(CoreSaf.inspect(activity,uri,isFolder,created||p.writable,created,task.signal));
                }
                return ()->publishResources(task,resultSet,null);
            });
        });
        return true;
    }
    public boolean onRequestPermissionsResult(int request,String[] permissions,int[] grants){
        if(!externalCodes.owns(request))return false;
        Pending p=pending;
        if(p==null||p.code!=request||p.op!=13||!externalCodes.accept(request))return true;
        deferOrRun(p,()->finish(p,permissionGranted(p.permission)?"ok":"denied",
            permissionGranted(p.permission)?"Permission granted.":"Permission not granted.",permissionData(p.permission)));
        return true;
    }
    private void deferOrRun(Pending p,Runnable action){
        if(pending!=p||p.epoch!=epoch)return;
        if(resumed)action.run();else p.deferred=action;
    }
    private JSONObject blank(){
        try{return new JSONObject()
            .put("displayName","").put("mime","").put("size",0).put("handle","")
            .put("canAuthenticate",presence.secure()).put("canPick",true).put("canKey",Build.VERSION.SDK_INT>=30)
            .put("keyRoundtrip",false).put("sha256","").put("byteCount",0)
            .put("instanceId",instanceId).put("epoch",epoch).put("configurationEpoch",configurationEpoch).put("sdk",Build.VERSION.SDK_INT)
            .put("resumed",resumed).put("authenticated",authenticated()).put("permission","").put("granted",false).put("declared",false)
            .put("shouldShowRationale",false).put("items",new JSONArray()).put("stream","").put("base64","").put("eof",false);}
        catch(JSONException e){throw new AssertionError(e);}
    }
    private static JSONObject put(JSONObject o,String k,Object v){try{return o.put(k,v);}catch(JSONException e){throw new AssertionError(e);}}
    private void emit(String id,String kind,String status,String message,JSONObject data){
        if(disposed)return;
        try{
            byte[] raw=new JSONObject().put("requestId",id).put("kind",kind).put("status",status).put("message",message).put("data",data).toString().getBytes(StandardCharsets.UTF_8);
            if(raw.length>CoreContract.MAX_EVENT){Arrays.fill(raw,(byte)0);raw=new JSONObject().put("requestId",id).put("kind","error").put("status","error").put("message","Result exceeds event bound.").put("data",blank()).toString().getBytes(StandardCharsets.UTF_8);}
            if(!mailbox.offer(raw)){
                Arrays.fill(raw,(byte)0);
                if(!overflowing){
                    // Overflow invalidates all outstanding capabilities/requests. Consumers
                    // must observe the new epoch on this explicit lifecycle error.
                    overflowing=true;boolean wasResumed=resumed;
                    invalidate("Reply queue overflow; resources invalidated.");resumed=wasResumed;
                    mailbox.clear();emit(id,"lifecycle","error","Reply queue overflow. Reset pending requests and handles.",blank());overflowing=false;
                }
            }
        }catch(JSONException|IllegalArgumentException ignored){}
    }
    private boolean authenticated(){return resumed&&authSession.valid(SystemClock.elapsedRealtime())&&presence.notLocked();}
    private void finish(Pending p,String status,String message,JSONObject data){
        if(pending!=p||p.epoch!=epoch)return;
        pending=null;externalCodes.cancel();p.deferred=null;p.discard=null;
        emit(p.id,p.kind,status,message,data);
    }
    private Pending begin(String id,String kind,int op){
        if(pending!=null){emit(id,"error","error","Another request is pending.",blank());return null;}
        if(!resumed){emit(id,"error","unavailable","Activity not in foreground.",blank());return null;}
        Pending p=new Pending(id,kind,epoch);p.op=op;pending=p;return p;
    }
    private void dispatch(String id,int op,JSONObject q)throws Exception{
        if(pending!=null&&pending.id.equals(id)){emit(id,"error","invalid","Request ID already pending.",blank());return;}
        if(op==1||op==11){emit(id,op==1?"capabilities":"lifecycle","ok","API capability declarations; runtime support requires device test.",blank());return;}
        if(op==12){checkPermission(id,q.getString("permission"));return;}
        if(op==5){
            if(pending!=null&&pending.id.equals(q.optString("targetRequestId",""))){cancelPending("Cancelled; incomplete provider files must not be relied upon.");emit(id,"cancel","ok","Cancellation requested.",blank());}
            else emit(id,"cancel","invalid","No matching request.",blank());return;
        }
        if(op==2){Pending p=begin(id,"presence",op);if(p==null)return;if(!presence.secure()){finish(p,"unavailable","Secure device lock unavailable.",blank());return;}
            p.external=true;presence.request(ok->{if(pending!=p)return;if(!ok){deferOrRun(p,()->finish(p,"not_authenticated","Authentication not confirmed.",blank()));return;}
                authReady=true;authAt=SystemClock.elapsedRealtime();if(resumed)finishAuth();});return;}
        if(op==4){Pending p=begin(id,"crypto",op);if(p==null)return;if(!authenticated()){finish(p,"not_authenticated","Authenticate first.",blank());return;}
            work(p,task->{boolean ok=keyRoundtrip();return ()->{if(!authenticated())finish(task,"not_authenticated","Authentication expired.",blank());else finish(task,ok?"ok":"error",ok?"Synthetic key round-trip passed.":"Round-trip mismatch.",put(blank(),"keyRoundtrip",ok));};});return;}
        if(op==13){requestPermission(id,q.getString("permission"));return;}
        if(op==14||op==15||op==16){pick(id,op,q);return;}
        if(op==17){folderList(id,q.getString("handle"));return;}
        if(op==18){closeHandle(id,q.getString("handle"));return;}
        if(op==19){createChild(id,q);return;}
        if(op==20||op==22){openStream(id,op,q.getString("handle"));return;}
        if(op==21||op==23){transfer(id,op,q);return;}
        if(op==24){closeStream(id,q.getString("stream"));return;}
        emit(id,"error","invalid","Unsupported core operation.",blank());
    }
    private void finishAuth(){
        Pending p=pending;if(!authReady||!resumed||p==null||p.op!=2)return;
        authReady=false;if(SystemClock.elapsedRealtime()-authAt>15000||!presence.notLocked()){finish(p,"not_authenticated","Authentication expired.",blank());return;}
        authSession.begin(authAt);main.removeCallbacks(authExpiry);main.postDelayed(authExpiry,authSession.remaining(SystemClock.elapsedRealtime()));
        finish(p,"ok","Presence confirmed.",blank());
    }
    private boolean manifestDeclared(String full){
        if(full==null)return false;
        try{PackageInfo info=activity.getPackageManager().getPackageInfo(activity.getPackageName(),PackageManager.GET_PERMISSIONS);
            if(info.requestedPermissions!=null)for(String p:info.requestedPermissions)if(full.equals(p))return true;
        }catch(PackageManager.NameNotFoundException ignored){}
        return false;
    }
    private boolean permissionGranted(String full){return full!=null&&activity.checkSelfPermission(full)==PackageManager.PERMISSION_GRANTED;}
    private JSONObject permissionData(String full){
        return put(put(put(put(blank(),"permission",full==null?"":full),"granted",permissionGranted(full)),
            "declared",manifestDeclared(full)),"shouldShowRationale",full!=null&&!permissionGranted(full)&&activity.shouldShowRequestPermissionRationale(full));
    }
    private void checkPermission(String id,String key){
        String full=CoreContract.permission(key,Build.VERSION.SDK_INT);
        if(!CoreContract.supportedPermissionKey(key)){emit(id,"permission","invalid","Permission not in SDK allowlist.",blank());return;}
        if(full==null){emit(id,"permission","unavailable","Permission unsupported on this API level.",blank());return;}
        if(!manifestDeclared(full)){emit(id,"permission","unavailable","Permission not declared by host app.",permissionData(full));return;}
        emit(id,"permission",permissionGranted(full)?"ok":"denied",permissionGranted(full)?"Granted.":"Not granted.",permissionData(full));
    }
    private void requestPermission(String id,String key){
        String full=CoreContract.permission(key,Build.VERSION.SDK_INT);
        if(full==null||!manifestDeclared(full)||permissionGranted(full)){checkPermission(id,key);return;}
        Pending p=begin(id,"permission",13);if(p==null)return;
        if(!streams.isEmpty()){finish(p,"invalid","Close active streams before permission UI.",blank());return;}
        p.permission=full;p.external=true;
        try{p.code=externalCodes.start();activity.requestPermissions(new String[]{full},p.code);}
        catch(RuntimeException e){finish(p,"unavailable","Runtime permission request unavailable.",permissionData(full));}
    }
    private void pick(String id,int op,JSONObject q)throws JSONException{
        Pending p=begin(id,op==16?"folder":"document",op);if(p==null)return;
        if(!streams.isEmpty()){finish(p,"invalid","Close active streams before picker.",blank());return;}
        Intent intent;
        if(op==14){String mime=q.optString("mime","*/*");if(!CoreContract.validMime(mime)){finish(p,"invalid","Invalid MIME type.",blank());return;}
            p.multiple=q.optBoolean("multiple",false);intent=CoreSaf.open(mime,p.multiple);}
        else if(op==15){String mime=q.optString("mime",""),name=q.optString("displayName","");
            if(!CoreContract.validMime(mime)||mime.contains("*")||!CoreContract.validName(name)){finish(p,"invalid","Invalid name or MIME.",blank());return;}
            p.writable=true;intent=CoreSaf.create(mime,name);}
        else{p.writable=q.optBoolean("writable",false);intent=CoreSaf.folder(p.writable);}
        p.external=true;try{p.code=externalCodes.start();activity.startActivityForResult(intent,p.code);}
        catch(RuntimeException e){finish(p,"unavailable","System document picker unavailable.",blank());}
    }
    private JSONObject item(ScopedHandles.Entry<CoreSaf.Resource> e){
        CoreSaf.Resource r=e.value;
        return put(put(put(put(put(put(new JSONObject(),"handle",e.id),"displayName",r.name),"mime",r.mime),"size",r.size),"folder",r.folder),"writable",r.writable);
    }
    private void publishResources(Pending p,List<CoreSaf.Resource> list,String parent){
        if(list.size()>handles.available()){finish(p,"error","Close older handles before selecting more documents.",blank());return;}
        JSONArray items=new JSONArray();List<String> added=new ArrayList<>();
        try{
            for(CoreSaf.Resource r:list){ScopedHandles.Entry<CoreSaf.Resource> e=handles.add(r,r.folder?ScopedHandles.Mode.FOLDER:r.created?ScopedHandles.Mode.CREATED_WRITE:ScopedHandles.Mode.READ,r.writable,parent);added.add(e.id);items.put(item(e));}
            JSONObject data=put(blank(),"items",items);
            if(list.size()==1){JSONObject first=items.getJSONObject(0);put(put(put(put(data,"handle",first.getString("handle")),"displayName",first.getString("displayName")),"mime",first.getString("mime")),"size",first.getLong("size"));}
            finish(p,"ok","Scoped handle(s) available until closed or lifecycle invalidation.",data);
        }catch(Exception failure){for(String id:added)handles.close(id);finish(p,"error","Unable to register scoped handles.",blank());}
    }
    private void folderList(String id,String handle){
        Pending p=begin(id,"folder",17);if(p==null)return;
        ScopedHandles.Entry<CoreSaf.Resource> e=handles.get(handle);
        if(e==null||e.mode!=ScopedHandles.Mode.FOLDER){finish(p,"denied","Unknown folder handle.",blank());return;}
        int limit=Math.min(handles.available(),CoreContract.MAX_CHILDREN);
        if(limit==0){finish(p,"error","Close older handles.",blank());return;}
        work(p,task->{List<CoreSaf.Resource> rows=CoreSaf.list(activity,e.value,task.signal,limit);return ()->publishResources(task,rows,e.id);});
    }
    private void createChild(String id,JSONObject q){
        Pending p=begin(id,"document",19);if(p==null)return;
        ScopedHandles.Entry<CoreSaf.Resource> e=handles.get(q.optString("handle",""));
        String name=q.optString("displayName",""),mime=q.optString("mime","");
        if(e==null||e.mode!=ScopedHandles.Mode.FOLDER||!e.writable){finish(p,"denied","Writable folder grant required.",blank());return;}
        if(!CoreContract.validName(name)||!CoreContract.validMime(mime)||mime.contains("*")){finish(p,"invalid","Invalid child name/MIME.",blank());return;}
        if(handles.available()<1){finish(p,"error","Close older handles.",blank());return;}
        work(p,task->{if(task.cancelled||task.signal.isCanceled())throw new IOException("Canceled");CoreSaf.Resource r=CoreSaf.createChild(activity,e.value,mime,name);return ()->publishResources(task,Collections.singletonList(r),e.id);});
    }
    private void closeHandle(String id,String handle){
        Pending p=begin(id,"handle",18);if(p==null)return;
        for(ProviderStream stream:streams.values())if(handles.isDescendantOrSelf(stream.owner,handle)){finish(p,"invalid","Close associated streams first.",blank());return;}
        finish(p,handles.close(handle)?"ok":"denied","Local handle released; no OS persistable grant was acquired.",blank());
    }
    private void openStream(String id,int op,String handle){
        Pending p=begin(id,"stream",op);if(p==null)return;
        if(streams.size()>=CoreContract.MAX_STREAMS){finish(p,"error","Close active streams first.",blank());return;}
        boolean writing=op==22;
        ScopedHandles.Entry<CoreSaf.Resource> e=writing?handles.consumeWrite(handle):handles.get(handle);
        if(e==null||e.mode==ScopedHandles.Mode.FOLDER||(!writing&&e.mode!=ScopedHandles.Mode.READ)){
            finish(p,"denied","A valid explicit read or fresh create handle is required.",blank());return;
        }
        int permission=writing?Intent.FLAG_GRANT_WRITE_URI_PERMISSION:Intent.FLAG_GRANT_READ_URI_PERMISSION;
        if(!CoreSaf.grant(activity,e.value.anchor,permission)){finish(p,"denied","Provider grant expired.",blank());return;}
        work(p,task->{
            if(task.cancelled||task.signal.isCanceled())throw new IOException("Canceled");
            ProviderStream resource=new ProviderStream(activity.getContentResolver(),handle,e.value.uri,writing,task.signal);
            return new Outcome(){
                public void apply(){String sid=UUID.randomUUID().toString();streams.put(sid,resource);finish(task,"ok","Stream opened. Close it explicitly.",put(blank(),"stream",sid));}
                public void discard(){resource.abort();}
            };
        });
    }
    private void transfer(String id,int op,JSONObject q){
        Pending p=begin(id,"stream",op);if(p==null)return;
        String sid=q.optString("stream","");ProviderStream stream=streams.get(sid);
        if(stream==null||stream.writable!=(op==23)){finish(p,"denied","Unknown stream or wrong mode.",blank());return;}
        p.stream=stream;
        if(op==21){
            int count=q.optInt("bytes",0);if(count<1||count>CoreContract.READ_CHUNK){finish(p,"invalid","Read chunk out of bounds.",blank());return;}
            work(p,task->{byte[] raw=stream.read(count);String encoded;try{encoded=Base64.getEncoder().encodeToString(raw);}finally{Arrays.fill(raw,(byte)0);}
                return ()->finish(task,"ok","Read chunk.",put(put(put(put(blank(),"stream",sid),"base64",encoded),"byteCount",stream.total()),"eof",stream.eof()));});
        }else{
            String encoded=q.optString("base64","");
            if(encoded.length()<4||encoded.length()>2732){finish(p,"invalid","Write chunk out of bounds.",blank());return;}
            byte[] bytes;try{bytes=Base64.getDecoder().decode(encoded);}catch(IllegalArgumentException e){finish(p,"invalid","Invalid Base64.",blank());return;}
            if(bytes.length<1||bytes.length>CoreContract.WRITE_CHUNK||!Base64.getEncoder().encodeToString(bytes).equals(encoded)){
                Arrays.fill(bytes,(byte)0);finish(p,"invalid","Noncanonical or out-of-bounds chunk.",blank());return;}
            p.discard=()->Arrays.fill(bytes,(byte)0);
            work(p,task->{try{if(task.cancelled||task.signal.isCanceled())throw new IOException("Canceled");stream.write(bytes);return ()->finish(task,"ok","Provider write accepted.",put(put(blank(),"stream",sid),"byteCount",stream.total()));}finally{Arrays.fill(bytes,(byte)0);}});
        }
    }
    private void closeStream(String id,String sid){
        Pending p=begin(id,"stream",24);if(p==null)return;
        ProviderStream stream=streams.remove(sid);if(stream==null){finish(p,"denied","Unknown stream.",blank());return;}
        p.stream=stream;
        work(p,task->{stream.finish();return ()->finish(task,"ok","Provider stream closed; cloud upload completion is not asserted.",put(blank(),"byteCount",stream.total()));});
    }
    private static boolean keyRoundtrip()throws Exception{
        Key key=AuthenticatedKey.open("blood-android-core-example",false);
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key);c.updateAAD(DEMO);
        byte[] sealed=c.doFinal(DEMO),plain=null;
        try{Cipher d=Cipher.getInstance("AES/GCM/NoPadding");d.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,c.getIV()));d.updateAAD(DEMO);plain=d.doFinal(sealed);return Arrays.equals(DEMO,plain);}
        finally{Arrays.fill(sealed,(byte)0);if(plain!=null)Arrays.fill(plain,(byte)0);}
    }
    private void work(Pending p,Job job){
        try{workers.execute(()->{
            try{
                if(p.cancelled||p.signal.isCanceled())throw new IOException("Canceled");
                Outcome outcome=job.run(p);
                if(!main.post(()->{
                    if(pending!=p||epoch!=p.epoch||disposed){discardAsync(outcome);return;}
                    Runnable apply=()->{p.discard=null;try{outcome.apply();}catch(Exception e){discardAsync(outcome);failWork(p);}};
                    if(resumed)apply.run();else{p.deferred=apply;p.discard=()->discardAsync(outcome);}
                }))discardAsync(outcome);
            }catch(Exception|OutOfMemoryError e){main.post(()->{if(pending==p&&epoch==p.epoch)failWork(p);});}
        });}catch(RejectedExecutionException e){failWork(p);}
    }
    private void failWork(Pending p){
        if(p.discard!=null){p.discard.run();p.discard=null;}
        if(p.stream!=null){streams.values().remove(p.stream);abortAsync(p.stream);}
        finish(p,"error","Provider/secure operation failed. Incomplete output must not be relied upon.",blank());
    }
    private static void discardAsync(Outcome outcome){Thread t=new Thread(outcome::discard,"core-discard");t.setDaemon(true);t.start();}
    private static void abortAsync(ProviderStream stream){Thread t=new Thread(stream::abort,"core-close");t.setDaemon(true);t.start();}
    private void cancelPending(String reason){
        Pending p=pending;if(p==null)return;
        p.cancelled=true;pending=null;externalCodes.cancel();presence.cancel();authReady=false;
        if(p.discard!=null)p.discard.run();
        Thread t=new Thread(()->{try{p.signal.cancel();}catch(RuntimeException ignored){}},"core-cancel");t.setDaemon(true);t.start();
        if(p.stream!=null){streams.values().remove(p.stream);abortAsync(p.stream);}
        emit(p.id,p.kind,"cancelled",reason,blank());
    }
    private void invalidate(String reason){
        epoch++;resumed=false;presence.cancel();authReady=false;authSession.clear();main.removeCallbacks(authExpiry);
        mailbox.clear();cancelPending(reason);handles.clear();
        for(ProviderStream stream:streams.values())abortAsync(stream);
        streams.clear();
    }
}
