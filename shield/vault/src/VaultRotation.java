package local.shield;

import java.io.File;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;

/** Rotate one immutable record to a fresh slot. Never deletes a key or file. */
public final class VaultRotation implements AutoCloseable {
    private final File original, recovery, destination;
    private final SecretKey next;
    private final byte[] source, backup;
    private Cipher pending, authorizedSource;
    private byte[] candidate;
    private int step;

    public VaultRotation(File original, File recovery, File destination,
                         SecretKey oldKey, SecretKey newKey)
            throws GeneralSecurityException, IOException {
        if (oldKey == null || newKey == null || oldKey.equals(newKey))
            throw new GeneralSecurityException("Distinct keys required");
        if (destination.exists()) throw new IOException("Slot occupied");
        this.original = original;
        this.recovery = recovery;
        this.destination = destination;
        this.next = newKey;
        source = Vault.read(original);
        backup = Vault.read(recovery);
        pending = Vault.decrypt(oldKey, source);
    }

    public synchronized Cipher prompt() throws GeneralSecurityException {
        if (pending == null) throw new GeneralSecurityException("Closed rotation");
        return pending;
    }

    private void accept(int expected, Cipher result) throws GeneralSecurityException {
        if (step != expected || pending == null || result != pending) {
            close();
            throw new GeneralSecurityException("Stale rotation");
        }
        pending = null;
        step++;
    }

    public synchronized void approveSource(Cipher result) throws GeneralSecurityException {
        accept(0, result);
        try {
            authorizedSource = result;
            Cipher encryptor = Cipher.getInstance("AES/GCM/NoPadding");
            encryptor.init(Cipher.ENCRYPT_MODE, next);
            pending = encryptor;
        } finally { if (pending == null) close(); }
    }

    private static void compare(Vault.Document a, Vault.Document b) throws GeneralSecurityException {
        if (!Arrays.equals(a.metadata, b.metadata) || !Arrays.equals(a.data, b.data))
            throw new GeneralSecurityException("Recovery mismatch");
    }

    public synchronized void approveEncryption(Cipher result, char[] password)
            throws GeneralSecurityException {
        accept(1, result);
        try (Vault.Document doc = Vault.open(authorizedSource, source);
             Vault.Document copy = Vault.recover(backup, password)) {
            compare(doc, copy);
            candidate = Vault.seal(result, doc.metadata, doc.data);
            pending = Vault.decrypt(next, candidate);
        } finally {
            authorizedSource = null;
            if (pending == null) close();
        }
    }

    /** Host must serialize this commit with cancellation and all directory access. */
    public synchronized void verifyAndPublish(Cipher result, char[] password)
            throws GeneralSecurityException, IOException {
        accept(2, result);
        try (Vault.Document restored = Vault.open(result, candidate);
             Vault.Document copy = Vault.recover(backup, password)) {
            compare(restored, copy);
            if (!MessageDigest.isEqual(source, Vault.read(original)) ||
                    !MessageDigest.isEqual(backup, Vault.read(recovery)))
                throw new IOException("Recovery inputs changed");
            Vault.publish(destination, candidate);
        } finally { close(); }
    }

    @Override public synchronized void close() {
        pending = authorizedSource = null;
        candidate = null;
    }
}
