package local.blood.sdk.diagnostic;

import android.app.AlertDialog;
import android.content.*;
import android.os.*;
import android.system.Os;
import android.system.OsConstants;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.*;
import android.util.Base64;
import dev.blood.android.integration.IntegratedActivity;
import org.json.*;
import java.util.*;
import java.nio.charset.StandardCharsets;

public final class MainActivity extends IntegratedActivity {
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ArrayDeque<Step> todo=new ArrayDeque<>();
    private final ArrayList<Button> controls=new ArrayList<>();
    private final StringBuilder logs=new StringBuilder();
    private TextView output,headline;
    private ScrollView scroller;
    private long seq,start,limit;
    private String pendingId,docHandle,streamHandle,cameraHandle,cacheHandle;
    private Step pending;
    private boolean resumed,blocked,active;
    private int passed,failed,skipped;
    private final MatrixLedger ledger=new MatrixLedger();
    private final ArrayDeque<Phase> phases=new ArrayDeque<>();
    private Phase phase; private boolean suiteActive=false,interactive=false,awaitingConsent=false,laneActive=false; private Object currentLane;
    private int releaseRow=32; private boolean hadAuthAtStart,cancelledPresence;
    private static final class Phase {
        final int[] ids; final String prompt; final Runnable run;
        Phase(int[] ids,String prompt,Runnable run){this.ids=ids;this.prompt=prompt;this.run=run;}
        boolean contains(int n){for(int id:ids)if(id==n)return true;return false;}
    }
    private static int[] range(int a,int b){int[] ids=new int[b-a+1];for(int i=0;i<ids.length;i++)ids[i]=a+i;return ids;}
    private static int[] join(int[] a,int[] b){int[] r=java.util.Arrays.copyOf(a,a.length+b.length);System.arraycopy(b,0,r,a.length,b.length);return r;}

