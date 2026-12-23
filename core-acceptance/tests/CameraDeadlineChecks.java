import dev.blood.android.media.MediaPolicy;
import dev.blood.android.integration.RedactionReason;
/** Direct checks of the production main-thread PickerFence, not a real provider or Android Handler. */
public class CameraDeadlineChecks {
 static int n;
 static void eq(boolean x){if(!x)throw new AssertionError("check "+(n+1));n++;}
 public static void main(String[] argv){
  eq(MediaPolicy.CAMERA_CALLBACK_MS==120_000);
  MediaPolicy.PickerFence f=new MediaPolicy.PickerFence();
  // Timer wins -> late/duplicate result cannot consume. Then old timer cannot affect next camera.
  int first=f.begin();eq(f.consume(first));eq(!f.consume(first));eq(!f.accepts(first));
  int second=f.begin();eq(second>first);eq(!f.consume(first));eq(f.accepts(second));
  // Callback wins -> timer cannot consume it again.
  eq(f.consume(second));eq(!f.consume(second));
  // Explicit cancel / lock clears fence; stale timer and result safely ignored.
  int third=f.begin();f.clear();eq(!f.consume(third));int fourth=f.begin();eq(!f.consume(third));eq(f.consume(fourth));
  for(int i=0;i<300;i++){int code=f.begin();eq(code>fourth);eq(f.consume(code));eq(!f.consume(code));fourth=code;}
  eq(RedactionReason.CAMERA_TIMEOUT.equals(RedactionReason.sanitized("media_camera_preview","unavailable","camera_callback_timeout")));
  eq(RedactionReason.CAMERA_TIMEOUT.equals(RedactionReason.sanitized("host_error","unavailable",RedactionReason.CAMERA_TIMEOUT)));
  eq(RedactionReason.DEFAULT.equals(RedactionReason.sanitized("media_pick","unavailable","camera_callback_timeout")));
  eq(RedactionReason.DEFAULT.equals(RedactionReason.sanitized("media_camera_preview","unavailable","secret")));
  System.out.println(n+" camera deadline fence and redaction host checks passed; Android scheduling/provider NOT tested.");
 }
}
