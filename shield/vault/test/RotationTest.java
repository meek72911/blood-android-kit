package local.shield;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.Arrays;
import javax.crypto.*;

public final class RotationTest {
    static int count;
    static final char[] PASS = "disposable recovery secret".toCharArray();
    static SecretKey key() throws Exception {
        KeyGenerator g = KeyGenerator.getInstance("AES");
        g.init(256);
        return g.generateKey();
    }
    static Cipher enc(SecretKey k) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, k);
        return c;
    }
    static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        count++;
        System.out.println("PASS " + label);
    }
    interface Action { void run() throws Exception; }
    static void reject(Action a, String label) throws Exception {
        try { a.run(); }
        catch (IOException | GeneralSecurityException e) { check(true, label); return; }
        throw new AssertionError(label);
    }
    static VaultRotation prepare(File old, File backup, File target, SecretKey a, SecretKey b)
            throws Exception {
        VaultRotation r = new VaultRotation(old,backup,target,a,b);
        r.approveSource(r.prompt());
        r.approveEncryption(r.prompt(),PASS);
        return r;
    }
    public static void main(String[] args) throws Exception {
        File dir = new File(args[0]);
        File old = new File(dir,"a"), bak = new File(dir,"bak"), dst = new File(dir,"b");
        SecretKey a = key(), b = key();
        byte[] original = Vault.seal(enc(a), new byte[]{1}, new byte[]{2});
        Vault.publish(old,original);
        byte[] backup;
        try (Vault.Document doc = Vault.open(Vault.decrypt(a,original), original)) {
            backup = Vault.backup(doc,PASS);
            Vault.publish(bak,backup);
        }
        reject(() -> new VaultRotation(old,bak,dst,a,a), "rotation rejects same key");
        VaultRotation canceled = new VaultRotation(old,bak,dst,a,b);
        Cipher stale = canceled.prompt();
        canceled.close();
        reject(() -> canceled.approveSource(stale), "rotation canceled");
        VaultRotation mismatch = new VaultRotation(old,bak,dst,a,b);
        reject(() -> mismatch.approveSource(enc(a)), "rotation wrong response");
        VaultRotation bad = new VaultRotation(old,bak,dst,a,b);
        bad.approveSource(bad.prompt());
        reject(() -> bad.approveEncryption(bad.prompt(),"wrong secret phrase".toCharArray()),
               "rotation wrong backup password");
        byte[] other = Vault.seal(enc(a),new byte[]{9},new byte[]{2});
        try (Vault.Document doc = Vault.open(Vault.decrypt(a,other),other)) {
            Files.write(bak.toPath(),Vault.backup(doc,PASS));
        }
        reject(() -> prepare(old,bak,dst,a,b), "rotation unrelated backup");
        Files.write(bak.toPath(),backup);
        VaultRotation changed = prepare(old,bak,dst,a,b);
        Files.write(old.toPath(),other);
        reject(() -> changed.verifyAndPublish(changed.prompt(),PASS), "rotation changed input");
        Files.write(old.toPath(),original);
        check(!dst.exists(), "rotation failed cleanly");
        VaultRotation conflict = prepare(old,bak,dst,a,b);
        Vault.publish(dst,other);
        reject(() -> conflict.verifyAndPublish(conflict.prompt(),PASS), "rotation late conflict");
        Vault.deleteConfirmed(dst,other);
        VaultRotation good = prepare(old,bak,dst,a,b);
        good.verifyAndPublish(good.prompt(),PASS);
        reject(() -> good.prompt(), "rotation no replay");
        byte[] result = Vault.read(dst);
        try (Vault.Document doc = Vault.open(Vault.decrypt(b,result), result)) {
            check(doc.data[0]==2 && doc.metadata[0]==1, "rotation new key verified");
        }
        reject(() -> Vault.open(Vault.decrypt(a,result),result), "rotation rejects old key");
        check(Arrays.equals(Vault.read(old),original) && Arrays.equals(Vault.read(bak),backup),
              "rotation rollback copies unchanged");
        System.out.println("Rotation JVM PASS "+count+" checks");
    }
}
