package local.blood.gradlesample;
import androidx.activity.ComponentActivity;
import android.os.Bundle;
import android.widget.TextView;
public final class MainActivity extends ComponentActivity {
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        TextView view=new TextView(this);
        try {
            System.loadLibrary("bloodapp");
            view.setText("Native Blood answer: " + nativeAnswer());
        } catch (UnsatisfiedLinkError unavailable) {
            view.setText("Blood native fixture unavailable");
        }
        setContentView(view);
    }
    private static native int nativeAnswer();
}
