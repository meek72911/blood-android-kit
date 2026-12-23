package local.shield;

import com.google.crypto.tink.*;
import com.google.crypto.tink.streamingaead.*;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;

/** Optional streaming container. Ciphertext only on disk. Exclusive private directory required. */
public final class LargeVault {
    private LargeVault() {}
    private static final int FORMAT = 0x42534c01;
    private static final long LIMIT = 1024L * 1024 * 1024;

    private static void require(boolean ok) throws GeneralSecurityException {
        if (!ok) throw new GeneralSecurityException("Invalid large vault");
    }

    private static byte[] header(DataInputStream input) throws IOException, GeneralSecurityException {
        require(input.readInt() == FORMAT);
        int length = input.readInt();
        require(length > 0 && length <= 8192);
        byte[] envelope = new byte[length];
        input.readFully(envelope);
        return envelope;
    }

    public static Cipher decrypt(SecretKey key, File source)
            throws IOException, GeneralSecurityException {
        try (DataInputStream input = new DataInputStream(new FileInputStream(source))) {
            return Vault.decrypt(key, header(input));
        }
    }

    private static StreamingAead streaming(KeysetHandle key) throws GeneralSecurityException {
        require(key.size() == 1 && key.getPrimary().getKey().getParameters().equals(
                PredefinedStreamingAeadParameters.AES128_GCM_HKDF_1MB));
        return key.getPrimitive(RegistryConfiguration.get(), StreamingAead.class);
    }

    private static StreamingAead parse(byte[] key) throws GeneralSecurityException {
        StreamingAeadConfig.register();
        return streaming(TinkProtoKeysetFormat.parseKeyset(key, InsecureSecretKeyAccess.get(), RegistryConfiguration.get()));
    }

    private static void canceled() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
    }

    private static byte[] transfer(InputStream input, OutputStream output)
            throws IOException, GeneralSecurityException {
        byte[] buffer = new byte[32768];
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        long total = 0;
        try {
            while (true) {
                canceled();
                int size = input.read(buffer, 0, (int)Math.min(buffer.length, LIMIT - total + 1));
                if (size == -1) return digest.digest();
                if (size <= 0 || (total += size) > LIMIT) throw new IOException("Stream limit");
                digest.update(buffer, 0, size);
                if (output != null) output.write(buffer, 0, size);
            }
        } finally { Arrays.fill(buffer, (byte)0); }
    }

    private static void publish(InputStream input, File target, StreamingAead stream, byte[] envelope)
            throws IOException, GeneralSecurityException {
        Path path = target.toPath().toAbsolutePath();
        if (Files.exists(path)) throw new FileAlreadyExistsException("Occupied");
        Path stage = Files.createTempFile(path.getParent(), ".shield-large-", ".part");
        try {
            byte[] expected;
            try (DataOutputStream file = new DataOutputStream(new FileOutputStream(stage.toFile()))) {
                file.writeInt(FORMAT);
                file.writeInt(envelope.length);
                file.write(envelope);
                try (OutputStream encrypted = stream.newEncryptingStream(file, envelope)) {
                    expected = transfer(input, encrypted);
                }
            }
            try (RandomAccessFile synced = new RandomAccessFile(stage.toFile(), "rw")) {
                synced.getFD().sync();
            }
            try (DataInputStream check = new DataInputStream(new FileInputStream(stage.toFile()))) {
                require(Arrays.equals(header(check), envelope));
                try (InputStream verified = stream.newDecryptingStream(check, envelope)) {
                    require(MessageDigest.isEqual(expected, transfer(verified, null)));
                }
            }
            canceled();
            Vault.commit(stage, path);
            stage=null;
        } finally { if(stage!=null) Files.deleteIfExists(stage); }
    }

    /** Fresh Tink keyset serialized only in memory and immediately wrapped. */
    public static void create(InputStream input, byte[] metadata, Cipher approved, File target)
            throws GeneralSecurityException, IOException {
        StreamingAeadConfig.register();
        KeysetHandle key = KeysetHandle.generateNew(PredefinedStreamingAeadParameters.AES128_GCM_HKDF_1MB, RegistryConfiguration.get());
        byte[] encoded = TinkProtoKeysetFormat.serializeKeyset(key, InsecureSecretKeyAccess.get(), RegistryConfiguration.get());
        byte[] envelope;
        try { envelope = Vault.seal(approved, metadata, encoded); }
        finally { Arrays.fill(encoded, (byte)0); }
        publish(input, target, streaming(key), envelope);
    }

    public static void backup(File source, Cipher approved, char[] password, File target)
            throws IOException, GeneralSecurityException {
        try (DataInputStream input = new DataInputStream(new FileInputStream(source))) {
            byte[] envelope = header(input);
            try (Vault.Document key = Vault.open(approved, envelope)) {
                byte[] portable = Vault.backup(key, password);
                try (Vault.Document checked = Vault.recover(portable, password)) {
                    require(Arrays.equals(checked.metadata,key.metadata) &&
                            MessageDigest.isEqual(checked.data,key.data));
                }
                StreamingAead stream = parse(key.data);
                try (InputStream body = stream.newDecryptingStream(input, envelope)) {
                    publish(body, target, stream, portable);
                }
            }
        }
    }

    /** Re-encrypt under both a fresh streaming key and a separate destination device key. */
    public static void restore(File recovery, char[] password, Cipher approved, File target)
            throws IOException, GeneralSecurityException {
        try (DataInputStream input = new DataInputStream(new FileInputStream(recovery))) {
            byte[] envelope = header(input);
            try (Vault.Document key = Vault.recover(envelope, password);
                 InputStream body = parse(key.data).newDecryptingStream(input, envelope)) {
                create(body, key.metadata, approved, target);
            }
        }
    }

    /** Compare all plaintext and metadata without releasing partial output. */
    public static boolean matches(File file, Cipher approved, byte[] metadata, InputStream expected)
            throws IOException, GeneralSecurityException {
        try (DataInputStream input = new DataInputStream(new FileInputStream(file))) {
            byte[] envelope = header(input);
            try (Vault.Document key = Vault.open(approved, envelope);
                 InputStream body = parse(key.data).newDecryptingStream(input, envelope)) {
                byte[] digest = transfer(body, null);
                return Arrays.equals(metadata,key.metadata) &&
                        MessageDigest.isEqual(digest, transfer(expected,null));
            }
        }
    }
}
