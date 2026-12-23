package dev.blood.android.media;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.*;
import android.bluetooth.*;
import java.util.UUID;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.BitmapFactory;
import android.media.*;
import android.net.Uri;
import android.nfc.*;
import android.nfc.tech.Ndef;
import android.os.*;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.Manifest;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** User-consented, scoped device operations. No automatic data capture or accessory discovery. */
public final class ScopedMediaService {
    public interface Sink { void accept(byte[] bytes); }
    private final Activity activity; private final Sink sink;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private volatile boolean foreground,closed; private boolean workBusy;
    private volatile String id; private String kind; private volatile int generation; private int cameraCode=-1,nextCode=0x3000,cameraPhase;
    private Uri cameraUri; private boolean cameraReady;
    private NfcAdapter nfc; private final AtomicBoolean nfcClaimed=new AtomicBoolean();
    private final java.util.concurrent.atomic.AtomicReference<Ndef> activeTag=new java.util.concurrent.atomic.AtomicReference<>();
    private MediaPlayer player;private AudioManager audio;private AudioFocusRequest focus;private File audioFile;private boolean focusGranted;
    private Runnable deadline;
    private BluetoothGatt gatt;
    private int blePhase;
    private boolean bleWrite,bleRead,bleWritten;
    private static final UUID SERVICE=UUID.fromString("8c38a760-2738-4ea4-b36f-91f3fc1b0a91");
    private static final UUID CHARACTERISTIC=UUID.fromString("8c38a761-2738-4ea4-b36f-91f3fc1b0a91");
    private static final byte[] BLE_MARK="BLOOD_SDK_TEST_V1".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] BLE_UPDATE="BLOOD_SDK_TEST_WRITTEN".getBytes(StandardCharsets.US_ASCII);
    public ScopedMediaService(Activity a,Sink s){activity=a;sink=s;}
    private static JSONObject json(Object... values){JSONObject d=new JSONObject();try{for(int i=0;i<values.length;i+=2)d.put((String)values[i],values[i+1]);}catch(JSONException e){throw new IllegalArgumentException(e);}return d;}
    private boolean locked(){KeyguardManager k=activity.getSystemService(KeyguardManager.class);return k==null||k.isDeviceLocked();}
    private boolean live(int g){return !closed&&id!=null&&ScopedPolicy.currentGeneration(g,generation,foreground,locked());}
    private boolean granted(String permission){return activity.checkSelfPermission(permission)==PackageManager.PERMISSION_GRANTED;}
    public void onResume(){foreground=true;if(locked()){onLock();return;}if(cameraReady&&id!=null){cameraReady=false;if(cameraPhase==2)launchCamera();else if(cameraPhase==3)verifyCamera();}}
    public void onPause(){foreground=false;if(cameraPhase==0&&id!=null)finish("cancelled","foreground_lost",json());}
    public void onLock(){foreground=false;if(id!=null)finish("cancelled","screen_locked",json());}
    public void onDestroy(){closed=true;foreground=false;cleanup();id=null;io.shutdownNow();}
    private static String name(int op){switch(op){case 122:return "media_camera_fullres";case 123:return "media_nfc_read_fixture";case 124:return "media_nfc_write_fixture";case 125:return "media_audio_controls";case 126:return "media_scoped_cancel";case 127:return "media_ble_fixture";default:return "";}}
    private void emit(String rid,String k,String s,String reason,JSONObject d){
        if(closed||rid==null)return;
        JSONObject data=json("saved",false,"width",0,"height",0,"size",0,"marker",false,"written",false,"played",false,"paused",false,"seeked",false,"stopped",false,"focus",false,"cancelled",false,"connected",false,"read",false,"disconnected",false);
        try{java.util.Iterator<String> keys=d.keys();while(keys.hasNext()){String key=keys.next();data.put(key,d.get(key));}}catch(JSONException impossible){throw new IllegalArgumentException(impossible);}
        sink.accept(json("requestId",rid,"kind",k,"status",s,"message",reason,"data",data).toString().getBytes(StandardCharsets.UTF_8));
    }
    private void finish(String status,String reason,JSONObject d){String rid=id,k=kind;id=null;kind=null;cleanup();emit(rid,k,status,reason,d);}
    private void cleanup(){
        if(deadline!=null){main.removeCallbacks(deadline);deadline=null;}
        if(cameraUri!=null){try{activity.revokeUriPermission(cameraUri,Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);}catch(RuntimeException ignored){}}
        cameraUri=null;cameraCode=-1;cameraPhase=0;cameraReady=false;
        if(nfc!=null){try{nfc.disableReaderMode(activity);}catch(RuntimeException ignored){}nfc=null;}
        Ndef tag=activeTag.getAndSet(null);if(tag!=null){try{tag.close();}catch(IOException ignored){}}
        if(player!=null){try{player.release();}catch(RuntimeException ignored){}player=null;}
        if(focusGranted&&audio!=null&&focus!=null){try{audio.abandonAudioFocusRequest(focus);}catch(RuntimeException ignored){}}
        focus=null;focusGranted=false;audio=null;
        if(audioFile!=null){audioFile.delete();audioFile=null;}
        if(gatt!=null){try{gatt.disconnect();}catch(RuntimeException ignored){}try{gatt.close();}catch(RuntimeException ignored){}gatt=null;}blePhase=0;
    }
    private void timer(int g,long ms,String reason){deadline=()->{if(id!=null&&generation==g)finish("unavailable",reason,json());};main.postDelayed(deadline,ms);}
    public boolean dispatch(int op,byte[] bytes){
        String k=name(op);if(k.isEmpty())return false;
        if(Looper.myLooper()!=Looper.getMainLooper()||bytes==null||bytes.length>MediaPolicy.MAX_REQUEST)return false;
        String rid="";
        try{JSONObject q=new JSONObject(new String(bytes,StandardCharsets.UTF_8));rid=q.getString("requestId");if(!MediaPolicy.id(rid))return true;
            if(op==126){if(id!=null&&id.equals(q.optString("targetRequestId"))){finish("cancelled","cancel_requested",json());emit(rid,k,"ok","",json("cancelled",true));}else emit(rid,k,"invalid","no_matching_request",json());return true;}
            if(!foreground||closed||locked()||activity.isFinishing()){emit(rid,k,"unavailable","not_foreground",json());return true;}
            if(id!=null||workBusy){emit(rid,k,"unavailable","busy",json());return true;}
            if(!q.optBoolean("consent",false)){emit(rid,k,"denied","explicit_consent_required",json());return true;}
            id=rid;kind=k;int g=++generation;
            if(op==122){beginCamera(g);return true;}
            if(op==123||op==124){beginNfc(g,op==124);return true;}
            if(op==125){beginControls(g,q.getString("base64"));return true;}
            if(op==127){beginBle(g,q.getString("address"),q.optBoolean("write",false));return true;}
        }catch(SecurityException denied){if(rid.equals(id))finish("denied","permission_denied",json());else emit(rid,k,"denied","permission_denied",json());}
        catch(Exception e){if(rid.equals(id))finish("error","platform_operation_failed",json());else emit(rid,k,"invalid","invalid_request",json());}
        return true;
    }
    private int nextCode(){return nextCode<=0x3fff?nextCode++:-1;}
    private void beginCamera(int g){
        cameraCode=nextCode();if(cameraCode<0){finish("unavailable","request_code_limit",json());return;}cameraPhase=1;
        timer(g,120000,"camera_scope_timeout");
        Intent create=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("image/jpeg").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"Blood-Capture.jpg").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        activity.startActivityForResult(create,cameraCode);
    }
    private boolean validUri(Uri uri){if(uri==null||!"content".equals(uri.getScheme())||uri.getAuthority()==null)return false;int flags=Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION;return activity.checkUriPermission(uri,android.os.Process.myPid(),android.os.Process.myUid(),flags)==PackageManager.PERMISSION_GRANTED;}
    public boolean onActivityResult(int code,int result,Intent data){
        if(code<0x3000||code>0x3fff)return false;
        if(id==null||code!=cameraCode||cameraPhase==0)return true;
        cameraCode=-1;
        if(result!=Activity.RESULT_OK){finish("cancelled","camera_scope_or_capture_cancelled",json());return true;}
        if(locked()){finish("cancelled","screen_locked",json());return true;}
        if(cameraPhase==1){
            Uri output=data==null?null:data.getData();
            if(!validUri(output)){finish("denied","scoped_output_grant_missing",json());return true;}
            cameraUri=output;cameraPhase=2;cameraReady=true;
        }else if(cameraPhase==2){cameraPhase=3;cameraReady=true;}
        else return true;
        // Android may deliver result while Activity is paused. Keep only the scoped URI, not Intent/Bitmap.
        if(foreground){cameraReady=false;if(cameraPhase==2)launchCamera();else verifyCamera();}
        return true;
    }
    private long size(Uri uri)throws IOException{
        try(Cursor c=activity.getContentResolver().query(uri,new String[]{OpenableColumns.SIZE},null,null,null)){if(c==null||!c.moveToFirst()||c.isNull(0))throw new IOException("unknown_size");return c.getLong(0);}
    }
    private void launchCamera(){
        if(!validUri(cameraUri)||!foreground||locked()){finish("denied","scope_lost",json());return;}
        int g=generation;Uri u=cameraUri;workBusy=true;
        io.execute(()->{boolean empty=false;try{empty=ScopedPolicy.newOutput(size(u));}catch(IOException|RuntimeException ignored){}final boolean noOverwrite=empty;
            main.post(()->{workBusy=false;if(!live(g))return;if(!noOverwrite){finish("denied","new_empty_output_not_verified",json());return;}
                cameraCode=nextCode();if(cameraCode<0){finish("unavailable","request_code_limit",json());return;}
                try{Intent capture=new Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT,u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);capture.setClipData(ClipData.newRawUri("Scoped image output",u));activity.startActivityForResult(capture,cameraCode);}
                catch(RuntimeException e){finish("unavailable","external_camera_unavailable",json());}
            });});
    }
    private void verifyCamera(){
        if(!validUri(cameraUri)||!foreground||locked()){finish("denied","scope_lost",json());return;}
        int g=generation;Uri u=cameraUri;workBusy=true;
        io.execute(()->{JSONObject out=json();String status="error";try{long n=size(u);if(n<=0||!MediaPolicy.fileSize(n))throw new IOException("size");BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
            try(InputStream raw=activity.getContentResolver().openInputStream(u)){if(raw==null)throw new IOException("read");try(InputStream limited=new MediaPolicy.Limited(raw,Math.min(n,MediaPolicy.MAX_METADATA_BYTES))){BitmapFactory.decodeStream(limited,null,o);}}
            if(!ScopedPolicy.validCapture(n,o.outWidth,o.outHeight))throw new IOException("invalid_image");
            out=json("saved",true,"size",n,"width",o.outWidth,"height",o.outHeight);status="ok";
        }catch(IOException|RuntimeException ignored){}final JSONObject d=out;final String s=status;main.post(()->{workBusy=false;if(live(g))finish(s,s.equals("ok")?"":"output_invalid_or_unreadable",d);});});
    }
    private static final byte[] MARK_TYPE="application/vnd.blood.sdk.fixture".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] MARK_DATA="BLOOD_SDK_TEST_V1".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] MARK_WRITTEN="BLOOD_SDK_TEST_WRITTEN".getBytes(StandardCharsets.US_ASCII);
    private static boolean fixture(NdefMessage message,byte[] expected){
        if(message==null)return false;NdefRecord[] records=message.getRecords();return records.length==1&&records[0].getTnf()==NdefRecord.TNF_MIME_MEDIA&&Arrays.equals(records[0].getType(),MARK_TYPE)&&ScopedPolicy.fixtureMarker(records[0].getPayload(),expected);
    }
    private void beginNfc(int g,boolean write){
        if(!granted(Manifest.permission.NFC)){finish("denied","nfc_permission_required",json());return;}
        nfc=NfcAdapter.getDefaultAdapter(activity);if(nfc==null||!nfc.isEnabled()){finish("unavailable","nfc_disabled_or_missing",json());return;}
        nfcClaimed.set(false);timer(g,12000,"nfc_tag_timeout");
        nfc.enableReaderMode(activity,tag->{if(!live(g)||!nfcClaimed.compareAndSet(false,true))return;
            String status="error",reason="ndef_fixture_unavailable";JSONObject d=json();
            Ndef tech=Ndef.get(tag);
            try{if(tech==null||tech.getMaxSize()>4096||tech.getMaxSize()<MARK_DATA.length)throw new IOException("ndef_bounds");
                if(!live(g))throw new IOException("foreground_lost");if(!activeTag.compareAndSet(null,tech))throw new IOException("tag_busy");tech.connect();if(!live(g))throw new IOException("foreground_lost");NdefMessage cur=tech.getNdefMessage();
                if(!fixture(cur,MARK_DATA)){status="denied";reason="not_designated_dummy_tag";}
                else if(write){
                    // Only an explicitly selected and already provisioned test tag may be changed.
                    if(!tech.isWritable())throw new IOException("read_only");
                    NdefMessage next=new NdefMessage(new NdefRecord[]{new NdefRecord(NdefRecord.TNF_MIME_MEDIA,MARK_TYPE,new byte[0],MARK_WRITTEN)});
                    if(next.toByteArray().length>tech.getMaxSize())throw new IOException("capacity");
                    if(!live(g))throw new IOException("foreground_lost");tech.writeNdefMessage(next);if(!live(g))throw new IOException("foreground_lost");boolean verified=fixture(tech.getNdefMessage(),MARK_WRITTEN);
                    status=verified?"ok":"error";reason=verified?"":"write_readback_mismatch";d=json("marker",true,"written",verified);
                }else{status="ok";reason="";d=json("marker",true);}
            }catch(Exception ignored){}finally{if(tech!=null)try{tech.close();}catch(IOException ignored){}activeTag.compareAndSet(tech,null);}
            final String ss=status,rr=reason;final JSONObject dd=d;main.post(()->{if(live(g))finish(ss,rr,dd);});
        },NfcAdapter.FLAG_READER_NFC_A|NfcAdapter.FLAG_READER_NFC_B|NfcAdapter.FLAG_READER_NFC_F|NfcAdapter.FLAG_READER_NFC_V,null);
    }
    private boolean blePermission(){return Build.VERSION.SDK_INT>=31?granted(Manifest.permission.BLUETOOTH_CONNECT):granted(Manifest.permission.BLUETOOTH);}
    private void postBle(int g,Runnable operation){main.post(()->{try{operation.run();}catch(SecurityException denied){if(live(g))finish("denied","permission_lost",json());}catch(RuntimeException failure){if(live(g))finish("error","gatt_operation_failed",json());}});}
    private void beginBle(int g,String address,boolean write) {
        // Address is explicitly supplied by the caller from their own selected test accessory;
        // never auto-select an arbitrary nearby device or persist the address.
        if(!ScopedPolicy.validAddress(address)){finish("invalid","invalid_accessory_address",json());return;}
        if(!blePermission()){finish("denied","bluetooth_connect_permission_required",json());return;}
        BluetoothManager mgr=activity.getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter=mgr==null?null:mgr.getAdapter();
        if(adapter==null||!adapter.isEnabled()){finish("unavailable","bluetooth_disabled",json());return;}
        blePhase=1;bleWrite=write;bleRead=false;bleWritten=false;
        BluetoothGattCallback callback=new BluetoothGattCallback(){
            @Override public void onConnectionStateChange(BluetoothGatt G,int status,int state){postBle(g,()->{
                if(!live(g)||G!=gatt)return;
                if(!blePermission()){finish("denied","permission_lost",json());return;}
                if(status!=BluetoothGatt.GATT_SUCCESS){finish("error","gatt_connection_error",json());return;}
                if(state==BluetoothProfile.STATE_CONNECTED&&blePhase==1){blePhase=2;if(!G.discoverServices())finish("error","service_discovery_failed",json());}
                else if(state==BluetoothProfile.STATE_DISCONNECTED){if(blePhase==6)finish("ok","",json("connected",true,"read",bleRead,"written",bleWritten,"disconnected",true));else finish("error","unexpected_disconnect",json());}
            });}
            @Override public void onServicesDiscovered(BluetoothGatt G,int status){postBle(g,()->{
                if(!live(g)||G!=gatt||blePhase!=2)return;
                if(!blePermission()){finish("denied","permission_lost",json());return;}
                BluetoothGattService service=G.getService(SERVICE);
                BluetoothGattCharacteristic ch=service==null?null:service.getCharacteristic(CHARACTERISTIC);
                if(status!=BluetoothGatt.GATT_SUCCESS||ch==null||(ch.getProperties()&BluetoothGattCharacteristic.PROPERTY_READ)==0||bleWrite&&(ch.getProperties()&BluetoothGattCharacteristic.PROPERTY_WRITE)==0){finish("denied","not_designated_test_accessory",json());return;}
                blePhase=3;if(!G.readCharacteristic(ch))finish("error","fixture_read_failed",json());
            });}
            @Override public void onCharacteristicRead(BluetoothGatt G,BluetoothGattCharacteristic ch,int status){if(Build.VERSION.SDK_INT<33)read(G,ch,ch.getValue(),status);}
            @Override public void onCharacteristicRead(BluetoothGatt G,BluetoothGattCharacteristic ch,byte[] value,int status){read(G,ch,value,status);}
            private void read(BluetoothGatt G,BluetoothGattCharacteristic ch,byte[] value,int status){
                byte[] bytes=value==null||value.length>64?new byte[0]:value.clone();
                postBle(g,()->{try{
                    if(!live(g)||G!=gatt||!CHARACTERISTIC.equals(ch.getUuid())||(blePhase!=3&&blePhase!=5))return;
                    if(!blePermission()){finish("denied","permission_lost",json());return;}
                    if(status!=BluetoothGatt.GATT_SUCCESS||!ScopedPolicy.fixtureMarker(bytes,blePhase==3?BLE_MARK:BLE_UPDATE)){finish("denied","wrong_fixture_marker",json());return;}
                    if(blePhase==3){bleRead=true;if(bleWrite){
                        blePhase=4;boolean queued;if(Build.VERSION.SDK_INT>=33)queued=G.writeCharacteristic(ch,BLE_UPDATE,BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)==BluetoothStatusCodes.SUCCESS;
                        else{ch.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);ch.setValue(BLE_UPDATE);queued=G.writeCharacteristic(ch);}
                        if(!queued)finish("error","fixture_write_failed",json());return;}}
                    else bleWritten=true;
                    blePhase=6;G.disconnect();
                }finally{Arrays.fill(bytes,(byte)0);}});
            }
            @Override public void onCharacteristicWrite(BluetoothGatt G,BluetoothGattCharacteristic ch,int status){postBle(g,()->{
                if(!live(g)||G!=gatt||blePhase!=4||!CHARACTERISTIC.equals(ch.getUuid()))return;
                if(!blePermission()){finish("denied","permission_lost",json());return;}
                if(status!=BluetoothGatt.GATT_SUCCESS){finish("error","fixture_write_failed",json());return;}
                blePhase=5;if(!G.readCharacteristic(ch))finish("error","fixture_readback_failed",json());
            });}
        };
        timer(g,15000,"ble_fixture_timeout");
        gatt=adapter.getRemoteDevice(address).connectGatt(activity,false,callback,BluetoothDevice.TRANSPORT_LE);
        if(gatt==null)finish("unavailable","gatt_unavailable",json());
    }
    private void beginControls(int g,String encoded)throws IOException{
        byte[] content=AdvancedMediaService.boundedDecode(encoded);if(content==null){finish("invalid","bounded_fixture_required",json());return;}
        try{audioFile=File.createTempFile("blood-control-",".m4a",activity.getCacheDir());try(FileOutputStream out=new FileOutputStream(audioFile)){out.write(content);}}finally{Arrays.fill(content,(byte)0);}
        audio=activity.getSystemService(AudioManager.class);if(audio==null){finish("unavailable","audio_service_missing",json());return;}
        AudioAttributes attrs=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
        focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attrs).setOnAudioFocusChangeListener(change->{if(change<0&&live(g))finish("cancelled","audio_focus_lost",json());},main).build();
        focusGranted=audio.requestAudioFocus(focus)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        if(!focusGranted){finish("unavailable","audio_focus_denied",json());return;}
        player=new MediaPlayer();player.setAudioAttributes(attrs);player.setDataSource(audioFile.getAbsolutePath());player.setVolume(0f,0f);
        player.setOnErrorListener((p,w,e)->{if(live(g))finish("error","playback_error",json());return true;});
        player.setOnPreparedListener(p->{if(!live(g))return;int duration=p.getDuration();if(duration<250||duration>5000){finish("invalid","fixture_duration_outside_bounds",json());return;}
            p.start();final boolean played=p.isPlaying();main.postDelayed(()->{if(!live(g))return;try{int progress=p.getCurrentPosition();if(p.isPlaying())p.pause();boolean paused=!p.isPlaying();int target=duration/2;
                p.setOnSeekCompleteListener(q->{if(!live(g))return;try{boolean sought=Math.abs(q.getCurrentPosition()-target)<=150;boolean advanced=played&&progress>0;q.stop();finish(advanced&&paused&&sought?"ok":"error",advanced&&paused&&sought?"":"controls_assertion_failed",json("played",advanced,"paused",paused,"seeked",sought,"stopped",true,"focus",focusGranted));}catch(RuntimeException ex){finish("error","seek_stop_failed",json());}});
                p.seekTo(target,MediaPlayer.SEEK_CLOSEST);
            }catch(RuntimeException ex){finish("error","pause_seek_failed",json());}},100);
        });timer(g,7500,"audio_controls_timeout");player.prepareAsync();
    }
}
