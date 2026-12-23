package local.shield;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.security.*;
import java.util.Arrays;
import javax.crypto.*;
import javax.crypto.spec.*;

/** Bounded records for a trusted host. Each external cipher is single-use. */
public final class Vault {
    private Vault() {}
    public static final int MAX_DATA = 8 * 1024 * 1024;
    public static final int MAX_METADATA = 4096;
    private static final int IV = 12, SALT = 16, TAG = 16, ITERATIONS = 600000;
    private static final int RECORD = 0x42535201, BACKUP = 0x42534201;
    private static final int MAX_FILE = 4 + SALT + IV + TAG + 4 + MAX_METADATA + MAX_DATA;
    private static final String AES = "AES/GCM/NoPadding";

    public static final class Document implements AutoCloseable {
        public final byte[] metadata, data;
        private boolean closed;
        private Document(byte[] plain, int length) {
            metadata = Arrays.copyOfRange(plain, 4, 4 + length);
            data = Arrays.copyOfRange(plain, 4 + length, plain.length);
        }
        @Override public synchronized void close() {
            wipe(metadata);
            wipe(data);
            closed = true;
        }
    }

    private static void wipe(byte[] bytes) { Arrays.fill(bytes, (byte)0); }
    private static void require(boolean ok) throws GeneralSecurityException {
        if (!ok) throw new GeneralSecurityException("Invalid Shield operation or format");
    }
    private static int header(int format) { return 4 + IV + (format == BACKUP ? SALT : 0); }

    private static byte[] inspect(byte[] encoded, int format) throws GeneralSecurityException {
        int h = header(format);
        require(encoded != null && encoded.length >= h + TAG + 4 &&
            encoded.length <= h + TAG + 4 + MAX_METADATA + MAX_DATA &&
            ByteBuffer.wrap(encoded).getInt() == format);
        return Arrays.copyOfRange(encoded, h - IV, h);
    }

    private static void checkCipher(Cipher cipher) throws GeneralSecurityException {
        require(cipher != null && AES.equalsIgnoreCase(cipher.getAlgorithm()) &&
            cipher.getIV() != null && cipher.getIV().length == IV);
    }

    /** Pass a freshly initialized, authorized GCM encryptor with provider-generated IV. */
    public static byte[] seal(Cipher cipher, byte[] metadata, byte[] data)
            throws GeneralSecurityException {
        return encrypt(cipher, RECORD, new byte[0], metadata, data);
    }

