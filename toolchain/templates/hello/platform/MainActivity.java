package local.blood.hello;
public final class MainActivity extends android.app.Activity {
    static { System.loadLibrary("bloodapp"); }
    private native int nativeAnswer();
    @Override public void onCreate(android.os.Bundle state) {
        super.onCreate(state);
        android.widget.TextView text = new android.widget.TextView(this);
        text.setText("Blood native answer: " + nativeAnswer());
        text.setPadding(40,40,40,40);
        setContentView(text);
    }
}
