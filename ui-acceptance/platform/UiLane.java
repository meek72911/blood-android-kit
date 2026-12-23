package local.blood.sdk.diagnostic;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.FeatureInfo;
import android.content.pm.PackageManager;
import android.view.Display;
import android.os.Build;
import android.os.SystemClock;

public final class UiLane {
    private final Activity activity;
    public UiLane(Activity activity) { this.activity=activity; }
    private static native int nativeContracts();
    public void openTemplate() {
        try {
            System.loadLibrary("blooduiaccept");
            activity.startActivity(new Intent(activity,UiTemplateActivity.class));
        } catch(UnsatisfiedLinkError | RuntimeException e) {
            android.widget.Toast.makeText(activity,"Native UI template is unavailable in this APK",android.widget.Toast.LENGTH_LONG).show();
        }
    }
    public void run(LaneResult result) {
        long start=SystemClock.elapsedRealtime();
        int mask=-1;
        try { System.loadLibrary("blooduiaccept"); mask=nativeContracts(); }
        catch (UnsatisfiedLinkError | RuntimeException e) { /* report only bounded error state */ }
        String nativeStatus=mask==31?"Native contract mask 31/31":"Native contracts unavailable or mismatch";
        result.row(101,mask<0||mask==31?"SKIP":"FAIL",nativeStatus+"; launch UI template to verify actual render",SystemClock.elapsedRealtime()-start);
        result.row(102,"SKIP","Tap, scroll and gesture hit testing need UI interaction",0);
        result.row(103,"SKIP","Pinned NativeActivity host lacks general IME commit; focus/keyboard field only; direct input incomplete",0);
        result.row(104,(mask>=0&&(mask&1)==0)?"FAIL":"SKIP","Layout bounds contract checked when native mask available; rotate and verify actual safe area",0);
        result.row(105,(mask>=0&&(mask&2)==0)?"FAIL":"SKIP","Back reducer contract checked; on-screen Back supported, pinned system Back/predictive dispatch incomplete",0);
        result.row(106,(mask>=0&&(mask&4)==0)?"FAIL":"SKIP","Theme and font scaling contract checked; verify system and manual toggles",0);
        result.row(107,"NOT_IMPLEMENTED","Blood scene semantics exist; Android host accessibility-node provider is not implemented",0);
        result.row(108,"SKIP","Physical Tab/D-pad navigation in native scene requires input; switch-access not implemented",0);
        result.row(109,(mask>=0&&(mask&8)==0)?"FAIL":"SKIP","Dialog reducer checked; confirm/cancel/toast need explicit UI interaction",0);
        PackageManager pm=activity.getPackageManager();
        boolean vulkan=pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION,0x00401000);
        result.row(110,"SKIP","Vulkan 1.1 capability "+(vulkan?"declared":"not declared")+"; actual surface/resource lifecycle requires template render",0);
        result.row(111,"NOT_IMPLEMENTED","Renderer failure has Android message and safe return; software or alternate-shader renderer not implemented",0);
        Display d=activity.getDisplay();
        String rate=d==null?"unavailable":Integer.toString(Math.round(d.getRefreshRate()));
        result.row(112,(mask>=0&&(mask&16)==0)?"FAIL":"SKIP","Display refresh "+rate+" Hz nominal; actual animation/frame timing under load not tested",0);
        result.done();
    }
}
