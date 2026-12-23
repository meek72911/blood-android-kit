package local.shield;

import java.nio.file.*;
import javax.crypto.*;
import java.util.Arrays;

public final class StorageReportTest {
    static String log;
    private static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    public static void main(String[] args) throws Exception {
        Path dir=Files.createTempDirectory("private-marker-");
        try {
            TestReport focused=new TestReport(3,(n,status,s)->log=s);
            AutoChecks.storage(dir.toFile(),focused);
            focused.finish(false);
            check(log.contains("COMPLETE  3/3") && log.contains("3 passed   0 failed"));
            System.out.println("PASS focused storage 3/3");
            KeyGenerator generator=KeyGenerator.getInstance("AES");
            generator.init(256);
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE,generator.generateKey());
            byte[] candidate=Vault.seal(cipher,new byte[0],new byte[1]);
            TestReport errors=new TestReport(4,(n,status,s)->log=s);
            errors.test("prepare",()->Vault.publish(dir.resolve("absent/record").toFile(),candidate));
            errors.test("verify",()->Vault.publish(dir.resolve("bad").toFile(),new byte[0]));
            errors.test("missing",()->Vault.commit(dir.resolve("missing"),dir.resolve("dest")));
            Path dst=dir.resolve("private-marker");
            Files.write(dst,new byte[]{1,2,3});
            errors.test("occupied",()->Vault.publish(dst.toFile(),candidate));
            errors.finish(false);
            check(log.contains("Storage CREATE / MISSING"));
            check(log.contains("Storage VALIDATE / IO"));
            check(log.contains("Storage COMMIT / MISSING"));
            check(log.contains("Storage COMMIT / OCCUPIED"));
            check(!log.contains("private-marker") && !log.contains(dir.toString()));
            check(Arrays.equals(Files.readAllBytes(dst),new byte[]{1,2,3}));
            Files.delete(dst);
            System.out.println("PASS four expected error stages, redaction and original retention");
        } finally {Files.delete(dir);}
    }
}
