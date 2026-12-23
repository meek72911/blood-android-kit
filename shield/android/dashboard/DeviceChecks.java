package local.shield;

import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.os.Process;
import android.security.NetworkSecurityPolicy;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.system.Os;
import android.system.StructStat;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyStore;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Disposable Android integration checks. None of these exercise biometric authorization. */
final class DeviceChecks {
    static final int COUNT = 10;
    private static final String APP = "local.shield.autotest4";
    private static final String STORE = "AndroidKeyStore";
    private static final String GCM = "AES/GCM/NoPadding";
    private static final byte[] SAMPLE = "shield-test-row-v1".getBytes(StandardCharsets.UTF_8);

    private static void require(boolean ok) {
        if (!ok) throw new IllegalStateException("Device check failed");
    }

    @SuppressWarnings("deprecation")
    private static PackageInfo installed(Context app, int flags) throws Exception {
        return app.getPackageManager().getPackageInfo(app.getPackageName(), flags);
    }

    @SuppressWarnings("deprecation")
    static void run(Context app, File dir, AutoChecks.Sink sink) throws Exception {
        sink.test("Installed package, version and SDK bounds", () -> {
            PackageInfo p = installed(app, 0);
            require(APP.equals(p.packageName) && p.getLongVersionCode() == 4 &&
                    "4.0-test".equals(p.versionName) && p.applicationInfo.minSdkVersion == 30 &&
                    p.applicationInfo.targetSdkVersion == 35);
        });
        sink.test("Backup, debug and cleartext disabled", () -> {
            int flags = installed(app, 0).applicationInfo.flags;
            require((flags & (ApplicationInfo.FLAG_ALLOW_BACKUP | ApplicationInfo.FLAG_DEBUGGABLE |
                    ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC | ApplicationInfo.FLAG_TEST_ONLY)) == 0);
            require(!NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted());
        });
        sink.test("Only biometric permission requested, Internet denied", () -> {
            String[] requested = installed(app, PackageManager.GET_PERMISSIONS).requestedPermissions;
            require(Arrays.equals(requested, new String[]{android.Manifest.permission.USE_BIOMETRIC}));
            require(app.checkSelfPermission(android.Manifest.permission.INTERNET) ==
                    PackageManager.PERMISSION_DENIED);
        });
        sink.test("Launcher-only export and private sharing provider", () -> {
            PackageInfo p = installed(app, PackageManager.GET_ACTIVITIES | PackageManager.GET_PROVIDERS |
                    PackageManager.GET_SERVICES | PackageManager.GET_RECEIVERS |
                    PackageManager.MATCH_DISABLED_COMPONENTS);
            require(p.activities != null && p.activities.length == 5 &&
                    (p.receivers == null || p.receivers.length == 0) &&
                    (p.services == null || p.services.length == 0));
            Set<String> expected = new HashSet<>(Arrays.asList("local.shield.DashboardActivity",
                    "local.shield.VaultActivity", "local.shield.FilesActivity",
                    "local.shield.FinanceActivity", "local.shield.CalculatorActivity"));
            for (ActivityInfo activity : p.activities) {
                require(expected.remove(activity.name) &&
                        activity.exported == "local.shield.DashboardActivity".equals(activity.name) &&
                        (activity.flags & ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS) != 0);
            }
            require(expected.isEmpty() && p.providers != null && p.providers.length == 1);
            ProviderInfo provider = p.providers[0];
            require(!provider.exported && provider.grantUriPermissions &&
                    (APP + ".fixture").equals(provider.authority) &&
                    "local.shield.FixtureProvider".equals(provider.name));
        });
        sink.test("App UID and private temporary file mode", () -> {
            require(installed(app, 0).sharedUserId == null && app.getApplicationInfo().uid == Process.myUid());
            File probe = temporary(app, dir);
            try {
                Files.write(probe.toPath(), SAMPLE);
                StructStat info = Os.stat(probe.getPath());
                require(info.st_uid == Process.myUid() && (info.st_mode & 0007) == 0 &&
                        Arrays.equals(Files.readAllBytes(probe.toPath()), SAMPLE));
            } finally {
                Files.delete(probe.toPath());
            }
            require(Files.notExists(probe.toPath()));
        });
        sink.test("AndroidKeyStore GCM round trip and key deletion", () -> withKey(key -> {
            Sealed first = new Sealed(key);
            Sealed second = new Sealed(key);
            require(key.getEncoded() == null && !Arrays.equals(first.iv, second.iv));
            require(Arrays.equals(SAMPLE, first.open(key, 1)) && Arrays.equals(SAMPLE, second.open(key, 1)));
        }));
        sink.test("AndroidKeyStore rejects altered tag and row identity", () -> withKey(key -> {
            Sealed data = new Sealed(key);
            require(Arrays.equals(SAMPLE, data.open(key, 1)));
            data.reject(key, 2);
            data.body[data.body.length - 1] ^= 1;
            data.reject(key, 1);
        }));
        sink.test("SQLite rolls back an interrupted row update", () -> database(app, dir, file -> {
            try (SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(file, null)) {
                db.execSQL("CREATE TABLE states (id INTEGER PRIMARY KEY, revision INTEGER NOT NULL)");
                db.execSQL("INSERT INTO states VALUES (?,?)", new Object[]{1, 7});
                db.beginTransaction();
                try {
                    db.execSQL("UPDATE states SET revision=? WHERE id=?", new Object[]{8, 1});
                    require(revision(db) == 8);
                } finally { db.endTransaction(); }
            }
            try (SQLiteDatabase db = reopen(file)) { require(revision(db) == 7); }
        }));
        sink.test("SQLite sealed row survives reopen and rejects substitution", () ->
                database(app, dir, file -> {
                    // Exercise per-row AEAD independently of Keystore availability.
                    KeyGenerator generator = KeyGenerator.getInstance("AES");
                    generator.init(256);
                    SecretKey key = generator.generateKey();
                    Sealed data = new Sealed(key);
                    try (SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(file, null)) {
                        db.execSQL("CREATE TABLE records (id INTEGER PRIMARY KEY, iv BLOB, body BLOB)");
                        db.execSQL("INSERT INTO records VALUES (?,?,?)", new Object[]{1, data.iv, data.body});
                    }
                    try (SQLiteDatabase db = reopen(file);
                         Cursor rows = db.rawQuery("SELECT iv,body FROM records WHERE id=?", new String[]{"1"})) {
                        require(rows.moveToFirst() && rows.getCount() == 1);
                        Sealed recovered = new Sealed(rows.getBlob(0), rows.getBlob(1));
                        require(Arrays.equals(recovered.body, data.body) && recovered.body.length == SAMPLE.length + 16);
                        require(Arrays.equals(SAMPLE, recovered.open(key, 1)));
                        recovered.reject(key, 2);
                    }
                }));
        sink.test("SQLite schema rollback and integrity check", () -> database(app, dir, file -> {
            try (SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(file, null)) {
                db.execSQL("CREATE TABLE states (id INTEGER PRIMARY KEY, revision INTEGER NOT NULL)");
                db.setVersion(1);
                db.beginTransaction();
                try {
                    db.execSQL("ALTER TABLE states ADD COLUMN upgrade INTEGER");
                    db.setVersion(2);
                    require(db.getVersion() == 2 && columns(db) == 3);
                } finally { db.endTransaction(); }
            }
            try (SQLiteDatabase db = reopen(file)) {
                require(db.getVersion() == 1 && columns(db) == 2 && db.isDatabaseIntegrityOk());
            }
        }));
    }

