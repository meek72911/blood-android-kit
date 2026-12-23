package local.blood.sdk.diagnostic;
import android.app.Activity;
import android.app.job.JobInfo;
import android.content.ComponentName;
import android.content.Intent;
import android.os.SystemClock;
import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import dev.blood.android.data.*;
/** One-click checks: only synthetic local data. External endpoints/account access never happen automatically. */
public final class DataLane {
  private final Activity activity;
  public DataLane(Activity a){activity=a;}
  public void run(LaneResult r){
    new Thread(()->{
      try{
        check(r,135,()->{String accept=DataExtendedPolicy.wsAccept("dGhlIHNhbXBsZSBub25jZQ==");if(!accept.equals("s3pPLMBiTxaQ9kYGzzhZRbK+xOo="))throw new AssertionError();return "SKIP|WSS handshake/frame implementation; no approved WSS endpoint";});
        check(r,136,()->{if(!DataExtendedPolicy.retryable(503)||DataExtendedPolicy.retryable(401)||DataExtendedPolicy.retryDelay(2,1)!=1000)throw new AssertionError();return "SKIP|bounded retry/backoff verified by vectors; live failure endpoint unavailable";});
        check(r,137,()->{DataExtended.Credential c=new DataExtended.Credential("https://example.test","dummy-alpha".toCharArray());c.close();return "SKIP|origin-scoped credential create/revoke; no authentication endpoint";});
        check(r,138,()->{if(DataExtendedPolicy.rangeLength("bytes 4-7/8",4,8)!=4)throw new AssertionError();return "SKIP|range/ETag/hash validation compiled; interrupted server fixture unavailable";});
        check(r,139,()->{byte[] fixture="synthetic".getBytes(StandardCharsets.UTF_8);DataExtendedPolicy.Consent c=new DataExtendedPolicy.Consent("https://example.test/upload",fixture,0);if(!c.consume("https://example.test/upload",fixture,1)||c.consume("https://example.test/upload",fixture,2))throw new AssertionError();return "SKIP|consent replay rejected; no user consent or endpoint; no upload";});
        check(r,140,()->{ExtendedPlatform.ScopedBinder b=new ExtendedPlatform.ScopedBinder();if(!"synthetic".equals(b.echo("synthetic")))throw new AssertionError();return "SKIP|same-process Binder echo passed; independent app/UID test absent";});
        check(r,141,()->{JobInfo j=ExtendedPlatform.constrainedJob(42,new ComponentName(activity,DataLane.class),true,true,1000);if(j.getNetworkType()!=JobInfo.NETWORK_TYPE_UNMETERED||!j.isRequireCharging()||j.isPersisted())throw new AssertionError();return "SKIP|JobInfo constraints checked; no actual scheduler/restart test";});
        check(r,142,()->{Intent i=ExtendedPlatform.providerOpen("application/pdf");if(!Intent.ACTION_OPEN_DOCUMENT.equals(i.getAction()))throw new AssertionError();return "SKIP|scoped SAF adapter compiled; no chosen cloud account/provider";});
        check(r,143,()->{ExtendedRecords s=new ExtendedRecords(activity,UUID.randomUUID().toString());byte[] b="synthetic".getBytes(StandardCharsets.UTF_8);try{s.create(b);if(!Arrays.equals(b,s.read())||!s.diagnosticTamperReject())throw new AssertionError();return "PASS|OS Keystore private synthetic record roundtrip and ciphertext tamper rejection";}finally{s.revoke();}});
        check(r,144,()->{ExtendedRecords s=new ExtendedRecords(activity,UUID.randomUUID().toString());byte[] b="rotation".getBytes(StandardCharsets.UTF_8);try{s.create(b);s.rotate();if(!Arrays.equals(b,s.read())||!s.diagnosticTamperReject())throw new AssertionError();s.revoke();boolean denied=false;try{s.read();}catch(Exception expected){denied=true;}if(!denied)throw new AssertionError();return "SKIP|rotation/revoke/tamper checked; nonexportable key has no recovery/restore implementation";}finally{s.revoke();}});
      }finally{activity.runOnUiThread(r::done);}
    },"sdk-data-acceptance").start();
  }
  private interface Check {String run()throws Exception;}
  private void check(LaneResult r,int id,Check f){long t=SystemClock.elapsedRealtime();String line;try{line=f.run();}catch(Throwable e){line="FAIL|synthetic check failed: "+e.getClass().getSimpleName();}String[] parts=line.split("\\|",2);long elapsed=SystemClock.elapsedRealtime()-t;activity.runOnUiThread(()->r.row(id,parts[0],parts[1],elapsed));}
}
