package local.blood.sdk.diagnostic;

import android.app.AlertDialog;
import android.app.NativeActivity;
import android.content.res.Configuration;
import android.graphics.Insets;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Toast;

public final class UiTemplateActivity extends NativeActivity {
    private int dialogResult;
    private AlertDialog dialog;
    private boolean alive;
    private boolean fallback;
    private native void nativeWake();
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        alive=true;
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        View decor=getWindow().getDecorView();
        decor.setOnApplyWindowInsetsListener((view,insets)->{wake(); return insets;});
        decor.requestApplyInsets();
    }
    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        wake();
    }
    private void wake() {
        if (alive && !isFinishing()) {
            try { nativeWake(); } catch (UnsatisfiedLinkError e) { /* before native init */ }
        }
    }
    private int dp(int n) {
        float density=getResources().getDisplayMetrics().density;
        return Math.max(0,Math.min(65535,Math.round(n/Math.max(0.1f,density))));
    }
    public long getUiInsets() {
        WindowInsets wi=getWindow().getDecorView().getRootWindowInsets();
        if (wi==null) return 0;
        Insets i=wi.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
        return (long)dp(i.left) | ((long)dp(i.top)<<16) | ((long)dp(i.right)<<32) | ((long)dp(i.bottom)<<48);
    }
    public int getUiConfig() {
        Configuration c=getResources().getConfiguration();
        int scale=Math.max(850,Math.min(2000,Math.round(c.fontScale*1000)));
        if ((c.uiMode & Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES) scale|=65536;
        if (Settings.Global.getFloat(getContentResolver(),Settings.Global.ANIMATOR_DURATION_SCALE,1f)==0f) scale|=131072;
        return scale;
    }
    public int showUiDialog() {
        if (!alive || isFinishing() || dialog!=null || fallback) return 0;
        dialogResult=0;
        dialog=new AlertDialog.Builder(this).setTitle("Android dialog")
            .setMessage("Synthetic confirmation. No files or network touched.")
            .setPositiveButton("Confirm",(d,w)->complete(2))
            .setNegativeButton("Cancel",(d,w)->complete(3))
            .setOnCancelListener(d->complete(3)).create();
        dialog.show();
        return 1;
    }
    private void complete(int result) {
        dialog=null; dialogResult=result; wake();
    }
    public int takeUiDialogResult() { int r=dialogResult; dialogResult=0; return r; }
    public int showUiToast() {
        if (!alive || isFinishing()) return 0;
        Toast.makeText(this,"Blood UI test toast",Toast.LENGTH_SHORT).show();
        return 1;
    }
    public int uiRendererUnavailable() {
        if (fallback) return 0;
        fallback=true;
        // Schedule outside native renderer callbacks to avoid reentrant teardown.
        getWindow().getDecorView().post(()->{
            if (!alive || isFinishing()) return;
            new AlertDialog.Builder(this).setTitle("Renderer unavailable")
                .setMessage("Native Blood GPU rendering could not start. No software renderer is present; return to diagnostics.")
                .setPositiveButton("Return",(d,w)->finish()).setOnCancelListener(d->finish()).show();
        });
        return 1;
    }
    @Override protected void onDestroy() {
        alive=false;
        if(dialog!=null){dialog.dismiss();dialog=null;}
        super.onDestroy();
    }
}
