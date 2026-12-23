package local.blood.sdk.diagnostic;
import android.app.Activity;
/** Developer-host evidence is never promoted to an Android runtime PASS. */
public final class ToolingLane {
    private final Activity activity;
    public ToolingLane(Activity activity) { this.activity=activity; }
    public void run(LaneResult result) {
        final String[] base = {
            "Host pinned doctor evidence; phone cannot check desktop toolchain",
            "Host signed hello scaffold build available; fresh device build not tested",
            "Host APK package, SDK, ELF, alignment and certificate verification available",
            "Needs an explicitly authorized same-signer two-version install and synthetic data",
            "Needs actual 16 KiB Android runtime, not APK alignment alone",
            "Needs Android API 30 test device",
            "Needs Android API 35 test device",
            android.os.Build.VERSION.SDK_INT==37?"API37 device detected; local acceptance results logged separately, full platform matrix still pending":"Needs Android API37 device for this specific acceptance case",
            "Native link is host evidence; UI routing covered by separate lane",
            "Needs explicit authorized development ADB target",
            "Host sanitized log/runner fixtures; no actual device log captured",
            "Host metrics parser fixture only; no repeated physical performance run",
            "Host framestats parser fixture only; no real frame timing run"
        };
        final String[] host = {
            "Host workspace scaffold tool and synthetic layout checks; native multi-module build unverified",
            "Host manifest permission/export policy checks; full SDK manifest merge unverified",
            "Host Gradle/AndroidX dependency discovery; full Gradle sample build unverified",
            "Host machine-readable test runner fixtures; not an installed runtime test",
            "ADB instrumentation runner implemented; actual UI automation requires disposable target",
            "Host emulator prerequisite discovery; no emulator booted or isolated AVD run verified",
            "Perfetto capability path and jank parser available; no actual trace collected",
            "Host PID-scoped crash marker redaction fixtures; no actual crash/ANR run",
            "Explicit device signed reinstall+launch utility; true hot reload not implemented",
            "Battery context parser only; actual sustained energy comparison not run"
        };
        for(int i=0;i<base.length;i++) if(88+i!=96)result.row(88+i,"SKIP",base[i],0);
        for(int i=0;i<host.length;i++) result.row(145+i,"SKIP",host[i],0);
        result.done();
    }
}
