package local.shield;
import android.app.Activity;
import android.os.*;
import android.hardware.biometrics.*;
import android.security.keystore.*;
import android.view.WindowManager;
import android.widget.*;
import java.security.*;
import java.security.spec.ECGenParameterSpec;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

public final class FinanceActivity extends Activity {
    private static final ExecutorService worker = Executors.newSingleThreadExecutor();
    private static final String ALIAS = "shield.finance.fixture.v1";
    private CancellationSignal active;
    private TextView status;
    private Challenge pending;
    private boolean submitted;
    private final Handler ui = new Handler(Looper.getMainLooper());
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (!Policy.allowed(1,64,0)) { finish(); return; }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(48,112,48,48);
        status = new TextView(this);
        status.setTextSize(20);
        status.setText("Offline simulation only. No payment, account or remote service.");
        Button approve = new Button(this);
        approve.setText(Challenge.ACTION);
        approve.setFilterTouchesWhenObscured(true);
        approve.setOnClickListener(v -> start());
        box.addView(status);
        box.addView(approve);
        setContentView(box);
    }
    private void stop(CancellationSignal token,String message) {
        if (active != token || token==null) return;
        if (pending!=null) pending.revoke();
        pending=null;
        active=null;
        token.cancel();
        status.setText(message);
    }
    @Override protected void onPause() {
        stop(active,"Cancelled");
        super.onPause();
    }
    private void start() {
        if (active!=null) return;
        final CancellationSignal token=active=new CancellationSignal();
        ui.postDelayed(()->stop(token,"Expired"),60000);
        worker.execute(()->{
            try {
                KeyStore store=KeyStore.getInstance("AndroidKeyStore");
                store.load(null);
                if (!store.containsAlias(ALIAS)) {
                    KeyPairGenerator gen=KeyPairGenerator.getInstance("EC","AndroidKeyStore");
                    gen.initialize(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_SIGN)
                        .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
                        .setDigests(KeyProperties.DIGEST_SHA256)
                        .setUserAuthenticationRequired(true)
                        .setUserAuthenticationParameters(0,KeyProperties.AUTH_BIOMETRIC_STRONG).build());
                    gen.generateKeyPair();
                }
                Challenge c=new Challenge(store.getCertificate(ALIAS).getPublicKey(),SystemClock.elapsedRealtime());
                Signature s=Signature.getInstance("SHA256withECDSA");
                s.initSign((PrivateKey)store.getKey(ALIAS,null));
                ui.post(()->prompt(token,s,c));
            } catch(Exception e) { ui.post(()->stop(token,"Key unavailable")); }
        });
    }
    private void prompt(CancellationSignal token,Signature s,Challenge c) {
        if (active!=token) return;
        pending=c;
        submitted=false;
        try {
            new BiometricPrompt.Builder(this).setTitle(Challenge.ACTION)
                .setSubtitle("Offline simulation only")
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setConfirmationRequired(true)
                .setNegativeButton("Cancel",getMainExecutor(),(d,w)->stop(token,"Cancelled"))
                .build().authenticate(new BiometricPrompt.CryptoObject(s),token,getMainExecutor(),
                    new BiometricPrompt.AuthenticationCallback() {
                        public void onAuthenticationError(int code,CharSequence msg) { stop(token,"Unavailable or cancelled"); }
                        public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r) {
                            if (submitted || active!=token || r.getCryptoObject()==null || r.getCryptoObject().getSignature()!=s) return;
                            submitted=true;
                            worker.execute(()->{
                                try {
                                    if (token.isCanceled()) return;
                                    s.update(c.message());
                                    boolean ok=c.accept(s.sign(),SystemClock.elapsedRealtime());
                                    ui.post(()->stop(token,ok?"Local test verified. No funds moved.":"Rejected"));
                                } catch(Exception e) { ui.post(()->stop(token,"Rejected")); }
                            });
                        }
                    });
        } catch(RuntimeException e) { stop(token,"Unavailable"); }
    }
}
