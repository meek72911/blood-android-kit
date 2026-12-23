package local.shield;

import android.content.ContentResolver;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.Arrays;

final class Portable {
    // The synthetic v1 backup is under 128 bytes. Never accept arbitrary document sizes.
    static byte[] read(ContentResolver resolver, Uri uri, CancellationSignal cancel) throws IOException {
        ParcelFileDescriptor fd = resolver.openFileDescriptor(uri, "r", cancel);
        if (fd == null) throw new IOException();
        try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(fd)) {
            long size = fd.getStatSize();
            if (size < 1 || size > 1024) throw new IOException();
            byte[] buffer = new byte[1025];
            int n = 0;
            try {
                while (n < buffer.length) {
                    cancel.throwIfCanceled();
                    int count = in.read(buffer, n, buffer.length - n);
                    if (count < 0) break;
                    if (count == 0) throw new IOException();
                    n += count;
                }
                if (n != size || n == buffer.length) throw new IOException();
                return Arrays.copyOf(buffer, n);
            } finally { Arrays.fill(buffer, (byte)0); }
        }
    }

    static void publish(ContentResolver resolver, Uri uri, byte[] encrypted, Operation operation,
                        CancellationSignal cancel) throws Exception {
        // "rw" avoids requesting truncation. Reject streams without a verifiable empty regular file.
        ParcelFileDescriptor fd = resolver.openFileDescriptor(uri, "rw", cancel);
        if (fd == null) throw new IOException();
        try (FileOutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(fd)) {
            if (fd.getStatSize() != 0 || out.getChannel().position() != 0) throw new IOException();
            operation.beginCommit();
            out.write(encrypted);
            out.getFD().sync();
        }
        if (!MessageDigest.isEqual(encrypted, read(resolver, uri, cancel))) throw new IOException();
    }
}
