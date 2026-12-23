package local.shield;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.DataInputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public final class FilesActivity extends Activity {
    private static final int OPEN = 12;
    private static final ThreadPoolExecutor READER = new ThreadPoolExecutor(
            0, 1, 5, TimeUnit.SECONDS, new SynchronousQueue<>());
    private TextView status;
    private LinearLayout column;

    private void button(String label, View.OnClickListener action) {
        Button control = new Button(this);
        control.setText(label);
        control.setFilterTouchesWhenObscured(true);
        control.setOnClickListener(action);
        column.addView(control);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (!Policy.allowed(1, 32, 0)) { finish(); return; }
        ScrollView scroll = new ScrollView(this);
        column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(40,100,40,80);
        scroll.addView(column);
        TextView header = new TextView(this);
        header.setTextSize(22);
        header.setText("Fixture files\n\nOnly select the supplied test file. " +
                "Sharing always sends a generated copy of the built-in fixture.");
        column.addView(header);
        button("Check fixture.txt with system picker", v -> {
            try {
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType(FixtureProvider.TYPE), OPEN);
            } catch (RuntimeException e) { status.setText("Picker unavailable."); }
        });
        button("Share built-in fixture", v -> recipients());
        button("Revoke outstanding access", v -> {
            FixtureProvider.revoke(this);
            status.setText("Future opens blocked. Existing copies cannot be withdrawn.");
        });
        status = new TextView(this);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setTextSize(18);
        column.addView(status);
        setContentView(scroll);
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != OPEN) return;
        Uri uri = data == null ? null : data.getData();
        if (result != RESULT_OK || uri == null || !"content".equals(uri.getScheme())
                || (getPackageName()+".fixture").equals(uri.getAuthority())) {
            status.setText("Selection cancelled or unsupported.");
            return;
        }
        status.setText("Checking…");
        try {
            READER.execute(() -> {
                byte[] expected = FixtureProvider.fixture();
                byte[] sample = new byte[expected.length];
                boolean matches = false;
                try (DataInputStream input = new DataInputStream(getContentResolver().openInputStream(uri))) {
                    input.readFully(sample);
                    matches = input.read() == -1 && Arrays.equals(expected, sample)
                            && Policy.allowed(1, 32, sample.length);
                } catch (Exception ignored) {
                    matches = false;
                } finally {
                    Arrays.fill(sample, (byte) 0);
                }
                String resultText = matches ? "Fixture matches." : "Unreadable or different file.";
                runOnUiThread(() -> { if (!isDestroyed()) status.setText(resultText); });
            });
        } catch (RuntimeException e) { status.setText("Reader busy."); }
    }

    private void recipients() {
        Intent filter = new Intent(Intent.ACTION_SEND).setType(FixtureProvider.TYPE);
        ArrayList<ActivityInfo> choices = new ArrayList<>();
        ArrayList<String> names = new ArrayList<>();
        for (ResolveInfo result : getPackageManager().queryIntentActivities(filter, PackageManager.MATCH_DEFAULT_ONLY)) {
            ActivityInfo info = result.activityInfo;
            if (info == null || !info.exported || info.applicationInfo.uid == getApplicationInfo().uid) continue;
            choices.add(info);
            names.add(info.packageName + "\n" + info.name);
        }
        if (choices.isEmpty()) { status.setText("No compatible recipient."); return; }
        new AlertDialog.Builder(this).setTitle("Choose a test recipient")
                .setItems(names.toArray(new String[0]), (dialog, i) -> {
                    ActivityInfo selected = choices.get(i);
                    new AlertDialog.Builder(this).setTitle("Share fixture.txt?")
                            .setMessage(names.get(i) + "\nOne read within 60 seconds. The app can keep or forward a copy.")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Share", (d, id) -> send(selected)).show();
                }).setNegativeButton("Cancel", null).show();
    }

    private void send(ActivityInfo selected) {
        try {
            ComponentName target = new ComponentName(selected.packageName, selected.name);
            int uid = selected.applicationInfo.uid;
            if (getPackageManager().getActivityInfo(target, 0).applicationInfo.uid != uid)
                throw new SecurityException();
            Uri uri = FixtureProvider.issue(getApplicationContext(), uid);
            Intent intent = new Intent(Intent.ACTION_SEND).setType(FixtureProvider.TYPE)
                    .setComponent(target).putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            intent.setClipData(ClipData.newRawUri("fixture", uri));
            startActivity(intent);
            status.setText("One read granted for up to 60 seconds.");
        } catch (Exception e) {
            FixtureProvider.revoke(this);
            status.setText("Unable to grant access.");
        }
    }
}