    private static File temporary(Context app, File dir) throws Exception {
        File canonical = dir.getCanonicalFile();
        require(canonical.isDirectory() &&
                canonical.toPath().startsWith(app.getDataDir().getCanonicalFile().toPath()));
        return File.createTempFile("shield-probe-", ".tmp", canonical);
    }

    private interface DatabaseTest { void run(File file) throws Exception; }
    private static void database(Context app, File dir, DatabaseTest test) throws Exception {
        File file = temporary(app, dir);
        try { test.run(file); }
        finally {
            SQLiteDatabase.deleteDatabase(file);
            for (String suffix : new String[]{"", "-journal", "-shm", "-wal"})
                require(Files.notExists(new File(file.getPath() + suffix).toPath()));
        }
    }

    private static SQLiteDatabase reopen(File file) {
        return SQLiteDatabase.openDatabase(file.getPath(), null, SQLiteDatabase.OPEN_READONLY);
    }

    private static long revision(SQLiteDatabase db) {
        return DatabaseUtils.longForQuery(db, "SELECT revision FROM states WHERE id=?", new String[]{"1"});
    }

    private static int columns(SQLiteDatabase db) {
        try (Cursor rows = db.rawQuery("PRAGMA table_info(states)", null)) { return rows.getCount(); }
    }

    private interface KeyTest { void run(SecretKey key) throws Exception; }
    private static void withKey(KeyTest test) throws Exception {
        String alias = "shield.autotest." + UUID.randomUUID();
        KeyStore ks = KeyStore.getInstance(STORE);
        ks.load(null);
        require(!ks.containsAlias(alias));
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE);
        generator.init(new KeyGenParameterSpec.Builder(alias,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).setUserAuthenticationRequired(false).build());
        try {
            generator.generateKey();
            SecretKey key = (SecretKey)ks.getKey(alias, null);
            require(key != null);
            test.run(key);
        } finally {
            if (ks.containsAlias(alias)) ks.deleteEntry(alias);
            require(!ks.containsAlias(alias));
        }
    }

    private static final class Sealed {
        private final byte[] iv, body;
        Sealed(SecretKey key) throws Exception {
            Cipher c = Cipher.getInstance(GCM);
            c.init(Cipher.ENCRYPT_MODE, key);
            c.updateAAD(new byte[]{1, 1});
            body = c.doFinal(SAMPLE);
            iv = c.getIV();
            require(iv != null && iv.length == 12 && body.length == SAMPLE.length + 16);
        }
        Sealed(byte[] iv, byte[] body) { this.iv = iv; this.body = body; }
        byte[] open(SecretKey key, int row) throws Exception {
            Cipher cipher = Cipher.getInstance(GCM);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
            cipher.updateAAD(new byte[]{1, (byte) row});
            return cipher.doFinal(body);
        }
        void reject(SecretKey key, int row) throws Exception {
            try { open(key, row); }
            catch (AEADBadTagException expected) { return; }
            throw new IllegalStateException("Unexpected authenticated read");
        }
    }
}
