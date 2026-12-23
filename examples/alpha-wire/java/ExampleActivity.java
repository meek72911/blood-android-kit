package local.family.vault.nativebridge;

import android.app.NativeActivity;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.view.WindowManager;
import org.json.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import java.util.*;
import java.util.concurrent.*;

/**
 * Reusable SDK consumer demonstration, independent of Family Vault storage or business state.
 * This is source-compiled only; actual Android activity/provider/keystore tests remain required.
 */
public final class ExampleActivity extends NativeActivity {
    private static final int OPEN_BASE=5100,AUTH_BASE=6200;
    private static final String KEY_ALIAS="blood-android-sdk-example";
    private static final byte[] DUMMY="BLOOD-SDK-DUMMY-EXAMPLE".getBytes(StandardCharsets.UTF_8);
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=new ThreadPoolExecutor(0,2,30,TimeUnit.SECONDS,new SynchronousQueue<Runnable>());
    private final ResultMailbox replies=new ResultMailbox();
    private final SessionWindow session=new SessionWindow();
    private Presence presence;
    private String pending,kind,handle;
    private Uri selected;
    private boolean resumed,picking,authReady,destroyed;
    private long authAt;
    private int nextPicker,activePicker,epoch;
    private volatile long pollDeadline;
    private CommitToken token;
    private ImportRead reader;
    private CancellationSignal writerSignal;
    private volatile ParcelFileDescriptor writerFd;
    private final Runnable expire=()->closeSession("Authentication expired.");
    private final BroadcastReceiver screenOff=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){if(Intent.ACTION_SCREEN_OFF.equals(i.getAction()))closeSession("Device locked.");}
    };
    @Override public void onCreate(Bundle state){
        super.onCreate(state);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);presence=new Presence(this,main,AUTH_BASE);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(screenOff,new IntentFilter(Intent.ACTION_SCREEN_OFF),Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(screenOff,new IntentFilter(Intent.ACTION_SCREEN_OFF));
    }
    @Override public void onPause(){resumed=false;replies.clear();super.onPause();}
    @Override public void onStop(){
        if(session.valid(SystemClock.elapsedRealtime())&&picking){session.leave(SystemClock.elapsedRealtime(),true);schedule();}
        else if(!presence.pending()&&!authReady)closeSession("Activity left foreground.");
        super.onStop();
    }
    @Override public void onResume(){
        super.onResume();resumed=true;
        if(authReady){
            authReady=false;
            if(SystemClock.elapsedRealtime()-authAt>15000||!presence.notLocked()){complete("presence","not_authenticated","Authentication not current.",blank());return;}
            session.begin(authAt);schedule();complete("presence","ok","Presence confirmed.",blank());
        }else if(session.active()&&(!session.enter(SystemClock.elapsedRealtime())||!presence.notLocked()))closeSession("Authentication expired.");
        // Activity result can arrive before onResume; process only now.
        if(resultUri!=null&&pending!=null&&authorised())consumePickerResult();
    }
    @Override public void onDestroy(){
        destroyed=true;presence.cancel();closeSession("Activity closed.");replies.clear();unregisterReceiver(screenOff);worker.shutdown();super.onDestroy();
    }
    private Uri resultUri;
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(presence.activityResult(request,result))return;
        if(request!=activePicker||!picking)return;
        activePicker=0;picking=false;
        if(result!=RESULT_OK){complete(kind,"cancelled","Picker cancelled.",blank());return;}
        int access="save".equals(kind)?Intent.FLAG_GRANT_WRITE_URI_PERMISSION:Intent.FLAG_GRANT_READ_URI_PERMISSION;
        Uri u=SafDocuments.selected(this,result,data,access,getPackageName()+".out");
        if(u==null){complete(kind,"denied","No valid provider grant.",blank());return;}
        resultUri=u;if(authorised())consumePickerResult();
    }
    public void request(int op,byte[] payload){
        final byte[] bytes=payload==null?new byte[0]:payload.clone();
        if(bytes.length>4096){Arrays.fill(bytes,(byte)0);return;}
        main.post(()->{
            if(destroyed){Arrays.fill(bytes,(byte)0);return;}
            String id="";
            try{
                JSONObject q=new JSONObject(new String(bytes,StandardCharsets.UTF_8));id=q.getString("requestId");
                if(!id.matches("[A-Za-z0-9_-]{1,64}"))throw new IOException("Invalid request ID");
                dispatch(id,op,q);
            }catch(Exception e){emit(id,"error","invalid","Invalid request.",blank());}
            finally{Arrays.fill(bytes,(byte)0);}
        });
    }
    // Native example may poll on demand; no app-specific JNI symbol required.
    public byte[] poll(){
        if(pollDeadline>0&&SystemClock.elapsedRealtime()>=pollDeadline){replies.clear();pollDeadline=0;main.post(()->closeSession("Authentication expired."));return null;}
        return replies.poll();
    }
    private JSONObject blank(){
        try{return new JSONObject().put("displayName","").put("mime","").put("size",0).put("handle","")
            .put("canAuthenticate",presence!=null&&presence.secure()).put("canPick",true).put("canKey",Build.VERSION.SDK_INT>=30)
            .put("keyRoundtrip",false).put("sha256","").put("byteCount",0);}
        catch(JSONException impossible){throw new AssertionError(impossible);}
    }
    private static JSONObject field(JSONObject d,String name,Object value){try{return d.put(name,value);}catch(JSONException e){throw new AssertionError(e);}}
    private void emit(String id,String type,String status,String message,JSONObject data){
        if(destroyed)return;
        try{
            JSONObject result=new JSONObject().put("requestId",id).put("kind",type).put("status",status).put("message",message).put("data",data);
            byte[] bytes=result.toString().getBytes(StandardCharsets.UTF_8);replies.put(bytes,false);
        }catch(JSONException|IllegalArgumentException ignored){}
    }
    private void complete(String type,String status,String message,JSONObject data){
        String id=pending;pending=null;kind=null;token=null;reader=null;picking=false;activePicker=0;
        writerSignal=null;writerFd=null;resultUri=null;
        if(id!=null)emit(id,type,status,message,data);
    }
    private boolean authorised(){return resumed&&session.valid(SystemClock.elapsedRealtime())&&presence.notLocked();}
    private void schedule(){main.removeCallbacks(expire);pollDeadline=session.active()?session.deadline():0;if(session.active())main.postDelayed(expire,session.remaining(SystemClock.elapsedRealtime()));}
    private void closeSession(String reason){
        presence.cancel();session.clear();pollDeadline=0;main.removeCallbacks(expire);authReady=false;selected=null;handle=null;
        replies.clear();cancelPending(reason);
    }
    private void cancelPending(String reason){
        ++epoch;
        if(token!=null)token.cancel();if(reader!=null)reader.cancel();
        final CancellationSignal signal=writerSignal;final ParcelFileDescriptor fd=writerFd;
        if(signal!=null){Thread t=new Thread(()->{try{signal.cancel();}catch(RuntimeException ignored){}});t.setDaemon(true);t.start();}
        if(fd!=null){Thread t=new Thread(()->{try{fd.close();}catch(IOException ignored){}});t.setDaemon(true);t.start();}
        presence.cancel();authReady=false;
        complete(kind==null?"cancel":kind,"cancelled",reason,blank());
    }
    private void dispatch(String id,int op,JSONObject q)throws Exception{
        if(op==1){emit(id,"capabilities","ok","Capabilities are API-level declarations, not runtime proof.",blank());return;}
        if(op==5){
            if(pending!=null&&pending.equals(q.optString("targetRequestId",""))){cancelPending("Cancelled.");emit(id,"cancel","ok","Cancellation requested.",blank());}
            else emit(id,"cancel","invalid","No matching request.",blank());return;
        }
        if(pending!=null){emit(id,"error","error","Another request is pending.",blank());return;}
        if(op==2){
            pending=id;kind="presence";
            if(!resumed||!presence.secure()){complete(kind,"unavailable","Configure a secure device lock first.",blank());return;}
            presence.request(ok->{
                if(!ok){complete("presence","not_authenticated","Authentication not confirmed.",blank());return;}
                authReady=true;authAt=SystemClock.elapsedRealtime();
                if(resumed){authReady=false;session.begin(authAt);schedule();complete("presence","ok","Presence confirmed.",blank());}
            });
            return;
        }
        if(!authorised()){emit(id,"error","not_authenticated","Authenticate first.",blank());return;}
        pending=id;
        switch(op){
            case 3:
                kind="document";
                String mime=q.optString("mime","*/*");if(mime.length()>64||!mime.matches("[A-Za-z0-9*+.-]+/[A-Za-z0-9*+.-]+")){complete(kind,"invalid","Invalid MIME type.",blank());return;}
                picker(SafDocuments.open(mime));break;
            case 4:
                kind="crypto";submit(()->field(blank(),"keyRoundtrip",roundtrip()),"crypto");break;
            case 6:
                kind="save";picker(SafDocuments.save("Blood-SDK-synthetic-encrypted.bin","application/octet-stream"));break;
            case 7:
                kind="digest";
                if(selected==null||handle==null||!handle.equals(q.optString("handle",""))){complete(kind,"denied","Unknown or expired document handle.",blank());return;}
                final Uri uri=selected;
                CommitToken t=token=new CommitToken(false,SystemClock::elapsedRealtime,session.deadline());ImportRead stream=reader=new ImportRead(t);
                submit(()->{byte[] bytes=stream.read(getContentResolver(),uri);try{
                    byte[] hash=MessageDigest.getInstance("SHA-256").digest(bytes);
                    StringBuilder hex=new StringBuilder();for(byte h:hash)hex.append(String.format(Locale.ROOT,"%02x",h&255));
                    return field(field(field(blank(),"size",bytes.length),"byteCount",bytes.length),"sha256",hex.toString());
                }finally{Arrays.fill(bytes,(byte)0);}},"digest");break;
            default:complete("error","invalid","Unsupported operation.",blank());
        }
    }
    private void picker(Intent i){
        if(nextPicker>=1000){complete(kind,"unavailable","Restart example to pick again.",blank());return;}
        activePicker=OPEN_BASE+(++nextPicker);picking=true;
        try{startActivityForResult(i,activePicker);}catch(RuntimeException e){complete(kind,"unavailable","Document provider unavailable.",blank());}
    }
    private void consumePickerResult(){
        Uri uri=resultUri;resultUri=null;
        if("document".equals(kind)){
            selected=uri;handle=UUID.randomUUID().toString();
            // Metadata query is provider IPC and therefore runs off the Activity thread.
            CommitToken t=token=new CommitToken(false,SystemClock::elapsedRealtime,session.deadline());
            ImportRead stream=reader=new ImportRead(t);
            final String opaque=handle;
            submit(()->{
                String name=SafDocuments.name(getContentResolver(),uri,stream.signal);
                if(name==null)name="Document";name=Bounded.clean(name);
                if(name.length()>128)name=name.substring(0,128);
                String mime=getContentResolver().getType(uri);if(mime==null||mime.length()>64)mime="";
                return field(field(field(blank(),"displayName",name),"mime",mime),"handle",opaque);
            },"document");
        }else if("save".equals(kind)){
            CancellationSignal signal=writerSignal=new CancellationSignal();
            CommitToken t=token=new CommitToken(false,SystemClock::elapsedRealtime,session.deadline());
            final long end=session.deadline();
            submit(()->{
                byte[] encrypted=encryptedDummy();long n=encrypted.length;
                try(ParcelFileDescriptor fd=getContentResolver().openFileDescriptor(uri,"w",signal)){
                    if(fd==null)throw new IOException("No provider stream");writerFd=fd;
                    if(t.cancelled.get()||SystemClock.elapsedRealtime()>=end)throw new InterruptedIOException();
                    try(OutputStream out=new ParcelFileDescriptor.AutoCloseOutputStream(fd)){
                        out.write(encrypted);out.flush();fd.checkError();
                        if(t.cancelled.get()||SystemClock.elapsedRealtime()>=end)throw new InterruptedIOException();
                    }
                }finally{writerFd=null;Arrays.fill(encrypted,(byte)0);}
                return field(field(blank(),"size",n),"byteCount",n);
            },"save");
        }
    }
    private static byte[] encryptedDummy()throws Exception{
        Key key=AuthenticatedKey.open(KEY_ALIAS,false);
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key);
        cipher.updateAAD(DUMMY);byte[] encrypted=cipher.doFinal(DUMMY);
        return ByteBuffer.allocate(4+cipher.getIV().length+encrypted.length).putInt(cipher.getIV().length).put(cipher.getIV()).put(encrypted).array();
    }
    private static boolean roundtrip()throws Exception{
        Key key=AuthenticatedKey.open(KEY_ALIAS,false);byte[] sealed=encryptedDummy(),plain=null;
        try{
            ByteBuffer b=ByteBuffer.wrap(sealed);int ivLength=b.getInt();if(ivLength!=12)throw new GeneralSecurityException();
            byte[] iv=new byte[ivLength],ct=new byte[b.remaining()-ivLength];b.get(iv);b.get(ct);
            Cipher dec=Cipher.getInstance("AES/GCM/NoPadding");dec.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,iv));
            dec.updateAAD(DUMMY);plain=dec.doFinal(ct);return Arrays.equals(plain,DUMMY);
        }finally{Arrays.fill(sealed,(byte)0);if(plain!=null)Arrays.fill(plain,(byte)0);}
    }
    interface Checked {JSONObject work()throws Exception;}
    private void submit(Checked action,String type){
        int generation=++epoch;
        try{worker.execute(()->{try{
            JSONObject data=action.work();main.post(()->{
                if(epoch!=generation||pending==null)return;
                if(authorised())complete(type,"ok","Operation completed.",data);
                else complete(type,"not_authenticated","Authentication expired.",blank());
            });
        }catch(Exception e){main.post(()->{if(epoch==generation&&pending!=null)complete(type,"error","Operation failed or provider unavailable.",blank());});}});}
        catch(RejectedExecutionException e){complete(type,"unavailable","Provider worker busy.",blank());}
    }
}
