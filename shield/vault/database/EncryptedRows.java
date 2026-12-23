package local.shield;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;

/** Opt-in append-only SQLite payload encryption, API 30+. Run on a bounded worker. */
public final class EncryptedRows implements AutoCloseable {
    static final String CREATE = "CREATE TABLE records(slot TEXT PRIMARY KEY NOT NULL CHECK(length(slot)=32), sealed BLOB NOT NULL CHECK(typeof(sealed)='blob' AND length(sealed) BETWEEN 68 AND 262212))";
    static final String CAP = "CREATE TRIGGER row_limit BEFORE INSERT ON records WHEN (SELECT COUNT(*) FROM records)>=256 BEGIN SELECT RAISE(ABORT,'Shield row quota'); END";
    static final String ADD = "INSERT INTO records(slot,sealed) VALUES(?,?)";
    static final String GET = "SELECT sealed FROM records WHERE slot=? AND length(sealed) BETWEEN 68 AND 262212";
    private final SQLiteDatabase db;

    public EncryptedRows(Context app) {
        File file = new File(app.getNoBackupFilesDir(), "shield-rows.db");
        SQLiteDatabase.OpenParams params = new SQLiteDatabase.OpenParams.Builder()
                .addOpenFlags(SQLiteDatabase.CREATE_IF_NECESSARY)
                .setErrorHandler(new android.database.DatabaseErrorHandler() {
                    @Override public void onCorruption(SQLiteDatabase ignored) {
                        throw new SQLiteException("Shield database damaged");
                    }
                })
                .build();
        db = SQLiteDatabase.openDatabase(file, params);
        boolean success = false;
        try {
            db.beginTransaction();
            try {
                int version = db.getVersion();
                if (version < 0 || version > 2) throw new SQLiteException("Unknown Shield schema");
                if (version == 0) db.execSQL(CREATE);
                if (version < 2) db.execSQL(CAP);
                db.setVersion(2);
                db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
            success = true;
        } finally { if (!success) db.close(); }
    }

    private static byte[] name(String slot) {
        if (slot == null || slot.length() != 32 || !slot.matches("[0-9a-f]{32}"))
            throw new IllegalArgumentException("Expected opaque slot");
        return slot.getBytes(StandardCharsets.US_ASCII);
    }

    /** Encrypt before opening the insertion transaction. Never reuse a slot or cipher. */
    public void append(String slot, Cipher authorizedEncryptor, byte[] payload)
            throws GeneralSecurityException {
        if (payload == null || payload.length > 262144)
            throw new IllegalArgumentException("Shield row size");
        byte[] sealed = Vault.seal(authorizedEncryptor, name(slot), payload);
        db.beginTransaction();
        try {
            db.execSQL(ADD, new Object[]{slot, sealed});
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    /** Prepare on a worker, bind pending.cipher to one prompt, call finish on success only. */
    public Pending prepare(String slot, SecretKey key) throws GeneralSecurityException {
        byte[] expected = name(slot);
        try (Cursor cursor = db.rawQuery(GET, new String[]{slot})) {
            if (!cursor.moveToFirst()) throw new SQLiteException("Unavailable Shield row");
            return new Pending(expected, cursor.getBlob(0), key);
        }
    }

    public static final class Pending {
        public final Cipher cipher;
        private final byte[] expected;
        private byte[] record;
        private Pending(byte[] expected, byte[] record, SecretKey key) throws GeneralSecurityException {
            this.expected = expected;
            this.record = record;
            cipher = Vault.decrypt(key, record);
        }
        public synchronized void cancel() { record = null; }
        public synchronized Vault.Document finish(Cipher authorized) throws GeneralSecurityException {
            byte[] selected = record;
            record = null;
            if (selected == null || cipher != authorized) throw new GeneralSecurityException();
            Vault.Document doc = Vault.open(authorized, selected);
            if (!Arrays.equals(expected, doc.metadata)) {
                doc.close();
                throw new GeneralSecurityException("Shield row mismatch");
            }
            return doc;
        }
    }

    @Override public void close() { db.close(); }
}
