package local.blood.sdk.diagnostic;
import android.app.Activity;
import android.os.*;
import dev.blood.android.media.AdvancedMediaService;
import dev.blood.android.media.AudioPlaybackPolicy;
import org.json.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
public final class MediaLane {
    private final Activity activity;
    private final Handler main=new Handler(Looper.getMainLooper());
    private LaneResult result;
    private AdvancedMediaService service;
    private int step=0;
    private long start;
    private boolean finished,paused,inFlight;
    private static final String PHOTO="iVBORw0KGgoAAAANSUhEUgAAABAAAAAQCAIAAACQkWg2AAAACXBIWXMAAAABAAAAAQBPJcTWAAAAFUlEQVR4nGNgYPhHIhrVMKph2GoAAAvM/gFuVngMAAAAAElFTkSuQmCC";
    private static final String VIDEO="AAAAIGZ0eXBpc29tAAACAGlzb21pc28yYXZjMW1wNDEAAANhbW9vdgAAAGxtdmhkAAAAAAAAAAAAAAAAAAAD6AAAA+gAAQAAAQAAAAAAAAAAAAAAAAEAAAAAAAAAAAAAAAAAAAABAAAAAAAAAAAAAAAAAABAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAgAAAox0cmFrAAAAXHRraGQAAAADAAAAAAAAAAAAAAABAAAAAAAAA+gAAAAAAAAAAAAAAAAAAAAAAAEAAAAAAAAAAAAAAAAAAAABAAAAAAAAAAAAAAAAAABAAAAAACAAAAAgAAAAAAAkZWR0cwAAABxlbHN0AAAAAAAAAAEAAAPoAAAgAAABAAAAAAIEbWRpYQAAACBtZGhkAAAAAAAAAAAAAAAAAABAAAAAQABVxAAAAAAALWhkbHIAAAAAAAAAAHZpZGUAAAAAAAAAAAAAAABWaWRlb0hhbmRsZXIAAAABr21pbmYAAAAUdm1oZAAAAAEAAAAAAAAAAAAAACRkaW5mAAAAHGRyZWYAAAAAAAAAAQAAAAx1cmwgAAAAAQAAAW9zdGJsAAAAv3N0c2QAAAAAAAAAAQAAAK9hdmMxAAAAAAAAAAEAAAAAAAAAAAAAAAAAAAAAACAAIABIAAAASAAAAAAAAAABFUxhdmM2MS4xOS4xMDEgbGlieDI2NAAAAAAAAAAAAAAAGP//AAAANWF2Y0MBZAAK/+EAGGdkAAqs2UlsBEAAAAMAQAAAAwIDxIllgAEABmjr48siwP34+AAAAAAQcGFzcAAAAAEAAAABAAAAFGJ0cnQAAAAAAAAXqAAAAAAAAAAYc3R0cwAAAAAAAAABAAAABAAAEAAAAAAUc3RzcwAAAAAAAAABAAAAAQAAAChjdHRzAAAAAAAAAAMAAAABAAAgAAAAAAEAAEAAAAAAAgAAEAAAAAAcc3RzYwAAAAAAAAABAAAAAQAAAAQAAAABAAAAJHN0c3oAAAAAAAAAAAAAAAQAAALQAAAADQAAAAwAAAAMAAAAFHN0Y28AAAAAAAAAAQAAA5EAAABhdWR0YQAAAFltZXRhAAAAAAAAACFoZGxyAAAAAAAAAABtZGlyYXBwbAAAAAAAAAAAAAAAACxpbHN0AAAAJKl0b28AAAAcZGF0YQAAAAEAAAAATGF2ZjYxLjcuMTAzAAAACGZyZWUAAAL9bWRhdAAAAq0GBf//qdxF6b3m2Ui3lizYINkj7u94MjY0IC0gY29yZSAxNjQgcjMxMDggMzFlMTlmOSAtIEguMjY0L01QRUctNCBBVkMgY29kZWMgLSBDb3B5bGVmdCAyMDAzLTIwMjMgLSBodHRwOi8vd3d3LnZpZGVvbGFuLm9yZy94MjY0Lmh0bWwgLSBvcHRpb25zOiBjYWJhYz0xIHJlZj0zIGRlYmxvY2s9MTowOjAgYW5hbHlzZT0weDM6MHgxMTMgbWU9aGV4IHN1Ym1lPTcgcHN5PTEgcHN5X3JkPTEuMDA6MC4wMCBtaXhlZF9yZWY9MSBtZV9yYW5nZT0xNiBjaHJvbWFfbWU9MSB0cmVsbGlzPTEgOHg4ZGN0PTEgY3FtPTAgZGVhZHpvbmU9MjEsMTEgZmFzdF9wc2tpcD0xIGNocm9tYV9xcF9vZmZzZXQ9LTIgdGhyZWFkcz0xIGxvb2thaGVhZF90aHJlYWRzPTEgc2xpY2VkX3RocmVhZHM9MCBucj0wIGRlY2ltYXRlPTEgaW50ZXJsYWNlZD0wIGJsdXJheV9jb21wYXQ9MCBjb25zdHJhaW5lZF9pbnRyYT0wIGJmcmFtZXM9MyBiX3B5cmFtaWQ9MiBiX2FkYXB0PTEgYl9iaWFzPTAgZGlyZWN0PTEgd2VpZ2h0Yj0xIG9wZW5fZ29wPTAgd2VpZ2h0cD0yIGtleWludD0yNTAga2V5aW50X21pbj00IHNjZW5lY3V0PTQwIGludHJhX3JlZnJlc2g9MCByY19sb29rYWhlYWQ9NDAgcmM9Y3JmIG1idHJlZT0xIGNyZj0yMy4wIHFjb21wPTAuNjAgcXBtaW49MCBxcG1heD02OSBxcHN0ZXA9NCBpcF9yYXRpbz0xLjQwIGFxPTE6MS4wMACAAAAAG2WIhAAS//7oyfzLLXnmdRqJlloPlacbsHAv4QAAAAlBmiNsQQ/+q4AAAAAIQZ5BeII/L6EAAAAIAZ5iakEPNSA=";
    private static final String AUDIO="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";

