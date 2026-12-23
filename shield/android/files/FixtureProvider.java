package local.shield;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.OpenableColumns;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

public final class FixtureProvider extends ContentProvider {
    static final String TYPE = "text/plain";
    static byte[] fixture() {
        return "Blood Shield disposable fixture 01\n".getBytes(StandardCharsets.UTF_8);
    }
    private static volatile Lease active;
    private static Uri granted;

    // Control methods run on the main thread. Provider callbacks run on Binder threads.
    static void revoke(Context context) {
        Lease lease = active;
        if (lease != null) lease.cancel();
        active = null;
        Uri uri = granted;
        granted = null;
        if (uri != null) context.revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }

    static Uri issue(Context app, int uid) {
        revoke(app);
        Uri uri = Uri.parse("content://" + app.getPackageName() + ".fixture/" + UUID.randomUUID());
        granted = uri;
        active = new Lease(uri.toString(), uid, SystemClock.elapsedRealtime());
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (uri.equals(granted)) revoke(app);
        }, Lease.TTL);
        return uri;
    }

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) { return TYPE; }
    @Override public Cursor query(Uri uri, String[] projection, String where, String[] args, String sort) {
        Lease lease = active;
        if (lease == null || !lease.accepts(uri.toString(), Binder.getCallingUid(), SystemClock.elapsedRealtime()))
            throw new SecurityException();
        String[] names = projection == null ?
                new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        MatrixCursor rows = new MatrixCursor(names, 1);
        MatrixCursor.RowBuilder row = rows.newRow();
        for (String name : names) {
            if (OpenableColumns.DISPLAY_NAME.equals(name)) row.add("fixture.txt");
            else if (OpenableColumns.SIZE.equals(name)) row.add(fixture().length);
            else row.add(null);
        }
        return rows;
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        Lease lease = active;
        if (!"r".equals(mode) || lease == null ||
                !lease.claim(uri.toString(), Binder.getCallingUid(), SystemClock.elapsedRealtime()))
            throw new FileNotFoundException();
        try {
            ParcelFileDescriptor[] ends = ParcelFileDescriptor.createPipe();
            try (ParcelFileDescriptor.AutoCloseOutputStream out =
                    new ParcelFileDescriptor.AutoCloseOutputStream(ends[1])) {
                out.write(fixture()); // Fixed 35 bytes, always smaller than an empty pipe.
            } catch (IOException e) {
                ends[0].close();
                throw e;
            }
            return ends[0];
        } catch (IOException e) {
            throw new FileNotFoundException();
        }
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String s, String[] a) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String s, String[] a) { throw new UnsupportedOperationException(); }
}
