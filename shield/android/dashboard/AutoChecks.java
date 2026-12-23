package local.shield;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.security.*;
import java.security.spec.ECGenParameterSpec;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

/** Independent software-only cases. The host runs each check synchronously on a worker. */
public final class AutoChecks {
    private AutoChecks() {}
    public static final int COUNT = 21;
    public interface Check { void run() throws Exception; }
    public interface Sink { void test(String label, Check c) throws InterruptedException; }

    private static void require(boolean ok) {
        if (!ok) throw new AssertionError("Unexpected Shield result");
    }

    private static void reject(Check operation) throws Exception {
        try { operation.run(); }
        catch (GeneralSecurityException expected) { return; }
        throw new AssertionError("Unexpected acceptance");
    }

    private static SecretKey key() throws GeneralSecurityException {
        KeyGenerator g = KeyGenerator.getInstance("AES");
        g.init(256);
        return g.generateKey();
    }

    private static Cipher encrypt(SecretKey key) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE,key);
        return c;
    }

    private static byte[] metadata() { return new byte[]{1,4,7}; }
    private static byte[] payload() { return new byte[]{2,3,5,7,11,13}; }
    private static char[] password() { return "synthetic check phrase".toCharArray(); }

    private static byte[] seal(SecretKey key) throws GeneralSecurityException {
        return Vault.seal(encrypt(key),metadata(),payload());
    }

    private static Vault.Document open(SecretKey key, byte[] bytes) throws GeneralSecurityException {
        return Vault.open(Vault.decrypt(key,bytes),bytes);
    }

    private static byte[] portable(SecretKey key, byte[] source, char[] pass)
            throws GeneralSecurityException {
        try (Vault.Document doc = open(key,source)) { return Vault.backup(doc,pass); }
    }

    private static void rotate(File dir) throws Exception {
        File original = new File(dir,"rotate-old"), backup = new File(dir,"rotate-backup");
        File target = new File(dir,"rotate-new");
        SecretKey first = key(), next = key();
        char[] pass = password();
        try {
            byte[] source = seal(first);
            byte[] exported = portable(first,source,pass);
            Vault.publish(original,source);
            Vault.publish(backup,exported);
            try (VaultRotation rotation = new VaultRotation(original,backup,target,first,next)) {
                rotation.approveSource(rotation.prompt());
                rotation.approveEncryption(rotation.prompt(),pass);
                rotation.verifyAndPublish(rotation.prompt(),pass);
            }
            byte[] candidate = Vault.read(target);
            try (Vault.Document doc = open(next,candidate)) {
                require(Arrays.equals(doc.metadata,metadata()) && Arrays.equals(doc.data,payload()));
            }
            reject(() -> { try (Vault.Document ignored = open(first,candidate)) {} });
            require(Arrays.equals(source,Vault.read(original)) &&
                    Arrays.equals(exported,Vault.read(backup)));
        } finally {
            Arrays.fill(pass,'\0');
            Files.deleteIfExists(target.toPath());
            Files.deleteIfExists(backup.toPath());
            Files.deleteIfExists(original.toPath());
        }
    }

    private static KeyPair pair() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(new ECGenParameterSpec("secp256r1"));
        return g.generateKeyPair();
    }

    private static byte[] sign(KeyPair k, Challenge c) throws Exception {
        Signature s = Signature.getInstance("SHA256withECDSA");
        s.initSign(k.getPrivate());
        s.update(c.message());
        return s.sign();
    }

    public static void run(File dir, Sink sink) throws Exception {
        String[] entries = dir.list();
        if (entries == null || entries.length != 0 || Files.isSymbolicLink(dir.toPath()))
            throw new IOException("Empty private fixture directory required");
        sink.test("AES-GCM payload round trip", () -> {
            SecretKey k = key();
            try (Vault.Document d = open(k,seal(k))) { require(Arrays.equals(d.data,payload())); }
        });
        sink.test("Encrypted metadata round trip", () -> {
            SecretKey k = key();
            try (Vault.Document d = open(k,seal(k))) { require(Arrays.equals(d.metadata,metadata())); }
        });
        sink.test("Modified tag rejected", () -> {
            SecretKey k = key();
            byte[] sealed = seal(k);
            sealed[sealed.length-1] ^= 1;
            reject(() -> { try (Vault.Document ignored = open(k,sealed)) {} });
        });
        sink.test("Wrong AES key rejected", () -> {
            byte[] sealed = seal(key());
            SecretKey other = key();
            reject(() -> { try (Vault.Document ignored = open(other,sealed)) {} });
        });
        sink.test("Empty document round trip", () -> {
            SecretKey k = key();
            try (Vault.Document d = open(k,Vault.seal(encrypt(k),new byte[0],new byte[0]))) {
                require(d.data.length == 0 && d.metadata.length == 0);
            }
        });
        sink.test("Password backup recovery", () -> {
            SecretKey k = key();
            char[] pass = password();
            try (Vault.Document d = Vault.recover(portable(k,seal(k),pass),pass)) {
                require(Arrays.equals(d.data,payload()) && Arrays.equals(d.metadata,metadata()));
            } finally { Arrays.fill(pass,'\0'); }
        });
        sink.test("Wrong recovery password rejected", () -> {
            SecretKey k = key();
            char[] pass = password();
            try {
                byte[] encoded = portable(k,seal(k),pass);
                pass[0] = 'X';
                reject(() -> { try (Vault.Document ignored = Vault.recover(encoded,pass)) {} });
            } finally { Arrays.fill(pass,'\0'); }
        });
        storage(dir,sink);
        sink.test("Multi-buffer stream import", () -> {
            SecretKey k = key();
            byte[] data = new byte[65539];
            data[65538] = 42;
            byte[] sealed = Vault.importStream(encrypt(k),metadata(),new ByteArrayInputStream(data));
            try (Vault.Document d = open(k,sealed)) { require(Arrays.equals(d.data,data)); }
        });
        sink.test("Stream metadata limit", () -> {
            Cipher cipher = encrypt(key());
            reject(() -> Vault.importStream(cipher,new byte[Vault.MAX_METADATA+1],
                    new ByteArrayInputStream(payload())));
        });
        sink.test("Share recipient and URI scope", () -> {
            Lease l = new Lease("one",10,1);
            require(!l.claim("two",10,2) && !l.claim("one",11,2) && l.claim("one",10,2));
        });
        sink.test("Share single use", () -> {
            Lease l = new Lease("one",10,1);
            require(l.claim("one",10,2) && !l.claim("one",10,3));
        });
        sink.test("Share expiry and revocation", () -> {
            Lease l = new Lease("one",10,1);
            require(!l.claim("one",10,1+Lease.TTL));
            Lease canceled = new Lease("two",10,1);
            canceled.cancel();
            require(!canceled.claim("two",10,2));
        });
        sink.test("Cancellation clears pending password", () -> {
            char[] pass = password();
            Operation op = new Operation(pass,() -> 0L);
            op.cancel();
            require(Arrays.equals(pass,new char[pass.length]));
            reject(op::takePassword);
        });
        sink.test("Operation deadline", () -> {
            long[] clock = {0};
            Operation op = new Operation(new char[0],() -> clock[0]);
            op.takePassword();
            clock[0] = Operation.TIMEOUT;
            reject(op::beginCommit);
        });
        sink.test("Operation commits once", () -> {
            Operation op = new Operation(new char[0],() -> 0L);
            reject(op::beginCommit);
            op.takePassword();
            op.beginCommit();
            require(op.committing());
            reject(op::beginCommit);
        });
        sink.test("Signed approval replay rejected", () -> {
            KeyPair k = pair();
            Challenge c = new Challenge(k.getPublic(),1);
            byte[] signature = sign(k,c);
            require(c.accept(signature,2) && !c.accept(signature,3));
        });
        sink.test("Approval bound to challenge", () -> {
            KeyPair k = pair();
            byte[] signed = sign(k,new Challenge(k.getPublic(),1));
            require(!new Challenge(k.getPublic(),1).accept(signed,2));
        });
        sink.test("Blood JNI policy bounds", () -> {
            require(Policy.allowed(1,31,Vault.MAX_DATA) && !Policy.allowed(1,31,Vault.MAX_DATA+1)
                    && !Policy.allowed(0,31,1) && !Policy.allowed(1,31,-1)
                    && Policy.allowed(1,0,0) && !Policy.allowed(1,0,1));
        });
    }

    public static void storage(File dir,Sink sink) throws Exception {
        String[] entries=dir.list();
        if(entries==null || entries.length!=0 || Files.isSymbolicLink(dir.toPath()))
            throw new IOException("Empty private fixture directory required");
        sink.test("Private ciphertext publication", () -> {
            File f = new File(dir,"publish");
            byte[] data = seal(key());
            try { Vault.publish(f,data); require(Arrays.equals(data,Vault.read(f))); }
            finally { Files.deleteIfExists(f.toPath()); }
        });
        sink.test("Existing file preserved", () -> {
            File f = new File(dir,"conflict");
            byte[] data = seal(key());
            try {
                Vault.publish(f,data);
                try { Vault.publish(f,seal(key())); throw new AssertionError("Replaced"); }
                catch (FileAlreadyExistsException expected) { require(Arrays.equals(data,Vault.read(f))); }
            } finally { Files.deleteIfExists(f.toPath()); }
        });
        sink.test("Software key rotation and rollback copies", () -> rotate(dir));
    }
}