    private static final int[] OPS={109,110,111,112,113,114,115,116,117};
    private int[] operations=OPS;
    public void runAudioOnly(LaneResult r){if(result!=null)return;operations=new int[]{111};result=r;service=new AdvancedMediaService(activity,this::receive);service.onResume();next();}
    private static JSONObject object(Object... fields){JSONObject d=new JSONObject();try{for(int i=0;i<fields.length;i+=2)d.put((String)fields[i],fields[i+1]);}catch(JSONException e){throw new IllegalArgumentException(e);}return d;}
    public MediaLane(Activity a){activity=a;}
    public void run(LaneResult r){if(result!=null)return;result=r;service=new AdvancedMediaService(activity,this::receive);service.onResume();
        for(int id=116;id<=124;id++)row(id,id==118||id==123||id==124?"SKIP":"NOT_IMPLEMENTED","SDK acceptance incomplete; no sensitive operation attempted",0);
        row(127,"SKIP","Bounded BLE discovery API compiled; requires explicit device consent and test accessory",0);
        row(128,"NOT_IMPLEMENTED","Requires explicit BLE test fixture connect and transfer",0);
        row(130,"NOT_IMPLEMENTED","Requires explicit dummy NFC tag write",0);
        row(132,"SKIP","Actual Android pause/revoke sequence not automated; stop observed in 131 only",0);
        next();
    }
    private void row(int id,String status,String detail,long elapsed){result.row(id,status,detail,elapsed);}
    private void next(){if(finished||paused||inFlight)return;if(step>=operations.length){finished=true;service.onDestroy();result.done();return;}
        int op=operations[step];JSONObject q=object("requestId","advanced_diag_"+op);
        try{if(op==109)q.put("base64",PHOTO);if(op==110)q.put("base64",VIDEO);if(op==111)q.put("base64",AUDIO);if(op==115)q.put("count",3);}catch(JSONException impossible){}
        start=SystemClock.elapsedRealtime();inFlight=true;
        if(!service.dispatch(op,q.toString().getBytes(StandardCharsets.UTF_8)))receive(null);
    }
    private static String audioReason(String reason,String status){
        switch(reason){case "audio_duration_too_short":case "audio_prepare_failed":case "audio_start_failed":case "audio_timeline_failed":case "audio_platform_error":case "audio_completion_timeout":case "audio_completed_without_timeline":case "audio_metadata_or_codec_failed":case "audio_cancelled":case "codec_timeout":return reason;default:return "ok".equals(status)?"timeline_assertion_failed":"media_unavailable_or_error";}
    }
    private void receive(byte[] bytes){
        if(finished||!inFlight)return;int op=operations[step],id=0;String status="FAIL",detail="Invalid response";
        try{
            if(bytes==null)throw new JSONException("empty");
            JSONObject r=new JSONObject(new String(bytes,StandardCharsets.UTF_8));if(!r.optString("requestId").equals("advanced_diag_"+op)){return;}if(!r.optString("kind").equals(AdvancedMediaService.kind(op)))throw new JSONException("wrong kind");
            JSONObject d=r.getJSONObject("data");String s=r.getString("status");boolean ok=s.equals("ok");
            switch(op){
            case 109:id=113;status=ok&&d.optBoolean("decoded")&&d.optInt("width")==16&&d.optInt("height")==16?"SKIP":s.equals("unavailable")?"SKIP":"FAIL";detail=ok?"Actual synthetic PNG decode 16×16; user selection not exercised":"Image codec unavailable/error";break;
            case 110:id=114;status=ok&&d.optBoolean("decoded")&&d.optInt("width")==32&&d.optInt("height")==32&&d.optLong("durationMs")>0?"SKIP":s.equals("unavailable")?"SKIP":"FAIL";detail=ok?"Actual synthetic MP4 scaled frame decode; user selection not exercised":"Video codec unavailable/error";break;
            case 111:id=115;boolean completed=ok&&d.optBoolean("played")&&d.optBoolean("muted")&&AudioPlaybackPolicy.complete(d.optBoolean("completed"),d.optBoolean("observedPlaying"),d.optLong("progressMs"),d.optLong("durationMs"),d.optLong("timelineMs"),false,false);status=completed||"cancelled".equals(s)?"SKIP":"FAIL";detail=completed?"Synthetic muted playback completed; timeline observed; user selection not exercised":"cancelled".equals(s)?"Synthetic playback cancelled; not verified":"Synthetic playback did not verify: "+audioReason(r.optString("message"),s);break;
            case 112:id=125;status=ok&&!d.optBoolean("queried")&&!d.optBoolean("enabled")?"PASS":ok||s.equals("unavailable")?"SKIP":"FAIL";detail=ok&&!d.optBoolean("enabled")?"Location disabled; no coordinates accessed":"Location enabled/unavailable; no tracking performed";break;
            case 113:id=126;status=ok&&!d.optBoolean("scanning")?"PASS":s.equals("unavailable")||s.equals("denied")?"SKIP":"FAIL";detail="Bluetooth capability/permission state returned; no discovery";break;
            case 114:id=129;status=ok?"SKIP":s.equals("unavailable")?"SKIP":"FAIL";detail="NFC capability only; dummy tag not read";break;
            case 115:id=131;status=ok&&d.optInt("count")==3&&d.optBoolean("stopped")&&d.optInt("lateCallbacks")==0?"PASS":s.equals("unavailable")?"SKIP":"FAIL";detail="Bounded accelerometer callbacks then unregister; no values logged";break;
            case 116:id=133;status=ok&&d.optBoolean("batteryObserved")&&d.optBoolean("thermalObserved")&&d.optBoolean("stopped")?"PASS":s.equals("unavailable")?"SKIP":"FAIL";detail="Battery and thermal observer callbacks; listeners removed";break;
            case 117:id=134;status=ok&&d.optInt("sdk")==Build.VERSION.SDK_INT&&Build.SUPPORTED_ABIS.length>0&&Build.SUPPORTED_ABIS[0].equals(d.optString("abi"))?"SKIP":"FAIL";detail="Current device OS/ABI verified; multi-device matrix not exercised";break;
            }
        }catch(JSONException|RuntimeException ignored){}finally{if(bytes!=null)Arrays.fill(bytes,(byte)0);}
        if(id==0){id=operations.length==1?115:new int[]{113,114,115,125,126,129,131,133,134}[step];}
        inFlight=false;row(id,status,detail,SystemClock.elapsedRealtime()-start);step++;main.post(this::next);
    }
    public void onPause(){paused=true;if(service!=null&&!finished)service.onPause();}
    public void onResume(){paused=false;if(service!=null&&!finished){service.onResume();main.post(this::next);}}
    public void onDestroy(){if(service!=null&&!finished){finished=true;service.onDestroy();result.done();}}
}
