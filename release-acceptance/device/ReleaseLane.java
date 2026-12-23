package local.blood.sdk.diagnostic;

import android.app.Activity;
import android.content.pm.*;
import android.os.*;
import android.security.NetworkSecurityPolicy;
import java.security.MessageDigest;
import java.util.Arrays;

/** Device-side evidence for release-process checks. Host acceptance is never reported as device PASS. */
public final class ReleaseLane {
    private final Activity activity;
    public ReleaseLane(Activity activity){this.activity=activity;}
    private static long elapsed(long start){return Math.max(0,SystemClock.elapsedRealtime()-start);}
    public void run(LaneResult result){
        try{
            result.row(155,"SKIP","Host-only reproducibility gate. Deterministic source envelope can be checked on a build host; fresh pinned native/APK rebuild equality is not a phone diagnostic.",0);
            result.row(156,"SKIP","Host-only SBOM/source-license/checksum/credential-pattern scan. Does not inspect arbitrary phone files or assert complete vulnerability review.",0);
            signing(result);
            result.row(158,"SKIP","Host CI plan and regression commands; no remote CI or physical device matrix run by this phone.",0);
            result.row(159,"SKIP","Independent synthetic Blood SDK consumer is verified in host tooling; this diagnostic is not independent application migration proof.",0);
            reliability(result);
        }finally{result.done();}
    }
    private void signing(LaneResult result){
        long start=SystemClock.elapsedRealtime();
        try{
            PackageInfo p=activity.getPackageManager().getPackageInfo(activity.getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES);
            Signature[] certs=p.signingInfo==null?null:p.signingInfo.getApkContentsSigners();
            if(certs==null||certs.length<1||p.applicationInfo==null){result.row(157,"FAIL","Installed diagnostic package signing metadata unavailable.",elapsed(start));return;}
            byte[] digest=MessageDigest.getInstance("SHA-256").digest(certs[0].toByteArray());
            StringBuilder shortHash=new StringBuilder();
            for(int i=0;i<6;i++)shortHash.append(String.format(java.util.Locale.ROOT,"%02x",digest[i]&0xff));
            Arrays.fill(digest,(byte)0);
            result.row(157,"SKIP","Own installed package metadata present: versionCode="+p.getLongVersionCode()+", targetApi="+p.applicationInfo.targetSdkVersion+
                ", minApi="+p.applicationInfo.minSdkVersion+", current signer count="+certs.length+", certificate SHA-256 prefix="+shortHash+
                ". This is not trusted-signer comparison or upgrade/rollback data validation; no uninstall/downgrade attempted.",elapsed(start));
        }catch(Exception unavailable){result.row(157,"SKIP","Installed-package signing metadata unavailable; host APK pair verification required.",elapsed(start));}
    }
    private void reliability(LaneResult result){
        long start=SystemClock.elapsedRealtime();
        try{
            PackageInfo p=activity.getPackageManager().getPackageInfo(activity.getPackageName(),PackageManager.GET_PERMISSIONS);
            ApplicationInfo a=p.applicationInfo;
            boolean broad=false;
            if(p.requestedPermissions!=null)for(String permission:p.requestedPermissions){
                if(permission.equals("android.permission.MANAGE_EXTERNAL_STORAGE")||
                   permission.equals("android.permission.WRITE_SECURE_SETTINGS")||
                   permission.equals("android.permission.READ_PRIVILEGED_PHONE_STATE"))broad=true;
            }
            if(broad){result.row(160,"FAIL","Diagnostic requests a broad or privileged permission outside the intended policy.",elapsed(start));return;}
            boolean backup=(a.flags&ApplicationInfo.FLAG_ALLOW_BACKUP)!=0;
            boolean debug=(a.flags&ApplicationInfo.FLAG_DEBUGGABLE)!=0;
            boolean clear=NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted();
            byte[] synthetic=new byte[1024];MessageDigest md=MessageDigest.getInstance("SHA-256");
            long benchStart=SystemClock.elapsedRealtimeNanos();
            for(int i=0;i<1000;i++){synthetic[0]=(byte)i;byte[] d=md.digest(synthetic);Arrays.fill(d,(byte)0);}
            long micros=(SystemClock.elapsedRealtimeNanos()-benchStart)/1000L;Arrays.fill(synthetic,(byte)0);
            result.row(160,"SKIP","Own app manifest posture: broad privileged permissions absent; backup="+backup+", debug="+debug+
                ", global cleartext="+clear+". Synthetic platform SHA-256: 1000 x 1 KiB in "+micros+
                " us (not app performance or E2E reliability). Independent security review, sustained device regression and real workload remain required.",elapsed(start));
        }catch(Exception|OutOfMemoryError unavailable){result.row(160,"SKIP","Manifest/synthetic timing unavailable; independent host and real device reliability checks required.",elapsed(start));}
    }
}
