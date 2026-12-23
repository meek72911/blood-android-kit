package dev.blood.android.media;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.graphics.*;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.util.Base64;
import android.util.Size;
import android.view.Display;
import android.view.HapticFeedbackConstants;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Activity-owned media adapter. Delegate requests 100..108 and activity results;
 * call resume/pause/destroy from the host's real lifecycle. No standalone daemon.
 * No camera/media/storage permission is requested; system intents grant picked content.
 */
public final class MediaDeviceService {
    public interface ResultSink {void accept(byte[] boundedJson);}
    private final Activity activity;
    private final ResultSink sink;
    private final AdvancedMediaService advanced;
    private final ScopedMediaService scoped;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"blood-media");t.setDaemon(true);return t;});
    private final Map<String,Handle> handles=new LinkedHashMap<>();
    private final MediaPolicy.PickerFence fence=new MediaPolicy.PickerFence();
    private final AtomicInteger pendingPosts=new AtomicInteger();
    private boolean foreground=false, destroyed=false;
    private String pickerId, pickerMime; private boolean cameraPending;
    private Runnable cameraDeadline;
    private Job job;
    private final MediaPolicy.ResumeSlot<PickerResult> resumeSlot=new MediaPolicy.ResumeSlot<>();
    private final BroadcastReceiver screenOff=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){if(Intent.ACTION_SCREEN_OFF.equals(i.getAction()))discardOnLock();}
    };
    private static final class PickerResult {
        final String id,kind,status,message; final Handle handle;
        PickerResult(String i,String k,String s,String m,Handle h){id=i;kind=k;status=s;message=m;handle=h;}
    }
    private static final String PHOTO_PICK="android.provider.action.PICK_IMAGES";
    private static final class Handle {
        final Uri uri; final byte[] jpeg; final String mime; final int width,height;
        Handle(Uri u,String m){uri=u;jpeg=null;mime=m;width=height=0;}
        Handle(byte[] b,int w,int h){uri=null;jpeg=b;mime="image/jpeg";width=w;height=h;}
    }
    private static final class Job {
        final String id,kind; final CancellationSignal signal=new CancellationSignal();boolean terminal=false;
        Job(String i,String k){id=i;kind=k;}
    }
    public MediaDeviceService(Activity activity,ResultSink sink) {
        this.activity=Objects.requireNonNull(activity);this.sink=Objects.requireNonNull(sink);this.advanced=new AdvancedMediaService(activity,sink::accept);this.scoped=new ScopedMediaService(activity,sink::accept);
        if(Build.VERSION.SDK_INT>=33)activity.registerReceiver(screenOff,new IntentFilter(Intent.ACTION_SCREEN_OFF),Context.RECEIVER_NOT_EXPORTED);
        else activity.registerReceiver(screenOff,new IntentFilter(Intent.ACTION_SCREEN_OFF));
    }
    private boolean locked(){
        KeyguardManager keys=activity.getSystemService(KeyguardManager.class);
        return keys==null||keys.isDeviceLocked();
    }
    public void onResume(){
        requireMain();foreground=true;advanced.onResume();scoped.onResume();
        if(locked()){discardOnLock();return;}
        PickerResult result=resumeSlot.take();if(result!=null)deliverPicker(result);
    }
    public void onPause(){requireMain();foreground=false;advanced.onPause();scoped.onPause();if(job!=null&&!job.terminal){job.terminal=true;job.signal.cancel();emit(job.id,job.kind,"cancelled","background",data());}}
    public void onDestroy(){
        requireMain();destroyed=true;foreground=false;advanced.onDestroy();scoped.onDestroy();clearPicker();discardDeferred();
        for(Handle h:handles.values())wipe(h);handles.clear();
        if(job!=null){job.terminal=true;job.signal.cancel();}
        activity.unregisterReceiver(screenOff);io.shutdownNow();
    }
    private PickerResult discardDeferred(){
        PickerResult result=resumeSlot.take();if(result!=null&&result.handle!=null)wipe(result.handle);return result;
    }
    private void discardOnLock(){
        requireMain();if(destroyed)return;
        advanced.onPause();scoped.onLock();
        PickerResult result=discardDeferred();
        if(result!=null)emit(result.id,result.kind,"cancelled","screen_locked",data());
        if(pickerId!=null){String id=pickerId,k=cameraPending?"media_camera_preview":"media_pick";clearPicker();emit(id,k,"cancelled","screen_locked",data());}
        for(Handle h:handles.values())wipe(h);handles.clear();
        if(job!=null&&!job.terminal){job.terminal=true;job.signal.cancel();emit(job.id,job.kind,"cancelled","screen_locked",data());}
    }
    // Accept only one fenced external result. Return its bounded materialized handle only
    // to a resumed, unlocked Activity; never retain the result Intent or its source Bitmap.
    private void completePicker(String id,String kind,String status,String message,Handle h){
        PickerResult result=new PickerResult(id,kind,status,message,h);
        if(destroyed){if(h!=null)wipe(h);return;}
        if(locked()||activity.isFinishing()){
            if(h!=null)wipe(h);emit(id,kind,"cancelled","screen_locked_or_finishing",data());return;
        }
        if(foreground){deliverPicker(result);return;}
        if(!resumeSlot.offer(result)){if(h!=null)wipe(h);emit(id,kind,"unavailable","callback_slot_busy",data());return;}
        main.postDelayed(()->{if(resumeSlot.peek()==result){discardDeferred();emit(id,kind,"unavailable","callback_resume_timeout",data());}},MediaPolicy.JOB_MS);
    }
    private void deliverPicker(PickerResult result){
        if(destroyed||locked()||!foreground||activity.isFinishing()){
            if(result.handle!=null)wipe(result.handle);
            emit(result.id,result.kind,"cancelled","not_foreground_or_locked",data());return;
        }
        Handle h=result.handle;JSONObject d=data();
        if(h!=null){
            if(handles.size()>=MediaPolicy.MAX_ITEMS){wipe(h);emit(result.id,result.kind,"unavailable","handle_limit_close_first",d);return;}
            String token=UUID.randomUUID().toString();handles.put(token,h);put(d,"handle",token);put(d,"mime",h.mime);
            if(h.jpeg!=null){put(d,"jpegBase64",Base64.encodeToString(h.jpeg,Base64.NO_WRAP));put(d,"width",h.width);put(d,"height",h.height);put(d,"size",h.jpeg.length);}
        }
        emit(result.id,result.kind,result.status,result.message,d);
    }
    private static void requireMain(){if(Looper.myLooper()!=Looper.getMainLooper())throw new IllegalStateException("media lifecycle must be on activity main thread");}
    public boolean dispatch(int op,byte[] request){
        if(op>=109&&op<=121)return advanced.dispatch(op,request);
        if(op>=122&&op<=127)return scoped.dispatch(op,request);
        if(op<100 || op>108)return false;
        if(request==null||request.length>MediaPolicy.MAX_REQUEST)return true;
        if(Looper.myLooper()==Looper.getMainLooper()){handle(op,request);return true;}
        // Hosts should dispatch on main; bound posts if called from native rendering thread.
        if(pendingPosts.incrementAndGet()>32){pendingPosts.decrementAndGet();return false;}
        final byte[] copy=request.clone();
        if(!main.post(()->{pendingPosts.decrementAndGet();try{handle(op,copy);}finally{Arrays.fill(copy,(byte)0);}})){pendingPosts.decrementAndGet();Arrays.fill(copy,(byte)0);return false;}
        return true;
    }
    private static void put(JSONObject obj,String k,Object v){try{obj.put(k,v);}catch(JSONException e){throw new IllegalStateException(e);}}
    private static JSONObject data(){
        JSONObject d=new JSONObject();
        for(String k:new String[]{"handle","mime","jpegBase64","batteryStatus"})put(d,k,"");
        for(String k:new String[]{"width","height","size","durationMs","rotation","sdkInt","refreshMilliHz","maxRefreshMilliHz","batteryPercent","thermalStatus"})put(d,k,-1);
        for(String k:new String[]{"camera","photoPicker","audio","accelerometer","gyroscope","light","proximity","vibrator"})put(d,k,false);
        return d;
    }
    private void emit(String id,String kind,String status,String message,JSONObject d){
        if(destroyed||!MediaPolicy.id(id))return;
        JSONObject r=new JSONObject();put(r,"requestId",id);put(r,"kind",kind);put(r,"status",status);put(r,"message",message);put(r,"data",d);
        byte[] bytes=r.toString().getBytes(StandardCharsets.UTF_8);
        if(bytes.length>MediaPolicy.MAX_EVENT){put(r,"status","error");put(r,"message","result_too_large");put(r,"data",data());bytes=r.toString().getBytes(StandardCharsets.UTF_8);}
        sink.accept(bytes);
    }
    private static String kind(int op){switch(op){case 100:return "media_capabilities";case 101:return "media_pick";case 102:return "media_metadata";case 103:return "media_thumbnail";case 104:return "media_camera_preview";case 105:return "media_haptic";case 106:return "media_clipboard";case 107:return "media_close";case 108:return "media_cancel";default:return "media_error";}}
    private static String string(JSONObject obj,String key) {Object v=obj.opt(key);return v instanceof String?(String)v:"";}
    private void handle(int op,byte[] bytes){
        if(destroyed)return;
        JSONObject r;try{r=new JSONObject(StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString());}catch(JSONException|java.nio.charset.CharacterCodingException e){return;}
        String id=string(r,"requestId"), k=kind(op);if(!MediaPolicy.id(id))return;
        if(op==108){cancel(id,string(r,"targetRequestId"));return;}
        if(op==107){if(job!=null){emit(id,k,"unavailable","busy",data());return;}String token=string(r,"handle");if(!MediaPolicy.id(token)){emit(id,k,"invalid","bad_handle",data());return;}Handle removed=handles.remove(token);if(removed==null){emit(id,k,"invalid","unknown_handle",data());return;}wipe(removed);emit(id,k,"ok","",data());return;}
        if(!foreground || locked() || activity.isFinishing()){emit(id,k,"unavailable","not_foreground",data());return;}
        if(pickerId!=null || resumeSlot.peek()!=null || job!=null){emit(id,k,"unavailable","busy",data());return;}
        try {
            if(op==100){emit(id,k,"ok","",capabilities());return;}
            if(op==101){String mime=string(r,"mime");if(!MediaPolicy.pickMime(mime)){emit(id,k,"invalid","unsupported_mime_filter",data());return;}pick(id,mime,false);return;}
            if(op==104){pick(id,"image/*",true);return;}
            if(op==105){boolean performed=activity.getWindow().getDecorView().performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);emit(id,k,performed?"ok":"unavailable",performed?"":"haptic_disabled_or_unavailable",data());return;}
            if(op==106){String value=string(r,"text");if(!MediaPolicy.clipboard(value)){emit(id,k,"invalid","clipboard_limit",data());return;}ClipboardManager clipboard=activity.getSystemService(ClipboardManager.class);if(clipboard==null){emit(id,k,"unavailable","clipboard_unavailable",data());return;}ClipData clip=ClipData.newPlainText("Blood Android",value);if(Build.VERSION.SDK_INT>=33){PersistableBundle extras=new PersistableBundle();extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE,true);clip.getDescription().setExtras(extras);}clipboard.setPrimaryClip(clip);emit(id,k,"ok","",data());return;}
            String token=string(r,"handle");Handle h=handles.get(token);
            if(!MediaPolicy.id(token)||h==null){emit(id,k,"invalid","unknown_handle",data());return;}
            int edge=r.optInt("edge",0);if(op==103&&!MediaPolicy.edge(edge)){emit(id,k,"invalid","thumbnail_edge_32_to_320",data());return;}
            Handle input=h.jpeg==null?h:new Handle(h.jpeg.clone(),h.width,h.height);
            Job j=new Job(id,k);job=j;
            main.postDelayed(()->{if(job==j&&!j.terminal){j.terminal=true;j.signal.cancel();emit(j.id,j.kind,"unavailable","timeout",data());}},MediaPolicy.JOB_MS);
            io.execute(()->{JSONObject result=data();String status="ok",message="";
                try{result=op==102?metadata(input,j.signal):thumbnail(input,edge,j.signal);}
                catch(SecurityException e){status="denied";message="provider_denied";}
                catch(OperationCanceledException e){status="cancelled";message="cancelled";}
                catch(IOException|RuntimeException e){status="error";message="codec_or_provider_failed";}
                finally{if(input!=h)wipe(input);}
                final JSONObject out=result;final String s=status,m=message;
                main.post(()->{if(job==j){job=null;if(!j.terminal&&!destroyed)emit(j.id,j.kind,s,m,out);}});
            });
        }catch(SecurityException e){emit(id,k,"denied","platform_denied",data());}
        catch(RuntimeException e){emit(id,k,"error","platform_failed",data());}
    }
    private JSONObject capabilities(){
        JSONObject d=data();put(d,"sdkInt",Build.VERSION.SDK_INT);
        Display display=activity.getDisplay();if(display!=null){put(d,"refreshMilliHz",Math.round(display.getRefreshRate()*1000));int max=0;for(Display.Mode mode:display.getSupportedModes())max=Math.max(max,Math.round(mode.getRefreshRate()*1000));put(d,"maxRefreshMilliHz",max);}
        PackageManager pm=activity.getPackageManager();put(d,"camera",pm.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY));put(d,"audio",pm.hasSystemFeature(PackageManager.FEATURE_AUDIO_OUTPUT));put(d,"photoPicker",Build.VERSION.SDK_INT>=33);
        SensorManager sensors=activity.getSystemService(SensorManager.class);if(sensors!=null){put(d,"accelerometer",sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)!=null);put(d,"gyroscope",sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE)!=null);put(d,"light",sensors.getDefaultSensor(Sensor.TYPE_LIGHT)!=null);put(d,"proximity",sensors.getDefaultSensor(Sensor.TYPE_PROXIMITY)!=null);}
        Vibrator v=activity.getSystemService(Vibrator.class);put(d,"vibrator",v!=null&&v.hasVibrator());
        Intent battery=activity.registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));if(battery!=null){int level=battery.getIntExtra(BatteryManager.EXTRA_LEVEL,-1),scale=battery.getIntExtra(BatteryManager.EXTRA_SCALE,-1);if(level>=0&&scale>0&&level<=scale)put(d,"batteryPercent",Math.round(level*100f/scale));int s=battery.getIntExtra(BatteryManager.EXTRA_STATUS,BatteryManager.BATTERY_STATUS_UNKNOWN);put(d,"batteryStatus",s==BatteryManager.BATTERY_STATUS_CHARGING?"charging":s==BatteryManager.BATTERY_STATUS_FULL?"full":s==BatteryManager.BATTERY_STATUS_DISCHARGING?"discharging":s==BatteryManager.BATTERY_STATUS_NOT_CHARGING?"not_charging":"unknown");}
        PowerManager p=activity.getSystemService(PowerManager.class);if(p!=null)put(d,"thermalStatus",p.getCurrentThermalStatus());return d;
    }
    private void pick(String id,String mime,boolean camera){
        String k=camera?"media_camera_preview":"media_pick";
        if(handles.size()>=MediaPolicy.MAX_ITEMS){emit(id,k,"unavailable","handle_limit_close_first",data());return;}
        int code=fence.begin();if(code<0){emit(id,k,"unavailable","picker_request_limit",data());return;}
        pickerId=id;pickerMime=mime;cameraPending=camera;
        try{
            if(camera){
                cameraDeadline=()->{
                    if(!cameraPending||!fence.consume(code))return;
                    String timedOutId=pickerId;
                    clearPicker();
                    emit(timedOutId,"media_camera_preview","unavailable","camera_callback_timeout",data());
                };
                if(!main.postDelayed(cameraDeadline,MediaPolicy.CAMERA_CALLBACK_MS)){
                    clearPicker();emit(id,k,"unavailable","camera_callback_timeout",data());return;
                }
                activity.startActivityForResult(new Intent(MediaStore.ACTION_IMAGE_CAPTURE),code);return;
            }
            if(Build.VERSION.SDK_INT>=33&&!mime.equals("audio/*")){
                try{activity.startActivityForResult(new Intent(PHOTO_PICK).setType(mime),code);return;}catch(ActivityNotFoundException ignored){}
            }
            activity.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),code);
        }catch(ActivityNotFoundException e){clearPicker();emit(id,k,"unavailable","picker_or_camera_missing",data());}
         catch(SecurityException e){clearPicker();emit(id,k,"denied","picker_or_camera_denied",data());}
         catch(RuntimeException e){clearPicker();emit(id,k,"error","picker_launch_failed",data());}
    }
    private void clearPicker(){if(cameraDeadline!=null){main.removeCallbacks(cameraDeadline);cameraDeadline=null;}fence.clear();pickerId=null;pickerMime=null;cameraPending=false;}
    public boolean onActivityResult(int code,int result,Intent intent){
        requireMain();if(scoped.onActivityResult(code,result,intent))return true;if(code<0x4000||code>0x7ffe)return false;
        if(!fence.consume(code))return true;
        String id=pickerId,mime=pickerMime,k=cameraPending?"media_camera_preview":"media_pick";boolean camera=cameraPending;clearPicker();
        if(result!=Activity.RESULT_OK){completePicker(id,k,"cancelled","picker_cancelled",null);return true;}
        if(intent==null){completePicker(id,k,"error",camera?"camera_preview_missing":"picker_result_missing",null);return true;}
        if(locked()||activity.isFinishing()){completePicker(id,k,"cancelled","screen_locked_or_finishing",null);return true;}
        if(handles.size()>=MediaPolicy.MAX_ITEMS){completePicker(id,k,"unavailable","handle_limit_close_first",null);return true;}
        try{
            Handle h;if(camera){
                Bundle extras=intent.getExtras();
                Bitmap source=extras==null?null:Build.VERSION.SDK_INT>=33?extras.getParcelable("data",Bitmap.class):(Bitmap)extras.getParcelable("data");
                if(source==null || !MediaPolicy.imageDimensions(source.getWidth(),source.getHeight()) || source.getWidth()>1024||source.getHeight()>1024){if(source!=null)source.recycle();completePicker(id,k,"error","camera_preview_missing_or_large",null);return true;}
                try{int w=source.getWidth(),height=source.getHeight();float scale=Math.min(1f,MediaPolicy.MAX_PREVIEW_EDGE/(float)Math.max(w,height));Bitmap scaled=Bitmap.createScaledBitmap(source,Math.max(1,Math.round(w*scale)),Math.max(1,Math.round(height*scale)),true);
                    try{h=new Handle(jpeg(scaled),scaled.getWidth(),scaled.getHeight());}finally{if(scaled!=source)scaled.recycle();}
                }finally{source.recycle();}
            } else {
                Uri uri=intent.getData();
                // Trust only a user-selected content:// URI with an actual transient read grant.
                if(uri==null||!"content".equals(uri.getScheme())||uri.getAuthority()==null||activity.checkUriPermission(uri,android.os.Process.myPid(),android.os.Process.myUid(),Intent.FLAG_GRANT_READ_URI_PERMISSION)!=PackageManager.PERMISSION_GRANTED){completePicker(id,k,"denied","read_grant_missing",null);return true;}
                // MIME resolved off-main only when metadata/thumbnail requested; filter comes from intent.
                h=new Handle(uri,mime);
            }
            completePicker(id,k,"ok","",h);
        }catch(IOException|RuntimeException e){completePicker(id,k,"error","picker_result_invalid",null);}
        return true;
    }
    private void cancel(String id,String target){
        if(!MediaPolicy.id(target)||id.equals(target)){emit(id,"media_cancel","invalid","bad_target",data());return;}
        PickerResult delayed=resumeSlot.peek();
        if(delayed!=null&&target.equals(delayed.id)){discardDeferred();emit(target,delayed.kind,"cancelled","cancelled",data());emit(id,"media_cancel","ok","",data());return;}
        if(target.equals(pickerId)){String k=cameraPending?"media_camera_preview":"media_pick";clearPicker();emit(target,k,"cancelled","cancelled",data());emit(id,"media_cancel","ok","",data());return;}
        if(job!=null&&job.id.equals(target)&&!job.terminal){job.terminal=true;job.signal.cancel();emit(target,job.kind,"cancelled","cancelled",data());emit(id,"media_cancel","ok","",data());return;}
        emit(id,"media_cancel","invalid","no_pending_target",data());
    }
    private static void wipe(Handle h){if(h.jpeg!=null)Arrays.fill(h.jpeg,(byte)0);}
    private String resolvedMime(Handle h) throws IOException{
        if(h.uri==null)return h.mime;String m=activity.getContentResolver().getType(h.uri);
        if(!MediaPolicy.allowedMime(m)||!m.startsWith(h.mime.substring(0,h.mime.indexOf('/')+1)))throw new IOException("mime_mismatch");return m;
    }
    private long declaredSize(Handle h,CancellationSignal signal)throws IOException{
        if(h.uri==null)return h.jpeg.length;
        try(Cursor c=activity.getContentResolver().query(h.uri,new String[]{OpenableColumns.SIZE},null,null,null,signal)){
            if(c==null||!c.moveToFirst()||c.isNull(0))throw new IOException("size_unknown");long n=c.getLong(0);if(!MediaPolicy.fileSize(n))throw new IOException("size_limit");return n;
        }
    }
    private JSONObject metadata(Handle h,CancellationSignal signal)throws IOException{
        JSONObject d=data();String mime=resolvedMime(h);put(d,"mime",mime);long size=declaredSize(h,signal);put(d,"size",size);signal.throwIfCanceled();
        if(h.uri==null){put(d,"width",h.width);put(d,"height",h.height);return d;}
        try(AssetFileDescriptor afd=activity.getContentResolver().openAssetFileDescriptor(h.uri,"r",signal)){
            if(afd==null || !MediaPolicy.fileSize(afd.getDeclaredLength()) || afd.getDeclaredLength()!=size)throw new IOException("asset_length_unknown_or_mismatch");
            if(mime.startsWith("image/")){
                BitmapFactory.Options opts=new BitmapFactory.Options();opts.inJustDecodeBounds=true;
                try(InputStream raw=afd.createInputStream();InputStream limited=new MediaPolicy.Limited(raw,Math.min(size,MediaPolicy.MAX_METADATA_BYTES))){BitmapFactory.decodeStream(limited,null,opts);}
                if(!MediaPolicy.imageDimensions(opts.outWidth,opts.outHeight))throw new IOException("image_metadata_unavailable");put(d,"width",opts.outWidth);put(d,"height",opts.outHeight);
            }else{
                try(MediaMetadataRetriever m=new MediaMetadataRetriever()){
                    m.setDataSource(afd.getFileDescriptor(),afd.getStartOffset(),afd.getDeclaredLength());
                    long duration=MediaPolicy.nonnegative(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION),Long.MAX_VALUE);
                    put(d,"durationMs",duration);put(d,"width",MediaPolicy.nonnegative(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH),65535));put(d,"height",MediaPolicy.nonnegative(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT),65535));put(d,"rotation",MediaPolicy.nonnegative(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION),360));
                }
            }
        }
        signal.throwIfCanceled();return d;
    }
    private JSONObject thumbnail(Handle h,int edge,CancellationSignal signal)throws IOException{
        String mime=resolvedMime(h);if(mime.startsWith("audio/"))throw new IOException("audio_thumbnail_unsupported");
        // Thumbnail size is constrained by provider request/output regardless of original video size.
        Bitmap bitmap=null;try{
            if(h.uri==null){Bitmap source=BitmapFactory.decodeByteArray(h.jpeg,0,h.jpeg.length);if(source==null)throw new IOException("camera_decode_failed");float scale=Math.min(1f,edge/(float)Math.max(source.getWidth(),source.getHeight()));bitmap=Bitmap.createScaledBitmap(source,Math.max(1,Math.round(source.getWidth()*scale)),Math.max(1,Math.round(source.getHeight()*scale)),true);if(bitmap!=source)source.recycle();}
            else bitmap=activity.getContentResolver().loadThumbnail(h.uri,new Size(edge,edge),signal);
            if(bitmap==null||!MediaPolicy.previewDimensions(bitmap.getWidth(),bitmap.getHeight(),edge))throw new IOException("thumbnail_size_mismatch");
            signal.throwIfCanceled();byte[] bytes=jpeg(bitmap);JSONObject d=data();put(d,"mime","image/jpeg");put(d,"jpegBase64",Base64.encodeToString(bytes,Base64.NO_WRAP));put(d,"width",bitmap.getWidth());put(d,"height",bitmap.getHeight());put(d,"size",bytes.length);return d;
        }finally{if(bitmap!=null)bitmap.recycle();}
    }
    private static byte[] jpeg(Bitmap b)throws IOException{MediaPolicy.LimitedOutput out=new MediaPolicy.LimitedOutput();if(!b.compress(Bitmap.CompressFormat.JPEG,75,out))throw new IOException("compression_failed");byte[] bytes=out.bytes();if(bytes.length==0)throw new IOException("empty_preview");return bytes;}
}