    /**
     * Stream a bounded input through a fresh encryptor. Never stage plaintext on disk.
     * The caller owns input and must discard the cipher even on cancellation.
     */
    public static byte[] importStream(Cipher cipher, byte[] metadata, InputStream input)
            throws GeneralSecurityException, IOException {
        checkCipher(cipher);
        require(metadata != null && metadata.length <= MAX_METADATA && input != null);
        byte[] head = ByteBuffer.allocate(header(RECORD)).putInt(RECORD).put(cipher.getIV()).array();
        byte[] prefix = ByteBuffer.allocate(4 + metadata.length).putInt(metadata.length)
                .put(metadata).array();
        byte[] chunk = new byte[32768];
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try {
            output.write(head);
            cipher.updateAAD(head);
            byte[] part = cipher.update(prefix);
            if (part != null) output.write(part);
            int total = 0;
            while (true) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                int count = input.read(chunk, 0, Math.min(chunk.length, MAX_DATA - total + 1));
                if (count == -1) break;
                if (count <= 0 || count > MAX_DATA - total)
                    throw new IOException("Invalid Shield stream size");
                total += count;
                part = cipher.update(chunk, 0, count);
                if (part != null) output.write(part);
            }
            output.write(cipher.doFinal());
            require(output.size() == head.length + prefix.length + total + TAG);
            return output.toByteArray();
        } finally {
            wipe(prefix);
            wipe(chunk);
        }
    }

    private static byte[] encrypt(Cipher cipher, int format, byte[] salt, byte[] metadata,
                                  byte[] data) throws GeneralSecurityException {
        checkCipher(cipher);
        require(metadata != null && metadata.length <= MAX_METADATA &&
                data != null && data.length <= MAX_DATA);
        byte[] head = ByteBuffer.allocate(header(format)).putInt(format).put(salt)
                .put(cipher.getIV()).array();
        byte[] plain = ByteBuffer.allocate(4 + metadata.length + data.length)
                .putInt(metadata.length).put(metadata).put(data).array();
        try {
            cipher.updateAAD(head);
            byte[] body = cipher.doFinal(plain);
            require(body.length == plain.length + TAG);
            return ByteBuffer.allocate(head.length + body.length).put(head).put(body).array();
        } finally {
            wipe(plain);
        }
    }

    /** Initialize before the prompt. The caller must keep the selected record immutable. */
    public static Cipher decrypt(SecretKey key, byte[] record) throws GeneralSecurityException {
        require(key != null);
        Cipher cipher = Cipher.getInstance(AES);
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, inspect(record, RECORD)));
        return cipher;
    }

    /** Pass only the exact decryptor returned by the authorization flow. */
    public static Document open(Cipher cipher, byte[] record) throws GeneralSecurityException {
        return decode(cipher, RECORD, record);
    }

    private static Document decode(Cipher cipher, int format, byte[] encoded)
            throws GeneralSecurityException {
        checkCipher(cipher);
        require(Arrays.equals(cipher.getIV(), inspect(encoded, format)));
        int h = header(format);
        cipher.updateAAD(encoded, 0, h);
        byte[] plain = cipher.doFinal(encoded, h, encoded.length - h);
        try {
            require(plain.length == encoded.length - h - TAG);
            int length = ByteBuffer.wrap(plain).getInt();
            require(length >= 0 && length <= MAX_METADATA &&
                    length <= plain.length - 4 && plain.length - 4 - length <= MAX_DATA);
            return new Document(plain, length);
        } finally {
            wipe(plain);
        }
    }

    private static SecretKey derive(char[] password, byte[] salt) throws GeneralSecurityException {
        require(password != null && password.length >= 12 && password.length <= 128);
        for (char c : password) require(c >= 32 && c <= 126);
        PBEKeySpec spec = new PBEKeySpec(password, salt, ITERATIONS, 256);
        try {
            byte[] raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec).getEncoded();
            try { return new SecretKeySpec(raw, "AES"); }
            finally { wipe(raw); }
        } finally { spec.clearPassword(); }
    }

    public static byte[] backup(Document doc, char[] password) throws GeneralSecurityException {
        require(doc != null);
        synchronized (doc) {
            require(!doc.closed);
            byte[] salt = new byte[SALT];
            new SecureRandom().nextBytes(salt);
            Cipher cipher = Cipher.getInstance(AES);
            cipher.init(Cipher.ENCRYPT_MODE, derive(password, salt));
            return encrypt(cipher, BACKUP, salt, doc.metadata, doc.data);
        }
    }

    /** Authenticate in memory before a restore preview or migration to a fresh key. */
    public static Document recover(byte[] backup, char[] password) throws GeneralSecurityException {
        byte[] iv = inspect(backup, BACKUP);
        Cipher cipher = Cipher.getInstance(AES);
        cipher.init(Cipher.DECRYPT_MODE, derive(password, Arrays.copyOfRange(backup, 4, 4 + SALT)),
                    new GCMParameterSpec(128, iv));
        return decode(cipher, BACKUP, backup);
    }

    private static void bounded(int size) throws IOException {
        if (size < 4 || size > MAX_FILE) throw new IOException("Invalid Shield file length");
    }

    private static void validate(byte[] bytes) throws IOException {
        bounded(bytes.length);
        int format = ByteBuffer.wrap(bytes).getInt();
        try {
            require(format == RECORD || format == BACKUP);
            inspect(bytes, format);
        } catch (GeneralSecurityException e) {
            throw new IOException("Invalid Shield envelope", e);
        }
    }

    /** Fixed diagnostics only. No exception messages or paths enter the report. */
    enum Stage { VALIDATE, CREATE, OPEN, WRITE, SYNC, CLOSE, VERIFY, LOAD, COMMIT, CLEANUP, READ }
    enum Reason { DENIED, MISSING, FULL, CROSS_DEVICE, READ_ONLY, UNSUPPORTED, IO, INVALID, MISMATCH, NATIVE }
    static final class StorageFailure extends IOException {
        final Stage stage;
        final Reason reason;
        StorageFailure(Stage stage, Reason reason) {
            super(stage.name()+" / "+reason.name());
            this.stage=stage;
            this.reason=reason;
        }
    }

    private static StorageFailure failure(Stage stage, Exception e) {
        Reason r=Reason.IO;
        if(e instanceof AccessDeniedException || e instanceof SecurityException) r=Reason.DENIED;
        else if(e instanceof NoSuchFileException || e instanceof FileNotFoundException) r=Reason.MISSING;
        else if(e instanceof UnsupportedOperationException) r=Reason.UNSUPPORTED;
        return new StorageFailure(stage,r);
    }

    // Only use absolute UTF-8 paths in an exclusively managed private directory.
    private static byte[] pathBytes(Path p) throws IOException {
        String path=p.toString();
        byte[] encoded=path.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        if(!p.isAbsolute() || !path.equals(new String(encoded,java.nio.charset.StandardCharsets.UTF_8)))
            throw new StorageFailure(Stage.COMMIT,Reason.INVALID);
        return encoded;
    }
    private static native int moveNew(byte[] source,byte[] destination);
    static void commit(Path stage,Path target) throws IOException {
        if(!stage.getParent().equals(target.getParent()))
            throw new StorageFailure(Stage.COMMIT,Reason.CROSS_DEVICE);
        int code;
        try {
            System.loadLibrary("shield_publish");
            byte[] from=pathBytes(stage), to=pathBytes(target);
            if(Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            code=moveNew(from,to);
        } catch(LinkageError | SecurityException missing) {
            throw new StorageFailure(Stage.LOAD,Reason.NATIVE);
        }
        // Linux errno values on Android ARM64 and the Linux x86-64 test host.
        Reason reason;
        switch(code) {
            case 0: return;
            case 17: throw new FileAlreadyExistsException("Occupied");
            case 1: case 13: reason=Reason.DENIED; break;
            case 2: reason=Reason.MISSING; break;
            case 18: reason=Reason.CROSS_DEVICE; break;
            case 28: case 122: reason=Reason.FULL; break;
            case 30: reason=Reason.READ_ONLY; break;
            case 22: case 38: case 95: reason=Reason.UNSUPPORTED; break;
            default: reason=Reason.IO;
        }
        throw new StorageFailure(Stage.COMMIT,reason);
    }

    /** Create only. Same-directory atomic no-replace rename or explicit failure. */
    public static void publish(File file, byte[] encoded) throws IOException {
        Stage phase=Stage.VALIDATE;
        Path stage=null;
        try {
            validate(encoded);
            Path target=file.toPath().toAbsolutePath();
            phase=Stage.CREATE;
            stage=Files.createTempFile(target.getParent(),".shield-", ".part");
            phase=Stage.OPEN;
            try(FileOutputStream out=new FileOutputStream(stage.toFile())) {
                phase=Stage.WRITE;
                out.write(encoded);
                phase=Stage.SYNC;
                out.getFD().sync();
                phase=Stage.CLOSE;
            }
            phase=Stage.VERIFY;
            if(!MessageDigest.isEqual(encoded,readRaw(stage.toFile())))
                throw new StorageFailure(phase,Reason.MISMATCH);
            phase=Stage.COMMIT;
            commit(stage,target);
            stage=null;
        } catch(StorageFailure | InterruptedIOException | FileAlreadyExistsException known) {
            throw known;
        } catch(IOException | SecurityException | UnsupportedOperationException e) {
            throw failure(phase,e);
        } finally {
            if(stage!=null) {
                try { Files.deleteIfExists(stage); }
                catch(IOException | SecurityException cleanup) { throw failure(Stage.CLEANUP,cleanup); }
            }
        }
    }

    /**
     * Remove only the ciphertext the host selected and confirmed. Requires exclusive
     * host ownership of the private directory, including across processes.
     */
    public static synchronized void deleteConfirmed(File file, byte[] expectedEnvelope)
            throws IOException {
        if (expectedEnvelope == null || !MessageDigest.isEqual(read(file), expectedEnvelope))
            throw new IOException("Shield selection changed");
        Files.delete(file.toPath());
    }

    public static byte[] read(File file) throws IOException {
        try { return readRaw(file); }
        catch(IOException | SecurityException e) { throw failure(Stage.READ,e); }
    }
    private static byte[] readRaw(File file) throws IOException {
        try (DataInputStream stream = new DataInputStream(new FileInputStream(file))) {
            long length = file.length();
            if (length > MAX_FILE) throw new IOException("Oversized Shield file");
            bounded((int)length);
            byte[] bytes = new byte[(int)length];
            stream.readFully(bytes);
            if (stream.read() != -1) throw new IOException("Changing Shield file");
            validate(bytes);
            return bytes;
        }
    }
}
