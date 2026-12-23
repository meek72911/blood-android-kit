package local.shield;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

public final class StreamTest {
    static final int SIZE = 33 * 1024 * 1024 + 123;
    static final byte[] META = new byte[]{3,7,11};
    static int checks;

    private static InputStream fixture(int length, boolean crash) {
        return new InputStream() {
            int position;
            public int read() { throw new AssertionError(); }
            public int read(byte[] dest, int off, int n) {
                if (crash && position >= 2097152) Runtime.getRuntime().halt(71);
                if (position == length) return -1;
                int count = Math.min(n, length-position);
                for (int i=0;i<count;i++) dest[off+i] = (byte)((position+i)*17);
                position += count;
                return count;
            }
        };
    }

    static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
        System.out.println("PASS stream " + name);
        checks++;
    }
    static void reject(RotationTest.Action a, String label) throws Exception {
        try { a.run(); }
        catch (IOException | GeneralSecurityException e) { check(true, label); return; }
        throw new AssertionError(label);
    }
    static void modify(File path, long offset) throws IOException {
        try (RandomAccessFile f = new RandomAccessFile(path, "rw")) {
            f.seek(offset);
            int b = f.readUnsignedByte();
            f.seek(offset);
            f.write(b^1);
        }
    }
    public static void main(String[] args) throws Exception {
        File root = new File(args[0]);
        File local = new File(root,"local"), portable = new File(root,"portable");
        File copy = new File(root,"copy"), failed = new File(root,"failed");
        javax.crypto.SecretKey a = RotationTest.key(), b = RotationTest.key();
        char[] password = RotationTest.PASS;
        if (args.length > 1) {
            if ("crash".equals(args[1]))
                LargeVault.create(fixture(SIZE,true),META,RotationTest.enc(a),failed);
            else {
                try { LargeVault.restore(portable,password,RotationTest.enc(b),failed); }
                catch (IOException e) {
                    if (!e.toString().contains("File too large")) throw e;
                    System.out.println("PASS stream bounded-filesystem write failure");
                    return;
                }
            }
            throw new AssertionError("fault did not trigger");
        }
        LargeVault.create(fixture(SIZE,false),META,RotationTest.enc(a),local);
        check(LargeVault.matches(local,LargeVault.decrypt(a,local),META,fixture(SIZE,false)),
              "33 MiB + 123 bytes with 32 MiB heap");
        check(!LargeVault.matches(local,LargeVault.decrypt(a,local),new byte[]{4},fixture(SIZE,false)),
              "wrong metadata");
        reject(() -> LargeVault.matches(local,LargeVault.decrypt(b,local),META,fixture(SIZE,false)),
               "wrong device key");
        LargeVault.backup(local,LargeVault.decrypt(a,local),password,portable);
        reject(() -> LargeVault.restore(portable,"incorrect test secret".toCharArray(),
               RotationTest.enc(b),failed),"wrong passphrase");
        for (long position : new long[]{3,7,13,2097152,portable.length()-1}) {
            modify(portable,position);
            reject(() -> LargeVault.restore(portable,password,RotationTest.enc(b),failed),
                   "altered offset " + position);
            modify(portable,position);
        }
        try (RandomAccessFile f = new RandomAccessFile(portable,"rw")) {
            long last = f.length()-1;
            f.seek(last);
            int saved = f.readUnsignedByte();
            f.setLength(last);
            reject(() -> LargeVault.restore(portable,password,RotationTest.enc(b),failed),"truncation");
            f.seek(last);
            f.write(saved);
            f.write(8);
            reject(() -> LargeVault.restore(portable,password,RotationTest.enc(b),failed),"trailing byte");
            f.setLength(last+1);
        }
        check(!failed.exists() && root.list().length==2, "no partial publication");
        LargeVault.restore(portable,password,RotationTest.enc(b),copy);
        check(LargeVault.matches(copy,LargeVault.decrypt(b,copy),META,fixture(SIZE,false)),
              "restored under different key");
        reject(() -> LargeVault.restore(portable,password,RotationTest.enc(b),copy),"occupied slot");
        check(LargeVault.matches(local,LargeVault.decrypt(a,local),META,fixture(SIZE,false)),
              "original intact");
        LargeVault.create(fixture(0,false),META,RotationTest.enc(a),failed);
        check(LargeVault.matches(failed,LargeVault.decrypt(a,failed),META,fixture(0,false)), "empty");
        Files.delete(failed.toPath());
        System.out.println("Streaming JVM PASS "+checks+" checks");
    }
}