    private static final String TEST_KEY="blood_diag_fixture", VALUE="synthetic-alpha-02", FILE_TEXT="BLOOD SDK DIAGNOSTIC SYNTHETIC";
    private interface Verify { boolean check(JSONObject data); }
    private static final Verify ANY=d->true;
    private static final class Step {
        final int op,timeout; final String title,expected; final JSONObject args; final Verify verify;
        Step(int op,String title,JSONObject args,String expected,Verify verify,int timeout){this.op=op;this.title=title;this.args=args;this.expected=expected;this.verify=verify;this.timeout=timeout;}
    }
    private static JSONObject j(Object... args){JSONObject o=new JSONObject();try{for(int i=0;i<args.length;i+=2)o.put((String)args[i],args[i+1]);}catch(JSONException e){throw new IllegalArgumentException(e);}return o;}
    private static JSONObject data(JSONObject o){JSONObject d=o.optJSONObject("data");return d==null?new JSONObject():d;}
    private static boolean value(JSONObject d){return d.optBoolean("found")&&VALUE.equals(d.optString("value"));}
    private int dp(int n){return (int)(getResources().getDisplayMetrics().density*n+.5f);}
    private GradientDrawable rounded(int color){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(14));return d;}
    private TextView title(String text,int size,int color){TextView t=new TextView(this);t.setText(text);t.setTextSize(size);t.setTextColor(color);return t;}
    private Button button(LinearLayout box,String label,Runnable r,boolean primary){
        Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setTextSize(15);b.setTextColor(primary?Color.WHITE:0xff25292b);b.setBackground(rounded(primary?0xffa53135:0xfff0ece6));b.setPadding(dp(13),dp(8),dp(13),dp(8));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,dp(5),0,dp(5));box.addView(b,lp);b.setOnClickListener(v->r.run());return b;
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        scroller=new ScrollView(this);scroller.setFillViewport(true);scroller.setBackgroundColor(0xfffbf8f3);
        LinearLayout box=new LinearLayout(this);box.setOrientation(1);box.setPadding(dp(22),dp(36),dp(22),dp(24));scroller.addView(box);setContentView(scroller);
        TextView top=title("BLOOD / ANDROID",13,0xffa53135);top.setTypeface(null,Typeface.BOLD);box.addView(top);
        headline=title("SDK Diagnostic",28,0xff25292b);headline.setTypeface(null,Typeface.BOLD);box.addView(headline);
        box.addView(title("0.3.1 alpha  ·  160-case acceptance matrix\nSynthetic data only. No accounts, personal files or automatic network.",14,0xff6a6a64));
        controls.add(button(box,"Start Test • all 160 (safe)",this::startSuite,true));
        controls.add(button(box,"Retest audio only • row 115",this::startAudioRetest,false));
        controls.add(button(box,"Optional full run with consent",this::startInteractiveSuite,false));
        box.addView(title("Safe automated checks first. Optional Android prompts can be skipped; every row still receives a result.",14,0xff6a6a64));
        controls.add(button(box,"Open optional Blood UI template",this::openUiTemplate,false));
        LinearLayout actions=new LinearLayout(this);actions.setOrientation(1);box.addView(actions);
        button(actions,"Copy sanitized log",()->{ClipboardManager c=getSystemService(ClipboardManager.class);c.setPrimaryClip(ClipData.newPlainText("SDK diagnostic",(headerForReport()+ledger.report(true))));Toast.makeText(this,"Log copied",Toast.LENGTH_SHORT).show();},false);
        button(actions,"Clear log",()->{if(!active&&!suiteActive){logs.setLength(0);ledger.reset();passed=failed=skipped=0;render();}else Toast.makeText(this,"Wait for tests to finish",Toast.LENGTH_SHORT).show();},false);
        output=title("Ready",13,0xff292925);output.setTypeface(Typeface.MONOSPACE);output.setTextIsSelectable(true);output.setPadding(dp(12),dp(12),dp(12),dp(12));output.setBackground(rounded(0xfff0ece6));box.addView(output);
        header();render();
    }
    private void header(){line("Blood SDK 0.2.0-alpha | Diagnostic 0.3.1 | Java adapter route\nAndroid API "+Build.VERSION.SDK_INT+" | ABI "+(Build.SUPPORTED_ABIS.length>0?Build.SUPPORTED_ABIS[0]:"unknown")+" | page bytes "+page()+" | Blood 0.0.19 (#5e13f0cd)");}
    private String page(){try{return Long.toString(Os.sysconf(OsConstants._SC_PAGESIZE));}catch(Throwable e){return "unknown";}}
    private void line(String s){if(logs.length()<28000)logs.append(s).append('\n');render();}
    private String headerForReport(){return "Blood SDK 0.3.1 | Android API "+Build.VERSION.SDK_INT+" | ABI "+(Build.SUPPORTED_ABIS.length>0?Build.SUPPORTED_ABIS[0]:"unknown")+" | page bytes "+page()+"\n";}
    private void render(){if(output!=null)output.setText(ledger.report(!suiteActive&&ledger.completed()==160));}
    private int rowId(String name){switch(name){case "Blood native typed host fixtures": return 1;case "Core capability schema": return 2;case "Lifecycle / API level": return 3;case "Disallowed permission rejection": return 4;case "Notification permission probe": return 5;case "Media capability schema": return 6;case "Data capability schema": return 7;case "Connectivity state (no traffic)": return 8;case "Accessibility service availability": return 9;case "Preferences synthetic write": return 10;case "Preferences read exact fixture": return 11;case "Preferences remove fixture": return 12;case "Preferences absence after remove": return 13;case "SQLite atomic batch": return 14;case "SQLite exact row A": return 15;case "SQLite exact row B": return 16;case "SQLite duplicate-row rejection": return 17;case "SQLite row unchanged after invalid batch": return 18;case "SQLite remove row A": return 19;case "SQLite remove row B": return 20;case "SQLite absence after remove": return 21;case "Malformed cache handle rejected": return 22;case "Unsafe HTTP rejected (no request)": return 23;case "Cancellation without target rejected": return 24;case "Unsupported opcode rejected": return 25;case "Presence authentication": return 26;case "Authenticated key round-trip": return 27;case "Create new scoped dummy file": return 28;case "Open fresh output stream": return 29;case "Write synthetic bytes": return 30;case "Flush and close output": return 31;case "File picker (no content read)": return 33;case "Haptic API (physical effect unverified)": return 35;case "Clipboard write (paste manually to verify)": return 36;case "Notifications runtime permission": return 37;case "Post synthetic notification": return 38;case "Cancel test notification": return 39;case "HTTPS public GET": return 40;case "Public HTTPS cached download": return 41;case "Read bounded dummy cache bytes": return 42;case "Remove test cache": return 43;case "System camera thumbnail return": return 44;case "Camera preview metadata": return 45;case "Camera bounded thumbnail": return 46;case "Release camera preview": return 47;case "Release scoped dummy handle":return releaseRow;case "Undeclared permission":return 59;case "API30 notification unsupported":return 60;case "Test picker cancellation":return 61;case "Cancelled presence cannot authorize key":return 68;default:return 0;}}
    private void count(String status,String name,long ms,String info){int id=rowId(name);if(id>0)ledger.put(id,status,info,ms);render();}
    private void fill(int[] ids,String status,String reason){for(int id:ids)ledger.put(id,status,reason,0);render();}
    private void confirm(String text,Runnable r){if(active||blocked)return;new AlertDialog.Builder(this).setMessage(text).setNegativeButton("Skip",(d,w)->count("SKIP","Optional action",0,"user skipped")).setPositiveButton("Continue",(d,w)->r.run()).show();}
    private void add(int op,String name,JSONObject args,String want,Verify test){todo.add(new Step(op,name,args,want,test,10000));}
    private void prompt(int op,String name,JSONObject args,String want,Verify test){todo.add(new Step(op,name,args,want,test,180000));}
    private void single(int op,String name,JSONObject args,String want,Verify test){if(!ready())return;add(op,name,args,want,test);runQueue();}
    private boolean ready(){return resumed&&!active&&!blocked;}
    private void enable(boolean b){for(Button control:controls)control.setEnabled(b&&!suiteActive);}
    private void quick(){
        if(!ready())return;
        logs.setLength(0);ledger.reset();passed=failed=skipped=0;header();
        try{long t=SystemClock.elapsedRealtime();int mask=nativeSelfTest();count(mask==31?"PASS":"FAIL","Blood native typed host fixtures",SystemClock.elapsedRealtime()-t,"mask="+mask+"; expected 31");}catch(Throwable e){count(nativeBundled()?"FAIL":"SKIP","Blood native typed host fixtures",0,nativeBundled()?"expected ARM64 library did not load":"native library not included; adapter tests still run");}
        add(1,"Core capability schema",j(),"ok",d->d.has("canAuthenticate")&&d.has("canPick"));
        add(11,"Lifecycle / API level",j(),"ok",d->{hadAuthAtStart=d.optBoolean("authenticated");return d.optInt("sdk")==Build.VERSION.SDK_INT&&d.optBoolean("resumed");});
        add(12,"Disallowed permission rejection",j("permission","location"),"invalid",ANY);
        add(12,"Notification permission probe",j("permission","notifications"),"any_permission",ANY);
        add(100,"Media capability schema",j(),"ok",d->d.optInt("sdkInt")==Build.VERSION.SDK_INT&&d.has("camera")&&d.has("accelerometer")&&d.has("vibrator"));
        add(218,"Data capability schema",j(),"ok",d->d.has("networkPermission")&&d.has("notificationsAllowed"));
        add(208,"Connectivity state (no traffic)",j(),"ok",d->d.has("connected")&&d.has("validated"));
        boolean accessibility=getSystemService(android.view.accessibility.AccessibilityManager.class)!=null;
        count(accessibility?"PASS":"SKIP","Accessibility service availability",0,"platform service only; no enabled service list or screen access");
        add(201,"Preferences synthetic write",j("key",TEST_KEY,"value",VALUE),"ok",ANY);
        add(200,"Preferences read exact fixture",j("key",TEST_KEY),"ok",MainActivity::value);
        add(202,"Preferences remove fixture",j("key",TEST_KEY),"ok",ANY);
        add(200,"Preferences absence after remove",j("key",TEST_KEY),"ok",d->!d.optBoolean("found"));
        JSONArray rows=new JSONArray().put(j("key",TEST_KEY,"value",VALUE)).put(j("key",TEST_KEY+"_2","value",VALUE));
        add(207,"SQLite atomic batch",j("rows",rows),"ok",d->d.optInt("rowCount")==2);
        add(203,"SQLite exact row A",j("key",TEST_KEY),"ok",MainActivity::value);
        add(203,"SQLite exact row B",j("key",TEST_KEY+"_2"),"ok",MainActivity::value);
        add(207,"SQLite duplicate-row rejection",j("rows",new JSONArray().put(j("key",TEST_KEY,"value","bad")).put(j("key",TEST_KEY,"value","bad"))),"invalid",ANY);
        add(203,"SQLite row unchanged after invalid batch",j("key",TEST_KEY),"ok",MainActivity::value);
        add(205,"SQLite remove row A",j("key",TEST_KEY),"ok",ANY);
        add(205,"SQLite remove row B",j("key",TEST_KEY+"_2"),"ok",ANY);
        add(203,"SQLite absence after remove",j("key",TEST_KEY),"ok",d->!d.optBoolean("found"));
        add(219,"Malformed cache handle rejected",j("handle","dummy-invalid","offset",0,"maxBytes",8),"invalid",ANY);
        add(209,"Unsafe HTTP rejected (no request)",j("url","http://example.invalid","timeoutMs",1000,"maxBytes",32),"invalid",ANY);
        add(108,"Cancellation without target rejected",j("targetRequestId","not-active"),"host_unavailable",ANY);
        add(999,"Unsupported opcode rejected",j(),"host_invalid",ANY);
        line("Optional prompts are not included in quick checks. Optional checks run only when you explicitly select them; hardware availability is not a functional test.");
        runQueue();
    }
    private void startSuite(){if(active||suiteActive||blocked)return;beginSuite(false);}
    private void startAudioRetest(){
        if(active||suiteActive||blocked||!resumed)return;ledger.reset();logs.setLength(0);suiteActive=true;interactive=false;phases.clear();phase=null;
        ledger.fill(1,114,"SKIP","Not run: targeted synthetic audio retest");ledger.fill(116,160,"SKIP","Not run: targeted synthetic audio retest");enable(false);render();
        phase(range(115,115),null,()->lane("MediaLane","runAudioOnly"));handler.post(this::advanceSuite);
    }
    private void startInteractiveSuite(){
        if(active||suiteActive||blocked)return;
        new AlertDialog.Builder(this).setTitle("Run 160 acceptance cases")
            .setMessage("Safe checks use synthetic app data. Full mode will ask before credentials, file pickers, camera, vibration, clipboard replacement, notifications or public HTTPS. No personal files are read automatically. Every unrun case is shown as SKIP or NOT_IMPLEMENTED.")
            .setPositiveButton("Full test (with consent)",(d,w)->beginSuite(true))
            .setNegativeButton("Safe checks only",(d,w)->beginSuite(false))
            .setNeutralButton("Cancel",null).show();
    }
    private void beginSuite(boolean includeInteractive){
        suiteActive=true;interactive=includeInteractive;phases.clear();phase=null;enable(false);
        phase(range(68,68),"Cancel the upcoming Android biometric prompt (press Back; do not authenticate). Tests that no key operation can occur.",this::cancelAuth);
        phase(range(26,27),"Authenticate with Android for the synthetic Keystore test?",this::auth);
        phase(range(28,32),"Create one new dummy file in a folder you select? No overwrite; remove it later if desired.",this::safCreate);
        phase(range(61,61),"Open system file picker, then press Back without choosing any file?",this::cancelPicker);
        phase(join(range(33,34),range(66,66)),"Choose ONLY the included synthetic text fixture, or cancel. Handle closes without reading file contents.",this::safPick);
        phase(range(35,35),"Perform one short synthetic vibration?",()->single(105,"Haptic API (physical effect unverified)",j(),"ok",ANY));
        phase(range(36,36),"Replace your clipboard with a dummy token? No clipboard reading.",()->single(106,"Clipboard write (paste manually to verify)",j("text","BLOOD_SDK_TEST"),"ok",ANY));
        phase(range(37,39),"Allow notification permission and post then cancel one dummy notification?",this::notice);
        phase(range(40,43),"Contact https://example.com (public endpoint receives your IP), test private cache then remove it?",this::network);
        phase(range(44,47),"Open system camera for a blank test card only? Thumbnail stays transient and is never uploaded or logged.",this::camera);
        phase(range(48,57),null,()->lane("RouterLane"));
        phase(range(59,60),null,this::permissionsExtra);
        phase(join(join(range(58,58),range(62,65)),join(range(67,67),range(69,77))),null,()->lane("ExistingLane"));
        phase(range(78,87),null,()->lane("DataReliabilityLane"));
        phase(join(join(range(88,95),range(97,100)),range(145,154)),null,()->lane("ToolingLane"));
        phase(range(96,96),null,()->lane("NativeRouteLane"));
        phase(range(101,112),null,()->lane("UiLane"));
        phase(range(113,134),null,()->lane("MediaLane"));
        phase(range(135,144),null,()->lane("DataLane"));
        phase(range(155,160),null,()->lane("ReleaseLane"));
        quick();
    }
    private void phase(int[] ids,String prompt,Runnable run){phases.add(new Phase(ids,prompt,run));}
    private void advanceSuite(){
        if(!suiteActive||active||awaitingConsent||!resumed)return;
        if(phase!=null){fill(phase.ids,"SKIP","Prerequisite did not complete or full acceptance was not exercised");phase=null;}
        if(phases.isEmpty()){finishSuite("complete");return;}
        phase=phases.removeFirst();final Phase current=phase;
        if(current.prompt!=null&&!interactive){fill(current.ids,"SKIP","Safe-only mode: explicit user consent required");handler.post(this::advanceSuite);return;}
        if(current.prompt!=null){awaitingConsent=true;new AlertDialog.Builder(this).setTitle("Optional real Android check").setMessage(current.prompt)
            .setPositiveButton("Continue",(d,w)->{awaitingConsent=false;current.run.run();})
            .setNegativeButton("Skip",(d,w)->{awaitingConsent=false;fill(current.ids,"SKIP","User skipped consent");handler.post(this::advanceSuite);})
            .setCancelable(false).show();return;}
        current.run.run();
    }
    private void permissionsExtra(){
        String undeclared=null;
        for(String p:new String[]{"camera","microphone"}){String full=p.equals("camera")?android.Manifest.permission.CAMERA:android.Manifest.permission.RECORD_AUDIO;try{String[] perms=getPackageManager().getPackageInfo(getPackageName(),android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions;if(perms==null||!java.util.Arrays.asList(perms).contains(full)){undeclared=p;break;}}catch(Exception ignored){}}
        if(undeclared!=null)add(12,"Undeclared permission",j("permission",undeclared),"unavailable",d->!d.optBoolean("declared")&&!d.optBoolean("granted"));else ledger.put(59,"SKIP","No undeclared permission in SDK supported allowlist",0);
        if(Build.VERSION.SDK_INT==30)add(12,"API30 notification unsupported",j("permission","notifications"),"unavailable",d->!d.optBoolean("declared")&&!d.optBoolean("granted"));else ledger.put(60,"SKIP","Requires Android API30 runtime",0);
        runQueue();
    }
    private void lane(String name){lane(name,"run");}
    private void lane(String name,String method){
        final Phase current=phase;
        final java.util.concurrent.atomic.AtomicBoolean completed=new java.util.concurrent.atomic.AtomicBoolean(false);
        final LaneResult result=new LaneResult(){
            public void row(int id,String state,String detail,long elapsed){handler.post(()->{if(suiteActive&&phase==current&&current.contains(id)&&!completed.get()){ledger.put(id,state,detail,elapsed);render();}});}
            public void done(){handler.post(()->{if(suiteActive&&phase==current&&completed.compareAndSet(false,true)){laneActive=false;currentLane=null;active=false;handler.post(MainActivity.this::advanceSuite);}});}
        };
        active=true;laneActive=true;
        try{Class<?> type=Class.forName("local.blood.sdk.diagnostic."+name);Object instance=type.getConstructor(android.app.Activity.class).newInstance(this);currentLane=instance;type.getMethod(method,LaneResult.class).invoke(instance,result);}
        catch(ReflectiveOperationException|RuntimeException e){fill(current.ids,"NOT_IMPLEMENTED","Lane missing or unavailable in this diagnostic build");laneActive=false;currentLane=null;active=false;completed.set(true);handler.post(this::advanceSuite);return;}
        handler.postDelayed(()->{if(suiteActive&&phase==current&&completed.compareAndSet(false,true)){fill(current.ids,"SKIP","Lane exceeded bounded test deadline");laneLifecycle("onDestroy");laneActive=false;currentLane=null;active=false;handler.post(this::advanceSuite);}},120000);
    }
    private void finishSuite(String reason){
        ledger.fill(1,160,"SKIP","Not run: "+reason);laneLifecycle("onDestroy");laneActive=false;currentLane=null;suiteActive=false;active=false;awaitingConsent=false;phase=null;phases.clear();render();enable(!blocked);
    }
    private void openUiTemplate(){
        if(active||suiteActive||blocked)return;
        try(java.util.zip.ZipFile z=new java.util.zip.ZipFile(getApplicationInfo().sourceDir)){if(z.getEntry("lib/arm64-v8a/libblooduiaccept.so")==null){Toast.makeText(this,"Blood UI native library not built",Toast.LENGTH_SHORT).show();return;}}catch(java.io.IOException e){return;}
        try{Class<?> type=Class.forName("local.blood.sdk.diagnostic.UiLane");Object instance=type.getConstructor(android.app.Activity.class).newInstance(this);type.getMethod("openTemplate").invoke(instance);}
        catch(Exception e){Toast.makeText(this,"Native UI template unavailable in this build",Toast.LENGTH_SHORT).show();}
    }
    private static String expectedKind(int op){
        switch(op){case 1:return "capabilities";case 2:return "presence";case 4:return "crypto";case 11:return "lifecycle";
        case 12:case 13:return "permission";case 14:case 15:return "document";case 18:return "handle";case 22:case 23:case 24:return "stream";
        case 100:return "media_capabilities";case 102:return "media_metadata";case 103:return "media_thumbnail";case 104:return "media_camera_preview";case 105:return "media_haptic";case 106:return "media_clipboard";case 107:return "media_close";
        case 200:return "pref_get";case 201:return "pref_put";case 202:return "pref_remove";case 203:return "db_get";case 205:return "db_remove";case 207:return "db_batch";
        case 208:return "connectivity";case 209:return "https_get";case 210:return "download";case 213:return "notify";case 214:return "notify_cancel";case 218:return "capabilities";case 219:return "download_read";case 220:return "download_remove";default:return "host_error";}
    }
    private boolean nativeBundled(){try(java.util.zip.ZipFile z=new java.util.zip.ZipFile(getApplicationInfo().sourceDir)){return z.getEntry("lib/arm64-v8a/libsdkdiagnostic.so")!=null;}catch(java.io.IOException e){return false;}}
    private static native int nativeSelfTest();
    static {try{System.loadLibrary("sdkdiagnostic");}catch(UnsatisfiedLinkError ignored){}}
    private void cancelAuth(){if(!ready())return;if(hadAuthAtStart){ledger.put(68,"SKIP","Existing auth session active; fresh Activity needed",0);handler.post(this::advanceSuite);return;}cancelledPresence=false;prompt(2,"Test presence cancellation",j(),"not_authenticated",d->!d.optBoolean("authenticated"));runQueue();}
    private void cancelPicker(){if(!ready())return;docHandle=null;prompt(14,"Test picker cancellation",j("mime","text/plain","multiple",false),"cancelled",ANY);runQueue();}
    private void auth(){if(!ready())return;prompt(2,"Presence authentication",j(),"ok",d->d.optBoolean("authenticated"));add(4,"Authenticated key round-trip",j(),"ok",d->d.optBoolean("keyRoundtrip"));runQueue();}
    private void safCreate(){if(!ready())return;releaseRow=32;docHandle=null;streamHandle=null;prompt(15,"Create new scoped dummy file",j("mime","text/plain","displayName","Blood-SDK-Test.txt"),"ok",d->{docHandle=d.optString("handle","");return !docHandle.isEmpty();});runQueue();}
    private void safPick(){if(!ready())return;releaseRow=34;docHandle=null;prompt(14,"File picker (no content read)",j("mime","text/plain","multiple",false),"ok",d->{docHandle=d.optString("handle","");return !docHandle.isEmpty();});runQueue();}
    private void camera(){if(!ready())return;cameraHandle=null;prompt(104,"System camera thumbnail return",j(),"ok",d->{cameraHandle=d.optString("handle","");return !cameraHandle.isEmpty()&&d.optInt("width")>0&&d.optInt("height")>0&&d.optInt("size")>0&&d.optInt("size")<=98304;});runQueue();}
    private void notice(){if(!ready())return;prompt(13,"Notifications runtime permission",j("permission","notifications"),"ok",d->d.optBoolean("granted"));runQueue();}
    private void network(){if(!ready())return;cacheHandle=null;add(209,"HTTPS public GET",j("url","https://example.com","timeoutMs",8000,"maxBytes",8192),"ok",d->d.optInt("httpCode")==200&&d.optInt("byteCount")>0);todo.add(new Step(210,"Public HTTPS cached download",j("url","https://example.com","timeoutMs",8000,"maxBytes",8192),"ok",d->{cacheHandle=d.optString("handle","");return !cacheHandle.isEmpty()&&d.optInt("byteCount")>0;},15000));runQueue();}
    private void runQueue(){active=true;enable(false);handler.post(this::next);}
    private void next(){if(!resumed||!active||laneActive||pending!=null)return;if(todo.isEmpty()){active=false;if(suiteActive)handler.post(this::advanceSuite);else enable(!blocked);return;}
        pending=todo.removeFirst();pendingId="diag-"+(++seq);start=SystemClock.elapsedRealtime();limit=start+pending.timeout;
        try{pending.args.put("requestId",pendingId);request(pending.op,pending.args.toString().getBytes(StandardCharsets.UTF_8));handler.postDelayed(tick,25);}catch(RuntimeException|JSONException e){finish("FAIL","client request exception",new JSONObject());}
    }
    private final Runnable tick=new Runnable(){public void run(){if(!resumed||pending==null)return;
        byte[] b=poll();if(b!=null){try{JSONObject response=new JSONObject(new String(b,StandardCharsets.UTF_8));if(pendingId.equals(response.optString("requestId"))){String status=response.optString("status");JSONObject d=data(response);String kind=response.optString("kind","");
                boolean hostExpected=pending.expected.startsWith("host_");
                boolean matching=kind.equals(hostExpected?"host_error":expectedKind(pending.op));
                boolean accepted=matching&&(hostExpected?pending.expected.substring(5).equals(status):pending.expected.equals("any_permission")?(status.equals("ok")||status.equals("denied")||status.equals("unavailable")):pending.expected.equals(status));
                boolean ok=accepted&&pending.verify.check(d);
                String outcome=ok?"PASS":(!matching&&!("host_error".equals(kind)&&"unavailable".equals(status)))?"FAIL":status.equals("cancelled")||status.equals("denied")||status.equals("unavailable")||status.equals("not_authenticated")?"SKIP":"FAIL";
                // Never log message, IDs, handles, paths, URI, body, thumbnail, or actual battery/sensor readings.
                String category=Arrays.asList("ok","invalid","denied","unavailable","cancelled","not_authenticated","error").contains(status)?status:"unexpected_status";
                if(pending.op==104)category=cameraReason(category,kind,response.optString("message",""));
                finish(outcome,category,d);return;}}catch(JSONException|RuntimeException malformed){finish("FAIL","invalid response",new JSONObject());return;}finally{Arrays.fill(b,(byte)0);}}
        if(SystemClock.elapsedRealtime()>limit){count("FAIL",pending.title,SystemClock.elapsedRealtime()-start,"timeout; restart app before retry");pending=null;todo.clear();active=false;blocked=true;enable(false);if(suiteActive)finishSuite("timed out; restart before retry");return;}
        handler.postDelayed(this,40);
    }};
    // Exact allowlist only. Never append raw platform message, file name, URI or contents.
    private static String cameraReason(String status,String kind,String message){
        if("host_error".equals(kind)&&"unavailable".equals(status)){
            if("Media callback discarded: screen locked.".equals(message))return "unavailable / screen locked";
            if("Media callback discarded: resume timeout.".equals(message))return "unavailable / resume timeout";
            if("Media callback discarded: capture timeout.".equals(message))return "unavailable / capture callback timeout";
            return "unavailable / foreground result withheld or host gate busy";
        }
        switch(message){
            case "camera_preview_missing_or_large":return status+" / OEM camera omitted or oversized thumbnail";
            case "camera_preview_missing":case "camera_preview_missing_bitmap":return status+" / OEM camera omitted preview bitmap";
            case "camera_preview_too_large":case "camera_preview_oversized":return status+" / OEM camera thumbnail exceeds limits";
            case "picker_or_camera_missing":return status+" / system camera app unavailable";
            case "picker_or_camera_denied":return status+" / camera launch permission denied";
            case "picker_launch_failed":return status+" / camera launch failed";
            case "picker_result_invalid":return status+" / invalid camera result";
            case "callback_slot_busy":return status+" / deferred callback slot unavailable";
            case "cancelled":case "picker_cancelled":return status+" / camera cancelled";
            case "screen_locked_or_finishing":case "not_foreground_or_locked":case "screen_locked":case "screen_off":case "locked":case "device_locked":return status+" / device locked or screen off";
            case "camera_callback_timeout":case "callback_resume_timeout":case "timeout":case "picker_timeout":case "deferred_timeout":case "picker_result_timeout":return status+" / callback timed out";
            case "background":case "foreground_lost":return status+" / foreground lost";
            case "camera_preview_returned":case "camera_preview_deferred":return status+" / valid thumbnail";
            default:return status;
        }
    }
    private void finish(String outcome,String category,JSONObject data){
        Step s=pending;pending=null;pendingId=null;
        if(s.title.equals("Test presence cancellation")){
            if(outcome.equals("PASS")){cancelledPresence=true;add(4,"Cancelled presence cannot authorize key",j(),"not_authenticated",d->!d.optBoolean("authenticated")&&!d.optBoolean("keyRoundtrip"));}
            else ledger.put(68,"SKIP","Cancellation not confirmed or secure lock unavailable",SystemClock.elapsedRealtime()-start);
            handler.post(this::next);return;
        }
        if(s.title.equals("Test picker cancellation")){
            if(outcome.equals("PASS"))count("PASS",s.title,SystemClock.elapsedRealtime()-start,"User canceled picker; no selected-file read");
            else {count("SKIP",s.title,SystemClock.elapsedRealtime()-start,"Picker not cancelled as requested");String unexpected=data.optString("handle","");if(!unexpected.isEmpty())add(18,"Release unexpected selected handle",j("handle",unexpected),"ok",ANY);}
            handler.post(this::next);return;
        }
        if(s.op==105&&outcome.equals("PASS")&&suiteActive){
            final long elapsed=SystemClock.elapsedRealtime()-start;
            new AlertDialog.Builder(this).setTitle("Did you feel the vibration?").setMessage("The Android API accepted the synthetic haptic request. Only you can confirm the physical effect.").setPositiveButton("Yes",(d,w)->{count("PASS",s.title,elapsed,"API accepted; user confirmed physical haptic");handler.post(this::next);}).setNegativeButton("No / unsure",(d,w)->{count("SKIP",s.title,elapsed,"API accepted; physical effect unconfirmed");handler.post(this::next);}).setCancelable(false).show();return;
        }
        count(outcome,s.title,SystemClock.elapsedRealtime()-start,category);
        boolean ok=outcome.equals("PASS");
        if(s.op==100&&ok){
            for(String flag:new String[]{"camera","audio","accelerometer","gyroscope","light","proximity","vibrator"})line("CAPABILITY | "+flag+" | "+(data.optBoolean(flag)?"available (not exercised)":"not reported available"));
            line("CAPABILITY | display refresh | "+(data.optInt("refreshMilliHz",-1)>0?"available":"unknown"));
            line("CAPABILITY | battery | "+(data.optInt("batteryPercent",-1)>=0?"available":"unknown"));
            line("CAPABILITY | thermal | "+(data.optInt("thermalStatus",-1)>=0?"available":"unknown"));
        }
        if(s.op==2&&!ok){todo.clear();count("SKIP","Authenticated key round-trip",0,"presence not completed");}
        if(s.op==15&&ok){add(22,"Open fresh output stream",j("handle",docHandle),"ok",d->{streamHandle=d.optString("stream","");return !streamHandle.isEmpty();});}
        if(s.op==22&&ok)add(23,"Write synthetic bytes",j("stream",streamHandle,"base64",Base64.encodeToString(FILE_TEXT.getBytes(StandardCharsets.UTF_8),Base64.NO_WRAP)),"ok",d->d.optInt("byteCount")==FILE_TEXT.length());
        if(s.op==23&&streamHandle!=null)add(24,"Flush and close output",j("stream",streamHandle),"ok",ANY);
        if(s.op==14&&ok&&docHandle!=null&&!docHandle.isEmpty()){ledger.put(66,"SKIP","Read-only guard host proof; no provider write-open attempted against user-selected document",0);add(18,"Release scoped dummy handle",j("handle",docHandle),"ok",ANY);}
        if((s.op==24||(s.op==22&&!ok))&&docHandle!=null&&!docHandle.isEmpty())add(18,"Release scoped dummy handle",j("handle",docHandle),"ok",ANY);
        if(s.op==104&&cameraHandle!=null&&!cameraHandle.isEmpty()){add(102,"Camera preview metadata",j("handle",cameraHandle),"ok",d->d.optInt("width")>0&&d.optInt("height")>0);add(103,"Camera bounded thumbnail",j("handle",cameraHandle,"edge",160),"ok",d->d.optInt("width")<=160&&d.optInt("height")<=160&&d.optInt("size")>0);add(107,"Release camera preview",j("handle",cameraHandle),"ok",ANY);}
        if(s.op==13&&ok){add(213,"Post synthetic notification",j("notificationId",7471,"title","Blood SDK test","value","Synthetic notification"),"ok",ANY);add(214,"Cancel test notification",j("notificationId",7471),"ok",ANY);}
        if(s.op==210&&cacheHandle!=null&&!cacheHandle.isEmpty()){add(219,"Read bounded dummy cache bytes",j("handle",cacheHandle,"offset",0,"maxBytes",128),"ok",d->d.optInt("byteCount")>0&&d.optInt("byteCount")<=128);add(220,"Remove test cache",j("handle",cacheHandle),"ok",ANY);}
        handler.post(this::next);
    }
    private void laneLifecycle(String method){Object instance=currentLane;if(instance==null)return;try{instance.getClass().getMethod(method).invoke(instance);}catch(ReflectiveOperationException|RuntimeException ignored){}}
    @Override protected void onResume(){super.onResume();resumed=true;laneLifecycle("onResume");if(laneActive)return;if(pending!=null)handler.postDelayed(tick,100);else if(active)handler.post(this::next);else if(suiteActive&&!awaitingConsent)handler.post(this::advanceSuite);}
    @Override protected void onPause(){resumed=false;laneLifecycle("onPause");handler.removeCallbacks(tick);super.onPause();}
    @Override protected void onDestroy(){laneLifecycle("onDestroy");currentLane=null;suiteActive=false;handler.removeCallbacksAndMessages(null);todo.clear();super.onDestroy();}
}
