import dev.blood.android.integration.RedactionReason;
public class RedactionReasonTest {
 public static void main(String[] args){
    int n=0;
    String[] kinds={"media_camera_preview","media_pick","host_error","crypto","media_thumbnail","secret_file",""};
    String[] statuses={"cancelled","unavailable","ok","denied","error",""};
    String[] messages={"screen_locked","screen_locked_or_finishing","not_foreground_or_locked","callback_resume_timeout","secret file path","content://private","raw bytes","",RedactionReason.LOCKED,RedactionReason.TIMEOUT};
    for(String kind:kinds)for(String status:statuses)for(String msg:messages){
        String want=RedactionReason.DEFAULT;
        if((kind.equals("media_camera_preview")||kind.equals("media_pick"))&&status.equals("cancelled")&&(msg.equals("screen_locked")||msg.equals("screen_locked_or_finishing")||msg.equals("not_foreground_or_locked")))want=RedactionReason.LOCKED;
        if((kind.equals("media_camera_preview")||kind.equals("media_pick"))&&status.equals("unavailable")&&msg.equals("callback_resume_timeout"))want=RedactionReason.TIMEOUT;
        if(kind.equals("host_error")&&status.equals("unavailable")&&msg.equals(RedactionReason.LOCKED))want=RedactionReason.LOCKED;
        if(kind.equals("host_error")&&status.equals("unavailable")&&msg.equals(RedactionReason.TIMEOUT))want=RedactionReason.TIMEOUT;
        if(!want.equals(RedactionReason.sanitized(kind,status,msg)))throw new AssertionError("redaction mismatch");
        n++;
    }
    System.out.println(n+" fixed-reason redaction cases PASS; no raw reason or payload copied");
 }
}
