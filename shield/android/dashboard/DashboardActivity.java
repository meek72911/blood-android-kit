package local.shield;

import android.app.Activity;
import android.content.*;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.biometrics.BiometricManager;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import javax.crypto.*;

public final class DashboardActivity extends Activity {
    private static final int SAVE=53, INK=0xffeff4fa, MUTED=0xffb6c5d4, MINT=0xff68e4bc, BG=0xff0c1621;
    private static final int TOTAL=AutoChecks.COUNT+DeviceChecks.COUNT+10;
    private static final ExecutorService WORK=new ThreadPoolExecutor(0,1,5,TimeUnit.SECONDS,new SynchronousQueue<>());
    private static final ExecutorService SAVE_WORK=new ThreadPoolExecutor(0,1,5,TimeUnit.SECONDS,new SynchronousQueue<>());
    private final ArrayList<Button> manual=new ArrayList<>();
    private LinearLayout panel;
    private TextView status,count,log,notice;
    private ProgressBar progress;
    private Button start,copy,save;
    private TestReport current;
    private String report="",pending;
    private boolean foreground,benchmarking,saving;
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private TextView text(String s,int size,int color,boolean bold){
        TextView v=new TextView(this);
        v.setText(s); v.setTextSize(size); v.setTextColor(color);
        v.setPadding(0,dp(5),0,dp(5));
        if(bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        panel.addView(v);
        return v;
    }
    private Button button(LinearLayout parent,String s,boolean primary,View.OnClickListener action){
        Button b=new Button(this);
        b.setText(s); b.setAllCaps(false); b.setTextSize(primary?19:15);
        b.setTextColor(primary?BG:INK); b.setMinHeight(dp(primary?60:48));
        b.setFilterTouchesWhenObscured(true);
        b.setOnClickListener(action);
        GradientDrawable shape=new GradientDrawable();
        shape.setCornerRadius(dp(14)); shape.setColor(primary?MINT:0xff203347);
        b.setBackground(shape);
        boolean row=parent!=panel;
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(row?0:-1,-2,row?1:0);
        p.setMargins(0,dp(6),row?dp(6):0,dp(5)); parent.addView(b,p);
        return b;
    }
    private void launch(String s, Class<?> target){
        manual.add(button(panel,s,false,v->startActivity(new Intent(this,target))));
    }
    private void enabled(Button b,boolean on){b.setEnabled(on);b.setAlpha(on?1f:.48f);}
    private void controls(){
        boolean idle=current==null && pending==null && !benchmarking && !saving;
        start.setText(current==null?"Start Test":"Stop");
        enabled(start,pending==null && !benchmarking && !saving);
        enabled(copy,idle && !report.isEmpty());
        enabled(save,idle && !report.isEmpty());
        for(Button b:manual) enabled(b,idle);
    }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        Window w=getWindow();
        w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if(Build.VERSION.SDK_INT>=33)setRecentsScreenshotEnabled(false);
        ScrollView scroll=new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setOnApplyWindowInsetsListener((v,i)->{
            android.graphics.Insets x=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(x.left,x.top,x.right,x.bottom);
            return i;
        });
        panel=new LinearLayout(this); panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(20),dp(16),dp(20),dp(32));
        scroll.addView(panel);
        text("BLOOD SHIELD    /    04",13,MINT,true).setLetterSpacing(.13f);
        text("Offline security test",28,INK,true);
        text("Synthetic data only. No network or prompts during the automatic run.",15,MUTED,false);
        start=button(panel,"Start Test",true,v->{if(current==null)begin(false);else cancelRun();});
        manual.add(button(panel,"Retest storage",false,v->begin(true)));
        count=text("Ready   •   "+TOTAL+" report items",15,MINT,true);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(TOTAL); progress.setProgressTintList(android.content.res.ColorStateList.valueOf(MINT));
        panel.addView(progress,-1,dp(12));
        status=text("Keep this screen open while testing.",14,INK,false);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        LinearLayout row=new LinearLayout(this); panel.addView(row,-1,-2);
        copy=button(row,"Copy log",false,v->copyLog());
        save=button(row,"Save log",false,v->saveLog());
        notice=text("Screenshots are blocked. Copy or save only the sanitized report.",13,MUTED,false);
        text("Test log",18,INK,true);
        log=text("No run yet.",13,MUTED,false); log.setTypeface(Typeface.MONOSPACE);
        log.setSaveEnabled(false);
        log.setMaxLines(7);
        Button expand=button(panel,"Show full log",false,v->{
            boolean show=log.getMaxLines()==7;
            log.setMaxLines(show?Integer.MAX_VALUE:7);
            ((Button)v).setText(show?"Collapse log":"Show full log");
        });
        text("Manual checks",20,INK,true);
        text("These open separate demos. Android controls the prompts. Their outcomes do not change the automatic report.",14,MUTED,false);
        launch("Vault  •  biometrics and recovery",VaultActivity.class);
        launch("Approve a fictional action",FinanceActivity.class);
        launch("Files  •  picker and sharing",FilesActivity.class);
        launch("Calculator",CalculatorActivity.class);
        manual.add(button(panel,"Run offline benchmark",false,v->benchmark()));
        TextView bench=text("",14,MUTED,false);
        readings=bench;
        Object old=getLastNonConfigurationInstance();
        if(old instanceof String){
            report=(String)old;
            if(!report.isEmpty()){log.setText(report);count.setText("Previous report");}
        }
        controls();
        setContentView(scroll);
    }
    @Override protected void onResume(){super.onResume(); foreground=true;}
    @Override protected void onPause(){foreground=false; if(current!=null)cancelRun();super.onPause();}
    @Override public Object onRetainNonConfigurationInstance(){return report;}
    private void cancelRun(){
        current.cancel();
        enabled(start,false);
        status.setText("Stopping after this check…");
    }
    private void begin(boolean focused){
        if(!foreground || current!=null || pending!=null)return;
        String previous=report;report="";log.setText("Starting…");progress.setProgress(0);
        notice.setText("The report stays in memory until you copy or save it.");
        int total=focused?3:TOTAL;
        progress.setMax(total);
        TestReport session=new TestReport(total,(done,summary,body)->runOnUiThread(()->{
            if(isDestroyed())return;
            count.setText(done+" / "+total+" report items");
            status.setText(summary);progress.setProgress(done);
            log.setText(body);
            if(!body.contains("\nRUNNING ")) report=body;
        }));
        current=session;controls();
        final boolean secure=(getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)!=0;
        try{WORK.execute(()->execute(session,secure,focused));}
        catch(RejectedExecutionException busy){
            report=previous;log.setText(report);current=null; controls();status.setText("Worker busy. Try again shortly.");
        }
    }
    private void execute(TestReport s,boolean secure,boolean focused){
        boolean error=false;
        File dir=null;
        try {
            if(!focused)s.test("Secure window flag",()->{if(!secure)throw new AssertionError();});
            dir=Files.createTempDirectory(getNoBackupFilesDir().toPath(),"checks-").toFile();
            if(focused){ AutoChecks.storage(dir,s); return; }
            AutoChecks.run(dir,s);
            DeviceChecks.run(getApplicationContext(),dir,s);
            File owned=dir;
            s.test("Remove disposable fixtures",()->clear(owned));
            boolean bio=false,strong=false;
            try{
                bio=getSystemService(BiometricManager.class).canAuthenticate(
                    BiometricManager.Authenticators.BIOMETRIC_STRONG)==BiometricManager.BIOMETRIC_SUCCESS;
                strong=getPackageManager().hasSystemFeature("android.hardware.strongbox_keystore");
            }catch(RuntimeException ignored){}
            s.manual("Biometric authorization",bio);
            s.manual("StrongBox vault key",strong && Build.VERSION.SDK_INT>=31);
            s.manual("Credential or action confirmation",true);
            s.manual("Portable backup and second device",true);
            s.manual("Recipient URI grant and expiry",true);
            s.manual("Screen capture and accessibility",true);
            s.absent("Live attestation and account service");
            s.absent("Online TLS and remote authorization");
        } catch(InterruptedException stopped){s.cancel();}
        catch(Exception | LinkageError | AssertionError failure){error=true;}
        finally{
            try { if(dir!=null && dir.exists()) clear(dir); }catch(Exception ignored){error=true;}
            s.finish(error);
            runOnUiThread(()->{if(!isDestroyed() && current==s){current=null;controls();}});
        }
    }
    private static void clear(File dir)throws IOException{
        if(!Files.isSymbolicLink(dir.toPath()) && dir.isDirectory()){
            File[] children=dir.listFiles();
            if(children==null)throw new IOException();
            for(File child:children)clear(child);
        }
        Files.deleteIfExists(dir.toPath());
    }
    private void copyLog(){
        if(report.isEmpty() || current!=null)return;
        try{
            ClipData clip=ClipData.newPlainText("Shield test results",report);
            PersistableBundle extra=new PersistableBundle();
            extra.putBoolean("android.content.extra.IS_SENSITIVE",true);
            clip.getDescription().setExtras(extra);
            getSystemService(ClipboardManager.class).setPrimaryClip(clip);
            notice.setText("Copied. Paste into a trusted chat. Clipboard history may retain this log.");
        }catch(RuntimeException e){notice.setText("Clipboard unavailable. Use Save log.");}
    }
    private void saveLog(){
        if(report.isEmpty() || current!=null || pending!=null)return;
        pending=report; controls();
        try{
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/plain").putExtra(Intent.EXTRA_LOCAL_ONLY,true)
                .putExtra(Intent.EXTRA_TITLE,"Blood-Shield-Test.txt"),SAVE);
        }catch(RuntimeException e){pending=null;controls();notice.setText("No local file picker available.");}
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if(code!=SAVE)return;
        String snapshot=pending;pending=null;controls();
        android.net.Uri uri=data==null?null:data.getData();
        if(snapshot==null || result!=RESULT_OK || uri==null || !"content".equals(uri.getScheme())
                || !android.provider.DocumentsContract.isDocumentUri(this,uri)){
            notice.setText("Save cancelled.");return;
        }
        saving=true; controls();
        notice.setText("Saving to a new local document…");
        try{SAVE_WORK.execute(()->{
            try{
                byte[] bytes=snapshot.getBytes(StandardCharsets.UTF_8);
                if(bytes.length>16384)throw new IOException();
                ParcelFileDescriptor fd=getContentResolver().openFileDescriptor(uri,"rw");
                if(fd==null)throw new IOException();
                try(FileOutputStream out=new ParcelFileDescriptor.AutoCloseOutputStream(fd)){
                    if(fd.getStatSize()!=0 || out.getChannel().position()!=0)throw new IOException();
                    out.write(bytes);
                    out.getFD().sync();
                    if(fd.getStatSize()!=bytes.length)throw new IOException();
                }
                saved("Sanitized report saved.");
            }catch(Exception e){saved("Save failed. Check for a partial file or choose Copy log.");}
        });}catch(RejectedExecutionException busy){saved("Save busy. Try again.");}
    }
    private void saved(String message){
        runOnUiThread(()->{saving=false;controls();notice.setText(message);});
    }
    private TextView readings;
    private void benchmark(){
        benchmarking=true; controls();
        readings.setText("Measuring…");
        try{WORK.execute(()->{
            try{String summary=measure();runOnUiThread(()->readings.setText(summary));}
            catch(Exception e){runOnUiThread(()->readings.setText("Benchmark unavailable."));}
            finally{runOnUiThread(()->{benchmarking=false;controls();});}
        });}catch(RejectedExecutionException busy){benchmarking=false;controls();readings.setText("Worker busy.");}
    }
    private static String measure() throws Exception {
        byte[] test=new byte[65536];
        KeyGenerator generator=KeyGenerator.getInstance("AES");
        generator.init(256);
        SecretKey key=generator.generateKey();
        long[] times=new long[5];
        for(int i=-1;i<5;i++) {
            long start=System.nanoTime();
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE,key);
            byte[] sealed=Vault.seal(c,new byte[0],test);
            try(Vault.Document doc=Vault.open(Vault.decrypt(key,sealed),sealed)) {
                if(!Arrays.equals(test,doc.data)) throw new GeneralSecurityException();
            }
            if(i>=0) times[i]=(System.nanoTime()-start)/1000;
        }
        Arrays.sort(times);
        return "Local report • 64 KiB encrypted and verified\nMedian of 5 warm runs: "+times[2]+
            " µs\nSoftware key. No biometric timing or remote verification.";
    }
}
