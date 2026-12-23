package local.shield;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import javax.crypto.*;

public final class VaultTest {
    private static int passed;
    private static final byte[] META = ascii("Synthetic-2026.txt");
    private static final byte[] DATA = ascii("Synthetic payload, no user data");
    private static final char[] PASSWORD = "fixture only test password".toCharArray();
    private static byte[] ascii(String s) { return s.getBytes(StandardCharsets.US_ASCII); }
    private static SecretKey key() throws Exception {
        KeyGenerator k = KeyGenerator.getInstance("AES");
        k.init(256);
        return k.generateKey();
    }
    private static Cipher encrypt(SecretKey key) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, key);
        return c;
    }
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
        passed++;
        System.out.println("PASS " + name);
    }
    private interface Operation { void run() throws Exception; }
    private static void reject(Class<? extends Exception> type, Operation op, String name)
            throws Exception {
        try { op.run(); }
        catch (Exception e) {
            if (!type.isInstance(e)) throw e;
            check(true, name);
            return;
        }
        throw new AssertionError(name);
    }
    private static byte[] flip(byte[] bytes, int index) {
        byte[] altered = bytes.clone();
        altered[index] ^= 1;
        return altered;
    }
    private static boolean hidden(byte[] bytes) {
        String s = new String(bytes, StandardCharsets.ISO_8859_1);
        return !s.contains("Synthetic-2026.txt") && !s.contains("Synthetic payload");
    }
    private static boolean matches(Vault.Document doc) {
        return Arrays.equals(doc.data, DATA) && Arrays.equals(doc.metadata, META);
    }
    private static Vault.Document unlock(SecretKey key, byte[] record) throws Exception {
        return Vault.open(Vault.decrypt(key, record), record);
    }
    private static void run(Path dir, String[] args) throws Exception {
        SecretKey first = key(), second = key();
        File original = dir.resolve("01").toFile();
        File exported = dir.resolve("02").toFile();
        File restored = dir.resolve("03").toFile();
        byte[] one = Vault.seal(encrypt(first), META, DATA);
        Vault.publish(original, one);
        check(hidden(Vault.read(original)), "record ciphertext has no clear markers");
        check(!Arrays.equals(one, Vault.seal(encrypt(first), META, DATA)), "fresh IV");
        byte[] bytes = Vault.read(original);
        Vault.Document doc = unlock(first, bytes);
        check(matches(doc), "import metadata and bytes");
        doc.close();
        check(Arrays.equals(doc.data, new byte[DATA.length]) &&
              Arrays.equals(doc.metadata, new byte[META.length]), "close clears buffers");
        reject(GeneralSecurityException.class, () -> Vault.backup(doc, PASSWORD), "closed export");
        reject(GeneralSecurityException.class, () -> Vault.open(null, bytes), "no cipher");
        reject(GeneralSecurityException.class, () -> Vault.decrypt(null, bytes), "lost key");
        reject(GeneralSecurityException.class, () -> unlock(second, bytes), "wrong key");
        for (int pos : new int[]{0, 3, 4, 16, bytes.length - 1})
            reject(GeneralSecurityException.class, () -> unlock(first, flip(bytes, pos)),
                   "record mutation at " + pos);
        reject(GeneralSecurityException.class, () -> unlock(first, Arrays.copyOf(bytes, bytes.length-1)),
               "truncated record");
        reject(GeneralSecurityException.class, () -> unlock(first, Arrays.copyOf(bytes, bytes.length+1)),
               "trailing record bytes");
        reject(GeneralSecurityException.class, () -> Vault.open(Vault.decrypt(first, bytes),
               Vault.seal(encrypt(first), META, DATA)), "changed selection");
        byte[] backup;
        try (Vault.Document unlocked = unlock(first, bytes)) {
            reject(GeneralSecurityException.class, () -> Vault.backup(unlocked, new char[11]),
                   "short recovery password");
            long t = System.nanoTime();
            backup = Vault.backup(unlocked, PASSWORD);
            System.out.println("JVM one backup (ms) " + (System.nanoTime()-t)/1e6);
            check(!Arrays.equals(backup, Vault.backup(unlocked, PASSWORD)), "fresh backup");
            Vault.publish(exported, backup);
        }
        check(hidden(Vault.read(exported)), "backup ciphertext has no clear markers");
        if (args.length == 1) Files.write(Paths.get(args[0]), backup, StandardOpenOption.CREATE_NEW);
        reject(GeneralSecurityException.class, () -> Vault.recover(backup, "wrong test password".toCharArray()),
               "wrong recovery password");
        reject(GeneralSecurityException.class, () -> Vault.recover(bytes, PASSWORD), "wrong format");
        reject(GeneralSecurityException.class, () -> Vault.recover(Arrays.copyOf(backup, backup.length-1),
               PASSWORD), "truncated backup");
        for (int pos : new int[]{3, 4, 20, 32, backup.length - 1})
            reject(GeneralSecurityException.class, () -> Vault.recover(flip(backup, pos), PASSWORD),
                   "backup mutation at " + pos);
        long t = System.nanoTime();
        try (Vault.Document preview = Vault.recover(Vault.read(exported), PASSWORD)) {
            System.out.println("JVM one restore (ms) " + (System.nanoTime()-t)/1e6);
            check(matches(preview), "restore preview");
            Vault.publish(restored, Vault.seal(encrypt(second), preview.metadata, preview.data));
        }
        try (Vault.Document copy = unlock(second, Vault.read(restored))) {
            check(matches(copy), "restore under new key");
        }
        reject(GeneralSecurityException.class, () -> unlock(first, Vault.read(restored)),
               "old key rejected");
        reject(FileAlreadyExistsException.class, () -> Vault.publish(original, backup),
               "conflict leaves original");
        File canceled = dir.resolve("04").toFile();
        Thread.currentThread().interrupt();
        try {
            reject(InterruptedIOException.class, () -> Vault.publish(canceled, backup),
                   "interruption before publication");
        } finally { Thread.interrupted(); }
        check(!canceled.exists() && dir.toFile().list().length == 3, "canceled stage removed");
        reject(IOException.class, () -> Vault.publish(canceled, DATA), "plain input blocked");
        check(Arrays.equals(Vault.read(original), one), "rollback source unchanged");
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Future<Integer>> jobs = new ArrayList<>();
            for (int i=0; i<16; i++) jobs.add(pool.submit(() -> {
                try { Vault.publish(canceled, one); return 1; }
                catch (FileAlreadyExistsException expected) { return 0; }
            }));
            int wins = 0;
            for (Future<Integer> job : jobs) wins += job.get();
            check(wins == 1 && Arrays.equals(Vault.read(canceled), one), "single concurrent winner");
        } finally { pool.shutdownNow(); }
        for (int n : new int[]{0, Vault.MAX_DATA}) {
            byte[] data = new byte[n];
            new SecureRandom().nextBytes(data);
            t = System.nanoTime();
            byte[] sealed = Vault.seal(encrypt(first), META, data);
            System.out.println("JVM one encryption ("+n+" bytes, ms) " + (System.nanoTime()-t)/1e6);
            try (Vault.Document result = unlock(first, sealed)) {
                check(Arrays.equals(result.data, data), "record bytes " + n);
            }
        }
        reject(GeneralSecurityException.class, () -> Vault.seal(encrypt(first), META,
               new byte[Vault.MAX_DATA+1]), "data limit");
        reject(GeneralSecurityException.class, () -> Vault.seal(encrypt(first),
               new byte[Vault.MAX_METADATA+1], DATA), "metadata limit");
        byte[] large = new byte[131077];
        new SecureRandom().nextBytes(large);
        byte[] streamed = Vault.importStream(encrypt(first), META, new ByteArrayInputStream(large));
        try (Vault.Document checkStream = unlock(first, streamed)) {
            check(Arrays.equals(large, checkStream.data) && Arrays.equals(META, checkStream.metadata),
                  "multi-buffer stream round trip");
        }
        reject(IOException.class, () -> Vault.importStream(encrypt(first), META,
               new ByteArrayInputStream(new byte[Vault.MAX_DATA+1])), "stream limit");
        reject(IOException.class, () -> Vault.importStream(encrypt(first), META,
               new InputStream() { public int read() throws IOException { throw new IOException(); } }),
               "interrupted input");
        reject(IOException.class, () -> Vault.deleteConfirmed(canceled, backup), "changed delete target");
        Vault.deleteConfirmed(canceled, one);
        check(!canceled.exists() && original.exists(), "delete only chosen generation");
        File huge = dir.resolve("05").toFile();
        try (RandomAccessFile out = new RandomAccessFile(huge, "rw")) {
            out.setLength(1L << 32);
        }
        reject(IOException.class, () -> Vault.read(huge), "oversize file before allocation");
    }
    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("shield-vault-");
        try { run(dir, args); }
        finally {
            for (File f : dir.toFile().listFiles()) Files.delete(f.toPath());
            Files.delete(dir);
        }
        System.out.println("Vault JVM PASS " + passed + " checks (software keys only)");
    }
}
