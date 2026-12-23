package local.shield;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.widget.CheckBox;
import java.nio.file.Files;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;

public final class VaultActivity extends Activity {
    private static final int AUTH = BiometricManager.Authenticators.BIOMETRIC_STRONG;
    private static ExecutorService boundedWorker() {
        return new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(1));
    }
    private static final ExecutorService WORKER = boundedWorker();
    private static final ExecutorService CANCEL = boundedWorker();

    private void submit(Runnable task) {
        try { WORKER.execute(task); }
        catch (RejectedExecutionException busy) { lock("Worker busy. Wait for the provider and retry."); }
    }
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable timeout = () -> lock("Request expired.");
    private TextView status, protection;
    private EditText password;
    private LinearLayout column;
    private Request current;
    private boolean resumed;
    private static final int CREATE = 41, OPEN = 42;
    private Uri selected;
    private int picker, selectedMode;
    private long selectedAt;
    private CheckBox credential, strongBox;
    private AlertDialog confirmation;

    enum Action {
        IMPORT("Import fixture as A"),
        VERIFY("Open and verify A"),
        EXPORT("Export A to private backup"),
        RESTORE("Restore private backup as B"),
        CHECK("Open and verify B"),
        SAVE("Export A to selected file"),
        RECOVER("Restore selected backup as B"),
        PURGE("Erase all local test slots and keys");
        final String title;
        Action(String title) { this.title = title; }
    }

    private static final class Request extends Operation {
        final Action action;
        CancellationSignal signal = new CancellationSignal();

        final CancellationSignal io = new CancellationSignal();
        final Uri uri;
        final boolean credential, strongBox;
        int auth = AUTH;
        byte[][] purge;
        Request(Action action, char[] secret, Uri uri, boolean credential, boolean strongBox) {
            super(secret, SystemClock::elapsedRealtime);
            this.action = action;
            this.uri = uri;
            this.credential = credential;
            this.strongBox = strongBox;
        }
    }

    private TextView line(String text, int size) {
        TextView label = new TextView(this);
        label.setTextSize(size);
        label.setText(text);
        column.addView(label);
        return label;
    }

    private void button(String text, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(text);
        button.setFilterTouchesWhenObscured(true);
        button.setOnClickListener(listener);
        column.addView(button);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (!Policy.allowed(1, 31, 0)) { finish(); return; }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if (android.os.Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false);
        ScrollView scroll = new ScrollView(this);
        column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(44,100,44,92);
        scroll.addView(column);
        line("Blood Shield", 30);
        line("Offline test vault • synthetic data only", 16);
        status = line("Locked. Import once, then verify each copy.", 18);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        protection = line("Backing reported at authorization", 14);
        credential = new CheckBox(this);
        credential.setText("Allow device credential on new keys and compatible prompts");
        credential.setFilterTouchesWhenObscured(true);
        column.addView(credential);
        strongBox = new CheckBox(this);
        strongBox.setText("Require verified StrongBox (API 31+)");
        strongBox.setFilterTouchesWhenObscured(true);
        strongBox.setEnabled(android.os.Build.VERSION.SDK_INT >= 31 &&
                getPackageManager().hasSystemFeature("android.hardware.strongbox_keystore"));
        column.addView(strongBox);
        for (Action a : Action.values()) {
            if (a == Action.SAVE) {
                line("Portable backup • choose a new local destination or an existing test backup first. " +
                        "Then enter your test passphrase above and confirm the matching action.", 16);
                button("Choose new destination", v -> pick(CREATE));
                button("Choose existing backup", v -> pick(OPEN));
            }
            if (a == Action.PURGE) {
                button("Show local diagnostics", v -> diagnostics());
                button(a.title, v -> confirmPurge());
                continue;
            }
            if (a == Action.EXPORT) {
                line("Use the same disposable passphrase for export and restore. " +
                        "Private backups stay inside this app.", 16);
                password = new EditText(this);
                password.setHint("12–128 printable ASCII characters");
                password.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                        | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
                password.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                        | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
                password.setFilters(new InputFilter[]{new InputFilter.LengthFilter(128)});
                password.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
                password.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO);
                password.setSaveEnabled(false);
                password.setLongClickable(false);
                column.addView(password);
            }
            button(a.title, v -> start(a));
        }
        button("Lock and cancel", v -> lock("Locked."));
        line("Each protected action requires fresh approval and locks again immediately. " +
                "Existing slots are never overwritten.", 14);
        setContentView(scroll);
    }

    private void diagnostics() {
        if (current != null || !resumed) return;
        lock("Checking…");
        boolean hardware = getPackageManager().hasSystemFeature("android.hardware.strongbox_keystore");
        boolean enrolled = getSystemService(BiometricManager.class).canAuthenticate(AUTH)
                == BiometricManager.BIOMETRIC_SUCCESS;
        submit(() -> {
            int count = 0;
            for (String id : new String[]{"01","02","03"})
                if (new File(getNoBackupFilesDir(), id).exists()) count++;
            String report = "API " + android.os.Build.VERSION.SDK_INT + " • StrongBox feature " +
                    hardware + " • strong biometric ready " + enrolled + " • occupied slots " + count + "/3";
            main.post(() -> {
                if (resumed && current == null && selected == null) status.setText(report);
            });
        });
    }

    private void pick(int mode) {
        if (current != null || picker != 0 || !resumed) return;
        lock("Choosing a local test document…");
        picker = mode;
        Intent pick = new Intent(mode == CREATE ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT)
                .setType(mode == CREATE ? "application/octet-stream" : "*/*")
                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_LOCAL_ONLY, true);
        if (mode == CREATE) pick.putExtra(Intent.EXTRA_TITLE, "shield-test.bsb");
        try { startActivityForResult(pick, mode); }
        catch (RuntimeException e) { picker = 0; lock("Document picker unavailable."); }
    }

    @Override protected void onActivityResult(int code, int result, Intent intent) {
        super.onActivityResult(code, result, intent);
        if (picker == 0 || code != picker) return;
        picker = 0;
        Uri uri = intent == null ? null : intent.getData();
        if (result != RESULT_OK || uri == null || !"content".equals(uri.getScheme())
                || !DocumentsContract.isDocumentUri(this, uri)) {
            lock("Selection cancelled or unsupported.");
            return;
        }
        selected = uri;
        selectedMode = code;
        selectedAt = SystemClock.elapsedRealtime();
        main.postDelayed(timeout, Operation.TIMEOUT);
        status.setText((code == CREATE ? "Destination" : "Backup") +
                " selected. Enter your test passphrase, then confirm the matching action.");
    }

    private void showConfirmation(String title, String body, String choice, Runnable proceed) {
        confirmation = new AlertDialog.Builder(this).setTitle(title).setMessage(body)
                .setPositiveButton(choice, (dialog, which) -> {
                    if (confirmation != dialog) return;
                    confirmation = null;
                    if (resumed) proceed.run();
                })
                .setNegativeButton("Cancel", (dialog, which) -> lock("Cancelled."))
                .setOnCancelListener(dialog -> lock("Cancelled.")).create();
        confirmation.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        confirmation.show();
        confirmation.getButton(AlertDialog.BUTTON_POSITIVE).setFilterTouchesWhenObscured(true);
    }

    private void confirmPurge() {
        if (!resumed || current != null) return;
        lock("Locked.");
        showConfirmation("Erase this demo?", "Deletes both local test records, private backup and demo keys. " +
                "External copies remain. This cannot be undone.", "Continue", () -> start(Action.PURGE));
    }

    @Override protected void onResume() { super.onResume(); resumed = true; }
    @Override protected void onPause() {
        resumed = false;
        if (password != null) lock("Locked.");
        super.onPause();
    }

    private void lock(String message) {
        selected = null;
        selectedMode = 0;
        if (confirmation != null) { confirmation.dismiss(); confirmation = null; }
        credential.setEnabled(true);
        strongBox.setEnabled(android.os.Build.VERSION.SDK_INT >= 31 &&
                getPackageManager().hasSystemFeature("android.hardware.strongbox_keystore"));
        Request old = current;
        current = null;
        main.removeCallbacks(timeout);
        password.getText().clear();
        password.setEnabled(true);
        if (old != null) {
            old.cancel();
            old.signal.cancel();
            // Provider cancellation may perform synchronous IPC. Keep it off the main thread.
            try { CANCEL.execute(old.io::cancel); }
            catch (RejectedExecutionException busy) {
                // Local cancellation already won. A blocked provider may still occupy the worker.
            }
            if (old.committing()) message = "Locked. Commit may have started. Check the destination.";
        }
        status.setText(message);
    }

    private void start(Action action) {
        if (current != null || !resumed) return;
        boolean portable = action == Action.SAVE || action == Action.RECOVER;
        if (portable && (selected == null || selectedMode != (action == Action.SAVE ? CREATE : OPEN)
                || SystemClock.elapsedRealtime() - selectedAt >= Operation.TIMEOUT)) {
            lock("Choose the matching document first.");
            return;
        }
        int modes = AUTH | (credential.isChecked() ? BiometricManager.Authenticators.DEVICE_CREDENTIAL : 0);
        if (getSystemService(BiometricManager.class).canAuthenticate(modes)
                != BiometricManager.BIOMETRIC_SUCCESS) {
            lock("Authentication unavailable. Check enrollment and selected options.");
            return;
        }
        boolean needsPassword = portable || action == Action.EXPORT || action == Action.RESTORE;
        char[] secret = new char[needsPassword ? password.length() : 0];
        password.getText().getChars(0, secret.length, secret, 0);
        password.getText().clear();
        if (needsPassword && secret.length < 12) {
            Arrays.fill(secret, '\0');
            lock("Enter a disposable passphrase first.");
            return;
        }
        password.setEnabled(false);
        credential.setEnabled(false);
        strongBox.setEnabled(false);
        Request request = new Request(action, secret, portable ? selected : null,
                credential.isChecked(), strongBox.isChecked());
        selected = null;
        main.removeCallbacks(timeout);
        current = request;
        status.setText("Preparing request…");
        main.postDelayed(timeout, Operation.TIMEOUT);
        submit(() -> prepare(request));
    }

    private void finishRequest(Request r, String message) {
        main.post(() -> {
            if (current == r) {
                current = null;
                r.cancel();
                lock(message);
            }
        });
    }

    private void prepare(Request r) {
        try {
            if (!r.valid()) return;
            boolean restore = r.action == Action.RESTORE || r.action == Action.RECOVER;
            boolean second = restore || r.action == Action.CHECK;
            boolean write = r.action == Action.IMPORT || restore;
            if (r.action == Action.PURGE) {
                r.purge = new byte[3][];
                for (int i=0; i<3; i++) {
                    File f = new File(getNoBackupFilesDir(), "0" + (i+1));
                    if (!Files.notExists(f.toPath())) r.purge[i] = Vault.read(f);
                }
                second = r.purge[0] == null;
                if (second && r.purge[1] == null) {
                    finishRequest(r, "No local record available for reset authorization.");
                    return;
                }
            }
            File slot = new File(getNoBackupFilesDir(), second ? "02" : "01");
            File backup = new File(getNoBackupFilesDir(), "03");
            if ((write && !Files.notExists(slot.toPath())) ||
                    (r.action == Action.EXPORT && !Files.notExists(backup.toPath()))) {
                finishRequest(r, "Destination occupied or unavailable. Nothing replaced.");
                return;
            }
            byte[] input = r.action == Action.PURGE ? r.purge[second ? 1 : 0] :
                    r.action == Action.RECOVER ? Portable.read(getContentResolver(), r.uri, r.io) :
                    write ? (second ? Vault.read(backup) : null) : Vault.read(slot);
            if (!r.valid()) return;
            SecretKey key = DeviceKeys.load(second, write, r.credential, r.strongBox);
            boolean allowsCredential = DeviceKeys.credential(key);
            if (write && allowsCredential != r.credential) {
                finishRequest(r, "Key already prepared. Match its credential setting and retry.");
                return;
            }
            if (r.credential && allowsCredential)
                r.auth |= BiometricManager.Authenticators.DEVICE_CREDENTIAL;
            String hardware = (second ? "B • " : "A • ") + DeviceKeys.protection(key) +
                    (r.auth == AUTH ? " • biometric only" : " • credential allowed");
            Cipher cipher;
            if (write) {
                cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.ENCRYPT_MODE, key);
            } else {
                cipher = Vault.decrypt(key, input);
            }
            File destination = r.action == Action.EXPORT ? backup : slot;
            main.post(() -> prompt(r, cipher, input, destination, hardware, false));
        } catch (Exception ignored) {
            finishRequest(r, "Locked. Check document, slot, Keystore, required backing and enrollment.");
        }
    }

    private void prompt(Request r, Cipher cipher, byte[] input, File destination, String hardware, boolean verifyRestore) {
        if (current != r || !resumed || !r.valid()) return;
        protection.setText(hardware);
        status.setText("Waiting for authorization…");
        try {
            BiometricPrompt.Builder builder = new BiometricPrompt.Builder(this)
                    .setTitle(verifyRestore ? "Verify and publish B" : r.action.title)
                    .setSubtitle(r.uri == null ? "Synthetic document • this app only" :
                            "Synthetic document • selected system provider " + r.uri.getAuthority())
                    .setAllowedAuthenticators(r.auth).setConfirmationRequired(true);
            if (r.auth == AUTH) builder.setNegativeButton("Cancel", getMainExecutor(), (dialog, which) -> {
                if (current == r) lock("Cancelled.");
            });
            CancellationSignal activeSignal = new CancellationSignal();
            r.signal = activeSignal;
            builder.build().authenticate(new BiometricPrompt.CryptoObject(cipher), activeSignal,
                getMainExecutor(), new BiometricPrompt.AuthenticationCallback() {
                    private boolean dispatched;
                    @Override public void onAuthenticationError(int code, CharSequence text) {
                        if (!dispatched && current == r && activeSignal == r.signal) lock("Authorization unavailable or cancelled.");
                    }
                    @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                        if (dispatched || activeSignal != r.signal || current != r || !resumed || !r.valid()) return;
                        dispatched = true;
                        if (result.getCryptoObject() == null || result.getCryptoObject().getCipher() != cipher) {
                            lock("Authorization mismatch.");
                            return;
                        }
                        status.setText("Verifying…");
                        if (verifyRestore) submit(() -> publishRestore(r, cipher, input, destination));
                        else submit(() -> execute(r, cipher, input, destination));
                    }
                });
        } catch (RuntimeException ignored) { lock("Prompt unavailable."); }
    }

    private static byte[] metadata() { return "fixture.txt|text/plain".getBytes(StandardCharsets.UTF_8); }
    private static byte[] data() { return "Disposable test document 01".getBytes(StandardCharsets.UTF_8); }
    private static void verify(Vault.Document doc) throws GeneralSecurityException {
        if (!Policy.allowed(1, 31, doc.data.length) || !Arrays.equals(doc.data, data()) || !Arrays.equals(doc.metadata, metadata()))
            throw new GeneralSecurityException();
    }

    private void confirmRestore(Request r, byte[] output, File destination) throws Exception {
        if (!r.valid()) throw new GeneralSecurityException();
        SecretKey key = DeviceKeys.load(true, false, r.credential, r.strongBox);
        Cipher verifyCipher = Vault.decrypt(key, output);
        String hardware = "B • " + DeviceKeys.protection(key);
        main.post(() -> {
            if (current != r || !r.valid() || !resumed) return;
            showConfirmation("Restore verified fixture?", "One synthetic text document. Bytes and metadata " +
                    "match. Verify with the separate B key before saving. Existing slots are preserved.",
                    "Verify and save", () -> prompt(r, verifyCipher, output, destination, hardware, true));
        });
    }

    private void publishRestore(Request r, Cipher cipher, byte[] output, File destination) {
        try {
            if (!r.valid()) throw new GeneralSecurityException();
            try (Vault.Document doc = Vault.open(cipher, output)) { verify(doc); }
            r.beginCommit();
            Vault.publish(destination, output);
            if (!Arrays.equals(output, Vault.read(destination))) throw new GeneralSecurityException();
            finishRequest(r, "Locked. B verified and saved. Source preserved.");
        } catch (Exception ignored) {
            finishRequest(r, "Recovery interrupted. Check B before retrying. Source preserved.");
        }
    }

    private void purge(Request r) throws Exception {
        r.beginCommit();
        for (int i=2; i>=0; i--) {
            File f = new File(getNoBackupFilesDir(), "0" + (i+1));
            if (r.purge[i] != null) Vault.deleteConfirmed(f, r.purge[i]);
            else if (!Files.notExists(f.toPath())) throw new GeneralSecurityException();
        }
        DeviceKeys.removeDemoKeys();
    }

    private void execute(Request r, Cipher cipher, byte[] input, File destination) {
        char[] secret = null;
        try {
            secret = r.takePassword();
            byte[] output = null;
            if (r.action == Action.IMPORT) {
                byte[] fixture = data();
                if (!Policy.allowed(1, 31, fixture.length)) throw new GeneralSecurityException();
                output = Vault.seal(cipher, metadata(), fixture);
            } else if (r.action == Action.RESTORE || r.action == Action.RECOVER) {
                try (Vault.Document doc = Vault.recover(input, secret)) {
                    verify(doc);
                    if (!r.valid()) throw new GeneralSecurityException();
                    output = Vault.seal(cipher, doc.metadata, doc.data);
                }
                confirmRestore(r, output, destination);
                return;
            } else {
                try (Vault.Document doc = Vault.open(cipher, input)) {
                    verify(doc);
                    if (r.action == Action.PURGE) {
                        purge(r);
                        finishRequest(r, "Local records, backup and demo keys erased. External copies remain.");
                        return;
                    }
                    if (r.action == Action.EXPORT || r.action == Action.SAVE) {
                        if (!r.valid()) throw new GeneralSecurityException();
                        output = Vault.backup(doc, secret);
                        if (!r.valid()) throw new GeneralSecurityException();
                        try (Vault.Document check = Vault.recover(output, secret)) { verify(check); }
                    }
                }
            }
            if (r.action == Action.SAVE) {
                Portable.publish(getContentResolver(), r.uri, output, r, r.io);
                finishRequest(r, "Locked. Encrypted external backup read back and verified.");
            } else if (output != null) {
                r.beginCommit();
                Vault.publish(destination, output);
                finishRequest(r, "Locked. Saved encrypted copy. Verify with the next step.");
            } else {
                finishRequest(r, "Locked. Bytes and metadata match the fixture.");
            }
        } catch (Exception ignored) {
            finishRequest(r, r.action == Action.PURGE ? "Reset incomplete. Check local slots and keys." :
                    "Locked. Check passphrase, integrity, keys and space. Verify any published copy.");
        } finally {
            if (secret != null) Arrays.fill(secret, '\0');
        }
    }
}
