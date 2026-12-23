package local.shield;

import android.app.Activity;
import android.content.Intent;
import android.hardware.biometrics.BiometricManager;
import android.os.*;
import android.view.WindowManager;
import android.widget.*;
import java.security.*;
import java.util.Arrays;
import java.util.concurrent.*;
import javax.crypto.*;

public final class DashboardActivity extends Activity {
    private LinearLayout panel;
    private TextView readings;
    private static final ExecutorService worker = new ThreadPoolExecutor(
        0,1,5,TimeUnit.SECONDS,new SynchronousQueue<>());
    private void launch(String title, Class<?> target) {
        Button button=new Button(this);
        button.setText(title);
        button.setFilterTouchesWhenObscured(true);
        button.setOnClickListener(v->startActivity(new Intent(this,target)));
        panel.addView(button);
    }
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        ScrollView scroll=new ScrollView(this);
        panel=new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(44,92,44,60);
        scroll.addView(panel);
        TextView header=new TextView(this);
        header.setTextSize(26);
        header.setText("Blood Shield  /  Local lab");
        panel.addView(header);
        TextView info=new TextView(this);
        info.setTextSize(16);
        boolean bio=getSystemService(BiometricManager.class).canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_STRONG)==BiometricManager.BIOMETRIC_SUCCESS;
        info.setText("Synthetic data only  •  API "+Build.VERSION.SDK_INT+
            "\nStrong biometric ready: "+bio+
            "\nStrongBox advertised: "+getPackageManager().hasSystemFeature("android.hardware.strongbox_keystore")+
            "\nNo Internet permission. The vault reports actual key backing.\n");
        panel.addView(info);
        launch("Calculator",CalculatorActivity.class);
        launch("Files • share a test fixture",FilesActivity.class);
        launch("Vault • import, lock and recover",VaultActivity.class);
        launch("Fictional approval",FinanceActivity.class);
        Button probe=new Button(this);
        probe.setText("Run offline benchmark");
        readings=new TextView(this);
        readings.setAccessibilityLiveRegion(1);
        panel.addView(probe);
        panel.addView(readings);
        probe.setOnClickListener(v->{
            probe.setEnabled(false);
            try { worker.execute(()->{
                String result;
                try { result=measure(); }
                catch(Exception e) { result="Benchmark unavailable"; }
                String summary=result;
                runOnUiThread(()->{ if (!isDestroyed()) {
                    readings.setText(summary);
                    probe.setEnabled(true);
                }});
            }); } catch (RejectedExecutionException e) {
                readings.setText("Worker busy. Retry later.");
                probe.setEnabled(true);
            }
        });
        setContentView(scroll);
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
