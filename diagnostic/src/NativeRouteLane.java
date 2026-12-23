package local.blood.sdk.diagnostic;
import android.app.Activity;
import android.os.SystemClock;
import dev.blood.android.integration.IntegratedActivity;
public final class NativeRouteLane {
 private final IntegratedActivity host;
 public NativeRouteLane(Activity a){host=(IntegratedActivity)a;}
 public void run(LaneResult r){
  long start=SystemClock.elapsedRealtime();
  NativeRouteCheck fixture=new NativeRouteCheck(host);
  fixture.run((mask,state,detail)->{
   // A real successful roundtrip on ordinary Activity is still partial to NativeActivity acceptance.
   String honest=mask==7?"SKIP":state;
   r.row(96,honest,detail+"; mask="+mask,SystemClock.elapsedRealtime()-start);
   r.done();
  });
 }
}
