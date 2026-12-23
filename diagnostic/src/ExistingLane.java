package local.blood.sdk.diagnostic;
import android.app.Activity;
import android.os.*;
import android.content.pm.PackageManager;

/** Remaining release checks with explicit honest prerequisites. */
public final class ExistingLane {
 private final Activity a;
 public ExistingLane(Activity a){this.a=a;}
 public void run(LaneResult r){
   String[] reasons={
     "Need explicit denial, re-request and observe rationale on fresh install",
     "Tested separately when undeclared permission exists",
     "Requires Android API30 runtime; this device API "+Build.VERSION.SDK_INT,
     "Need explicitly cancel a fixture picker; no document opened",
     "Requires user select verified synthetic fixture and permission for bounded read",
     "Requires two synthetic documents selected via picker",
     "Requires a dedicated synthetic folder chosen by user",
     "Requires explicit write permission to dedicated fixture folder",
     "Requires real read-only scoped document handle",
     "Host limit tests exist; physical stream/recursive release fixture pending",
     "Requires explicit cancellation of Android credential prompt",
     "Requires lock/auth expiry transition; no forced screen lock",
     "Deliberate pause/resume with controlled dummy payload needed",
     "Requires rotate during active picker",
     "Requires restart with controlled stale handle/ID",
     "Requires intentionally screen-off during synthetic camera callback",
     "Requires delayed camera callback fixture",
     "Requires camera provider omitting preview fixture",
     "Requires slow controlled IO + pause fixture",
     "Backup disabled and sanitized ledger; complete release privacy audit outstanding"
   };
   for(int i=0;i<reasons.length;i++)if(i!=1&&i!=2)r.row(i+58,"SKIP",reasons[i],0);
   r.done();
 }
}
