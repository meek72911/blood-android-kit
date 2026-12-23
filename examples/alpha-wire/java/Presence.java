package local.family.vault.nativebridge;
import android.app.*;
import android.content.*;
import android.hardware.biometrics.*;
import android.os.*;

/** Reusable asynchronous device-presence prompt. Request codes reserved by caller.
 * Call from Activity main thread, relay onActivityResult, and cancel on lock.
 */
final class Presence {
    interface Callback {void result(boolean success);}
    final Activity activity;
    final Handler main;
    private final int credentialCode;
    private int credentialActive,credentialSequence;
    private CancellationSignal signal;
    private Callback callback;
    private long generation;
    private final Runnable timeout=()->finish(false);
    Presence(Activity a,Handler h,int code){activity=a;main=h;credentialCode=code;}
    boolean pending(){return callback!=null;}
    boolean secure(){KeyguardManager km=activity.getSystemService(KeyguardManager.class);return km!=null&&km.isDeviceSecure();}
    boolean notLocked(){KeyguardManager km=activity.getSystemService(KeyguardManager.class);return km!=null&&!km.isDeviceLocked();}
    void request(Callback cb){
        if(callback!=null)return;
        if(!secure()){cb.result(false);return;}
        callback=cb;long epoch=++generation;
        main.postDelayed(timeout,120000);
        try{
            signal=new CancellationSignal();
            new BiometricPrompt.Builder(activity).setTitle("Unlock").setSubtitle("Use device credential or strong biometric")
                .setAllowedAuthenticators(BiometricManager.Authenticators.DEVICE_CREDENTIAL|BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .build().authenticate(signal,activity.getMainExecutor(),new BiometricPrompt.AuthenticationCallback(){
                    @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r){if(epoch==generation)finish(true);}
                    @Override public void onAuthenticationError(int code,CharSequence message){if(epoch==generation)finish(false);}
                });
        }catch(Exception e){
            ++generation;
            if(signal!=null){signal.cancel();signal=null;}
            try{
                Intent intent=activity.getSystemService(KeyguardManager.class).createConfirmDeviceCredentialIntent("Unlock","Use your device screen lock");
                if(intent==null||credentialSequence>=1000)finish(false);else {credentialActive=credentialCode+(++credentialSequence);activity.startActivityForResult(intent,credentialActive);}
            }catch(Exception unavailable){finish(false);}
        }
    }
    boolean activityResult(int request,int result){
        if(request<=credentialCode||request>credentialCode+1000)return false;
        if(request==credentialActive&&callback!=null){credentialActive=0;finish(result==Activity.RESULT_OK);}return true;
    }
    private void finish(boolean success){
        Callback cb=callback;callback=null;credentialActive=0;++generation;main.removeCallbacks(timeout);
        CancellationSignal old=signal;signal=null;if(old!=null)old.cancel();
        if(cb!=null)cb.result(success);
    }
    void cancel(){callback=null;credentialActive=0;++generation;main.removeCallbacks(timeout);CancellationSignal old=signal;signal=null;if(old!=null)old.cancel();}
}
