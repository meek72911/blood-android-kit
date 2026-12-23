package local.family.vault.nativebridge;

import java.io.*;
import java.util.concurrent.atomic.AtomicBoolean;

final class Bounded {
    static final int MAX = 8 * 1024 * 1024;
    static final class WipingBuffer extends ByteArrayOutputStream {
        WipingBuffer(int size){super(size);}
        void wipe(){java.util.Arrays.fill(buf,(byte)0);reset();}
    }
    static byte[] read(InputStream in, long length, AtomicBoolean cancel) throws IOException {
        if (length > MAX || length == 0 || in == null) throw new IOException();
        WipingBuffer out = new WipingBuffer(length > 0 ? (int)length : 8192);
        byte[] buf = new byte[32768];
        try {
        for (;;) {
            if (cancel.get()) throw new InterruptedIOException();
            int n = in.read(buf);
            if (n == -1) break;
            if (n <= 0 || n > MAX - out.size()) throw new IOException();
            out.write(buf, 0, n);
        }
        if (out.size()==0 || (length>0 && length!=out.size()) || cancel.get()) throw new IOException();
        return out.toByteArray();
        }finally{out.wipe();java.util.Arrays.fill(buf,(byte)0);}
    }
    static String clean(String s) {
        return s.replaceAll("[\\p{C}\\p{Z}\\s/\\\\]+"," ").trim();
    }
}
