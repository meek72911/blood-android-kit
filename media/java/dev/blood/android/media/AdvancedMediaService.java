package dev.blood.android.media;

import android.app.Activity;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.hardware.*;
import android.location.LocationManager;
import android.media.*;
import android.nfc.NfcAdapter;
import android.os.*;
import android.util.Base64;
import android.Manifest;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;

/** Bounded, foreground-only device/media operations. No permission requests or personal-media discovery. */
public final class AdvancedMediaService {
    public interface Sink { void result(byte[] bytes); }
    private final Activity a; private final Sink sink;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private boolean resumed,closed; private String activeId,activeKind;
    private volatile boolean cancelled;
    private SensorManager sensors; private SensorEventListener listener;
    private PowerManager power; private PowerManager.OnThermalStatusChangedListener thermal;
    private BroadcastReceiver battery;
    private boolean workerBusy;
    private static final class AudioProbeFailure extends IOException {AudioProbeFailure(String reason){super(reason);}}
    private CancellationSignal locationSignal;
    private BluetoothLeScanner scanner;private ScanCallback scanCallback;
    public AdvancedMediaService(Activity activity,Sink output){a=activity;sink=output;}
    public void onResume(){resumed=true;}
    public void onPause(){resumed=false;cancel();}
    public void onDestroy(){closed=true;resumed=false;cancel();worker.shutdown();}
    private static JSONObject object(Object... fields){JSONObject d=new JSONObject();try{for(int i=0;i<fields.length;i+=2)d.put((String)fields[i],fields[i+1]);}catch(JSONException e){throw new IllegalArgumentException(e);}return d;}
    private void send(String id,String kind,String status,String reason,JSONObject data){if(closed)return;
        JSONObject defaults=object("width",0,"height",0,"durationMs",0,"progressMs",0,"count",0,"lateCallbacks",0,"xMilli",0,"yMilli",0,"zMilli",0,"sdk",0,"abi","","decoded",false,"played",false,"muted",false,"enabled",false,"coarseGranted",false,"fineGranted",false,"queried",false,"available",false,"scanGranted",false,"connectGranted",false,"scanning",false,"granted",false,"reading",false,"stopped",false,"batteryObserved",false,"thermalObserved",false,"camera",false,"audio",false,"ble",false,"nfc",false,"cancelled",false,"latE7",0,"lonE7",0,"accuracyMm",0,"fix",false,"pcmBase64","","sampleRate",0,"samples",0,"scanEvents",0);
        try{java.util.Iterator<String> keys=data.keys();while(keys.hasNext()){String k=keys.next();defaults.put(k,data.get(k));}}catch(JSONException impossible){throw new IllegalArgumentException(impossible);}
        sink.result(object("requestId",id,"kind",kind,"status",status,"message",reason,"data",defaults).toString().getBytes(StandardCharsets.UTF_8));}
    private void finish(String status,String reason,JSONObject data){String id=activeId,kind=activeKind;activeId=null;activeKind=null;cleanup();if(id!=null)send(id,kind,status,reason,data);}
    private void cleanup(){if(locationSignal!=null){locationSignal.cancel();locationSignal=null;}if(scanner!=null&&scanCallback!=null){try{scanner.stopScan(scanCallback);}catch(RuntimeException ignored){}scanCallback=null;scanner=null;}if(listener!=null&&sensors!=null)sensors.unregisterListener(listener);listener=null;if(thermal!=null&&power!=null)power.removeThermalStatusListener(thermal);thermal=null;if(battery!=null){try{a.unregisterReceiver(battery);}catch(IllegalArgumentException ignored){}battery=null;}}
    private void cancel(){cancelled=true;finish("cancelled","foreground_lost",object());}
    private boolean granted(String p){return a.checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED;}
    public static String kind(int op){switch(op){case 109:return "media_image_decode";case 110:return "media_video_decode";case 111:return "media_audio_play";case 112:return "media_location_state";case 113:return "media_ble_state";case 114:return "media_nfc_state";case 115:return "media_sensor_sample";case 116:return "media_power_observe";case 117:return "media_device_matrix";case 118:return "media_advanced_cancel";case 119:return "media_location_fix";case 120:return "media_audio_record";case 121:return "media_ble_scan";default:return "";}}
    public boolean dispatch(int op,byte[] bytes){
        String kind=kind(op);if(kind.isEmpty())return false;
        if(Looper.myLooper()!=Looper.getMainLooper()||bytes==null||bytes.length>MediaPolicy.MAX_REQUEST)return false;
        String id="";try{
            JSONObject q=new JSONObject(new String(bytes,StandardCharsets.UTF_8));id=q.getString("requestId");
            if(!MediaPolicy.id(id))return true;
            if(op==118){String target=q.getString("targetRequestId");if(activeId!=null&&activeId.equals(target)){cancel();send(id,kind,"ok","",object("cancelled",true));}else send(id,kind,"invalid","no_matching_request",object());return true;}
            if(closed||!resumed||a.isFinishing()){send(id,kind,"unavailable","not_foreground",object());return true;}
            if(activeId!=null||workerBusy){send(id,kind,"unavailable","busy",object());return true;}
            switch(op){
                case 109:case 110:case 111: {
                    String encoded=q.getString("base64");byte[] fixture=boundedDecode(encoded);if(fixture==null){send(id,kind,"invalid","invalid_bounded_fixture",object());return true;}
                    activeId=id;activeKind=kind;cancelled=false;workerBusy=true;final String rid=id;
                    worker.execute(()->{JSONObject result=object();String status="ok",reason="";
                        try{result=op==109?image(fixture):media(fixture,op==110);}
                        catch(AudioProbeFailure failure){status="error";reason=failure.getMessage();}
                        catch(IOException|RuntimeException failure){status="error";reason=op==111?"audio_metadata_or_codec_failed":"codec_or_playback_failed";}
                        finally{Arrays.fill(fixture,(byte)0);}
                        final JSONObject out=result;final String s=status,r=reason;
                        main.post(()->{workerBusy=false;if(rid.equals(activeId))finish(s,r,out);});});
                    main.postDelayed(()->{if(rid.equals(activeId)){cancelled=true;finish("unavailable","codec_timeout",object());}},6000);return true;
                }
                case 112:{LocationManager l=a.getSystemService(LocationManager.class);send(id,kind,l==null?"unavailable":"ok","",object("enabled",l!=null&&l.isLocationEnabled(),"coarseGranted",granted(Manifest.permission.ACCESS_COARSE_LOCATION),"fineGranted",granted(Manifest.permission.ACCESS_FINE_LOCATION),"queried",false));return true;}
                case 113:{BluetoothManager m=a.getSystemService(BluetoothManager.class);boolean available=m!=null&&m.getAdapter()!=null;boolean scan=Build.VERSION.SDK_INT>=31?granted(Manifest.permission.BLUETOOTH_SCAN):granted(Manifest.permission.ACCESS_FINE_LOCATION);boolean connect=Build.VERSION.SDK_INT>=31?granted(Manifest.permission.BLUETOOTH_CONNECT):granted(Manifest.permission.BLUETOOTH);send(id,kind,"ok","",object("available",available,"scanGranted",scan,"connectGranted",connect,"scanning",false));return true;}
                case 114:{NfcAdapter n=NfcAdapter.getDefaultAdapter(a);send(id,kind,"ok","",object("available",n!=null,"granted",granted(Manifest.permission.NFC),"reading",false));return true;}
                case 115:{activeId=id;activeKind=kind;cancelled=false;sample(q.optInt("count",3));return true;}
                case 116:{activeId=id;activeKind=kind;cancelled=false;observe();return true;}
                case 119:{
                    if(!q.optBoolean("consent",false)){send(id,kind,"denied","explicit_consent_required",object());return true;}
                    boolean fine=q.optBoolean("fine",false);
                    if(!granted(fine?Manifest.permission.ACCESS_FINE_LOCATION:Manifest.permission.ACCESS_COARSE_LOCATION)){send(id,kind,"denied","location_permission_required",object());return true;}
                    LocationManager l=a.getSystemService(LocationManager.class);String provider=fine?LocationManager.GPS_PROVIDER:LocationManager.NETWORK_PROVIDER;
                    if(l==null||!l.isLocationEnabled()||!l.isProviderEnabled(provider)){send(id,kind,"unavailable","location_provider_disabled",object());return true;}
                    activeId=id;activeKind=kind;final String rid=id;locationSignal=new CancellationSignal();
                    l.getCurrentLocation(provider,locationSignal,a.getMainExecutor(),fix->{if(!rid.equals(activeId))return;
                        if(!resumed||!granted(fine?Manifest.permission.ACCESS_FINE_LOCATION:Manifest.permission.ACCESS_COARSE_LOCATION)){finish("denied","permission_or_foreground_lost",object());return;}
                        if(fix==null||!Double.isFinite(fix.getLatitude())||!Double.isFinite(fix.getLongitude())){finish("unavailable","no_fix",object());return;}
                        double scale=fine?1e7:1e3;
                        long lat=Math.round(fix.getLatitude()*scale)* (fine?1:10000),lon=Math.round(fix.getLongitude()*scale)*(fine?1:10000);
                        finish("ok","",object("fix",true,"latE7",lat,"lonE7",lon,"accuracyMm",fix.hasAccuracy()?Math.round(fix.getAccuracy()*1000):0));});
                    main.postDelayed(()->{if(rid.equals(activeId))finish("unavailable","location_timeout",object());},10000);return true;
                }
                case 120:{
                    if(!q.optBoolean("consent",false)||!granted(Manifest.permission.RECORD_AUDIO)){send(id,kind,"denied","microphone_permission_and_consent_required",object());return true;}
                    activeId=id;activeKind=kind;cancelled=false;workerBusy=true;final String rid=id;
                    worker.execute(()->{JSONObject result=object();String status="ok",reason="";
                        try{result=recordAudio();}catch(SecurityException denied){status="denied";reason="microphone_permission_lost";}catch(IOException|RuntimeException failed){status="error";reason="audio_record_failed";}
                        final JSONObject out=result;final String ss=status,rr=reason;
                        main.post(()->{workerBusy=false;if(rid.equals(activeId))finish(ss,rr,out);});});
                    main.postDelayed(()->{if(rid.equals(activeId)){cancelled=true;finish("unavailable","record_timeout",object());}},4000);return true;
                }
                case 121:{
                    if(!q.optBoolean("consent",false)){send(id,kind,"denied","explicit_consent_required",object());return true;}
                    boolean scanGranted=Build.VERSION.SDK_INT>=31?granted(Manifest.permission.BLUETOOTH_SCAN):granted(Manifest.permission.ACCESS_FINE_LOCATION);
                    if(!scanGranted){send(id,kind,"denied","scan_permission_required",object());return true;}
                    BluetoothManager m=a.getSystemService(BluetoothManager.class);if(m==null||m.getAdapter()==null){send(id,kind,"unavailable","ble_unavailable",object());return true;}
                    BluetoothLeScanner le=m.getAdapter().getBluetoothLeScanner();if(le==null){send(id,kind,"unavailable","ble_disabled",object());return true;}
                    activeId=id;activeKind=kind;scanner=le;final String rid=id;final int[] count={0};final java.util.concurrent.atomic.AtomicInteger received=new java.util.concurrent.atomic.AtomicInteger();
                    scanCallback=new ScanCallback(){@Override public void onScanResult(int type,ScanResult ignored){if(received.incrementAndGet()<=100)main.post(()->{if(rid.equals(activeId)&&count[0]<100)count[0]++;});}@Override public void onScanFailed(int error){main.post(()->{if(rid.equals(activeId))finish("error","scan_failed",object());});}};
                    scanner.startScan(scanCallback);main.postDelayed(()->{if(rid.equals(activeId))finish("ok","",object("scanEvents",count[0],"stopped",true));},2000);return true;
                }
                case 117:{send(id,kind,"ok","",object("sdk",Build.VERSION.SDK_INT,"abi",Build.SUPPORTED_ABIS.length==0?"unknown":Build.SUPPORTED_ABIS[0],"camera",a.getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY),"audio",a.getPackageManager().hasSystemFeature(PackageManager.FEATURE_AUDIO_OUTPUT),"ble",a.getPackageManager().hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE),"nfc",a.getPackageManager().hasSystemFeature(PackageManager.FEATURE_NFC)));return true;}
                default:return false;
            }
        }catch(SecurityException e){if(id.equals(activeId))finish("denied","permission_denied",object());else send(id,kind,"denied","permission_denied",object());}
        catch(JSONException|RuntimeException e){if(id.equals(activeId))finish("invalid","invalid_argument",object());else send(id,kind,"invalid","invalid_argument",object());}
        return true;
    }
    public static byte[] boundedDecode(String s){
        if(s==null||s.length()==0||s.length()>3400||s.length()%4!=0||!s.matches("[A-Za-z0-9+/]+={0,2}"))return null;
        try{byte[] b=java.util.Base64.getDecoder().decode(s);return b.length>0&&b.length<=2550?b:null;}catch(IllegalArgumentException e){return null;}
    }
    private JSONObject image(byte[] b)throws IOException{
        BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(b,0,b.length,o);
        if(o.outWidth<1||o.outHeight<1||o.outWidth>320||o.outHeight>320)throw new IOException("image dimensions");
        Bitmap bmp=BitmapFactory.decodeByteArray(b,0,b.length);if(bmp==null)throw new IOException("decode");
        try{return object("width",bmp.getWidth(),"height",bmp.getHeight(),"decoded",true);}finally{bmp.recycle();}
    }
    private JSONObject media(byte[] b,boolean video)throws IOException{
        File file=File.createTempFile("blood-fixture-",video?".mp4":".m4a",a.getCacheDir());
        try {try(FileOutputStream out=new FileOutputStream(file)){out.write(b);}
            long duration;int w=0,h=0;boolean decoded=false;
            try(MediaMetadataRetriever r=new MediaMetadataRetriever()){r.setDataSource(file.getAbsolutePath());String d=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);duration=Long.parseLong(d);
                if(duration<1||duration>5000||cancelled)throw new IOException("duration");
                if(video){String sw=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH),sh=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);w=Integer.parseInt(sw);h=Integer.parseInt(sh);if(w<1||h<1||w>320||h>320)throw new IOException("dimensions");Bitmap frame=r.getScaledFrameAtTime(0,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,Math.min(w,160),Math.min(h,160));if(frame==null)throw new IOException("frame");try{decoded=frame.getWidth()>0&&frame.getHeight()>0;}finally{frame.recycle();}}
            }
            if(video)return object("decoded",decoded,"width",w,"height",h,"durationMs",duration);
            if(duration<250)throw new AudioProbeFailure("audio_duration_too_short");
            MediaPlayer p=new MediaPlayer();
            try{
                if(cancelled)throw new AudioProbeFailure("audio_cancelled");
                // Player is created on executor with no Looper; Android posts events to the main Looper.
                // Never depend on the immediate isPlaying() state after start() or short-clip position alone.
                AtomicBoolean completed=new AtomicBoolean(false),failed=new AtomicBoolean(false);
                p.setOnCompletionListener(ignored->completed.set(true));
                p.setOnErrorListener((ignored,what,extra)->{failed.set(true);return true;});
                try{p.setDataSource(file.getAbsolutePath());p.setVolume(0f,0f);p.prepare();}
                catch(IOException|RuntimeException e){throw new AudioProbeFailure("audio_prepare_failed");}
                if(cancelled)throw new AudioProbeFailure("audio_cancelled");
                long startedAt=SystemClock.elapsedRealtime();
                try{p.start();}catch(RuntimeException e){throw new AudioProbeFailure("audio_start_failed");}
                long until=startedAt+Math.min(duration+2000,5500);
                boolean observedPlaying=false;int progress=0;
                while(!cancelled&&!failed.get()&&!completed.get()&&SystemClock.elapsedRealtime()<until){
                    try{observedPlaying|=p.isPlaying();progress=Math.max(progress,p.getCurrentPosition());}
                    catch(RuntimeException e){if(!completed.get())throw new AudioProbeFailure("audio_timeline_failed");}
                    SystemClock.sleep(25);
                }
                long elapsed=SystemClock.elapsedRealtime()-startedAt;
                if(cancelled)throw new AudioProbeFailure("audio_cancelled");
                if(failed.get())throw new AudioProbeFailure("audio_platform_error");
                if(!completed.get())throw new AudioProbeFailure("audio_completion_timeout");
                if(!AudioPlaybackPolicy.complete(completed.get(),observedPlaying,progress,duration,elapsed,failed.get(),cancelled))
                    throw new AudioProbeFailure("audio_completed_without_timeline");
                return object("durationMs",duration,"played",true,"progressMs",progress,"muted",true,"completed",true,"observedPlaying",observedPlaying,"timelineMs",elapsed);
            }finally{p.release();}
        }finally{file.delete();}
    }
    private JSONObject recordAudio()throws IOException{
        final int rate=8000,total=2000; // 250ms mono PCM16, in-memory only
        int min=AudioRecord.getMinBufferSize(rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
        if(min<=0||min>65536)throw new IOException("buffer");
        AudioRecord rec=new AudioRecord(MediaRecorder.AudioSource.MIC,rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(min,total*2));
        short[] pcm=new short[total];byte[] bytes=null;
        try{if(rec.getState()!=AudioRecord.STATE_INITIALIZED||cancelled)throw new IOException("not_initialized");rec.startRecording();long until=SystemClock.elapsedRealtime()+1500;int n=0;
            while(n<total&&!cancelled&&SystemClock.elapsedRealtime()<until&&granted(Manifest.permission.RECORD_AUDIO)){
                int got=rec.read(pcm,n,total-n,AudioRecord.READ_NON_BLOCKING);if(got<0)throw new IOException("record_read");n+=got;if(got==0)SystemClock.sleep(10);
            }
            if(cancelled||!granted(Manifest.permission.RECORD_AUDIO)||n!=total)throw new IOException("record_incomplete");
            bytes=new byte[n*2];for(int i=0;i<n;i++){bytes[2*i]=(byte)pcm[i];bytes[2*i+1]=(byte)(pcm[i]>>8);}
            return object("samples",n,"sampleRate",rate,"pcmBase64",Base64.encodeToString(bytes,Base64.NO_WRAP));
        }finally{try{if(rec.getRecordingState()==AudioRecord.RECORDSTATE_RECORDING)rec.stop();}finally{rec.release();Arrays.fill(pcm,(short)0);if(bytes!=null)Arrays.fill(bytes,(byte)0);}}
    }
    private void sample(int target){
        if(target<1||target>10){finish("invalid","sample_count",object());return;}
        sensors=a.getSystemService(SensorManager.class);Sensor sensor=sensors==null?null:sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if(sensor==null){finish("unavailable","accelerometer_unavailable",object());return;}
        String rid=activeId;
        listener=new SensorEventListener(){int count=0,late=0,x=0,y=0,z=0;boolean stopping=false;public void onAccuracyChanged(Sensor s,int n){}public void onSensorChanged(SensorEvent event){
            if(!rid.equals(activeId)||event.values.length<3)return;if(stopping){late++;return;}
            for(int i=0;i<3;i++)if(!Float.isFinite(event.values[i])||Math.abs(event.values[i])>10000f)return;
            x=Math.round(event.values[0]*1000);y=Math.round(event.values[1]*1000);z=Math.round(event.values[2]*1000);if(++count>=target){stopping=true;sensors.unregisterListener(this);listener=null;final int samples=count;
                main.postDelayed(()->{if(rid.equals(activeId))finish("ok","",object("count",samples,"stopped",listener==null,"lateCallbacks",late,"xMilli",x,"yMilli",y,"zMilli",z));},200);}
        }};
        if(!sensors.registerListener(listener,sensor,SensorManager.SENSOR_DELAY_NORMAL,main)){finish("unavailable","sensor_registration_failed",object());return;}
        main.postDelayed(()->{if(rid.equals(activeId))finish("unavailable","sensor_timeout",object());},2000);
    }
    private void observe(){
        final String rid=activeId;power=a.getSystemService(PowerManager.class);if(power==null){finish("unavailable","power_service_unavailable",object());return;}
        final int[] seen={0,0};
        battery=new BroadcastReceiver(){@Override public void onReceive(Context context,Intent i){if(rid.equals(activeId)&&Intent.ACTION_BATTERY_CHANGED.equals(i.getAction()))seen[0]++;}};
        if(Build.VERSION.SDK_INT>=33)a.registerReceiver(battery,new IntentFilter(Intent.ACTION_BATTERY_CHANGED),Context.RECEIVER_NOT_EXPORTED);else a.registerReceiver(battery,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        thermal=status->{if(rid.equals(activeId))seen[1]++;};power.addThermalStatusListener(a.getMainExecutor(),thermal);
        main.postDelayed(()->{if(rid.equals(activeId)){boolean valid=seen[0]>0&&seen[1]>0;cleanup();finish(valid?"ok":"unavailable",valid?"":"observer_timeout",object("batteryObserved",seen[0]>0,"thermalObserved",seen[1]>0,"stopped",battery==null&&thermal==null));}},1500);
    }
}
