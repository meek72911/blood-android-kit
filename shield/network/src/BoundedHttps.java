package local.shield;

import java.io.*;
import java.net.CookieHandler;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.util.concurrent.*;
import javax.net.ssl.HttpsURLConnection;

/** Opt-in anonymous GET to one fixed developer-reviewed endpoint. No uploads. */
public final class BoundedHttps {
    private static final ThreadPoolExecutor WORKERS = new ThreadPoolExecutor(
            2, 2, 10L, TimeUnit.SECONDS, new ArrayBlockingQueue<Runnable>(2),
            new ThreadFactory() {
                @Override public Thread newThread(Runnable job) {
                    Thread thread = new Thread(job, "Shield-GET");
                    thread.setDaemon(true);
                    return thread;
                }
            });
    static { WORKERS.allowCoreThreadTimeOut(true); }
    private final URL endpoint;
    private final int maxBytes, timeoutMs;

    public BoundedHttps(String approvedUrl, int maxBytes, int timeoutMs) {
        if (maxBytes < 1 || maxBytes > 1048576 || timeoutMs < 50 || timeoutMs > 30000)
            throw new IllegalArgumentException("Invalid HTTPS limits");
        this.maxBytes = maxBytes;
        this.timeoutMs = timeoutMs;
        this.endpoint = endpoint(approvedUrl);
    }

    private static URL endpoint(String text) {
        if (text == null || text.length() > 512) throw new IllegalArgumentException("Invalid endpoint");
        try {
            URI u = new URI(text);
            String host = u.getHost();
            String path = u.getRawPath();
            if ("https".equals(u.getScheme()) && host != null && host.length() <= 253 &&
                    host.matches("[a-z0-9.-]+[.][a-z]{2,63}") &&
                    path != null && path.matches("/[a-zA-Z0-9._/-]*") &&
                    !path.contains("//") && (path + "/").indexOf("/../") == -1 &&
                    (path + "/").indexOf("/./") == -1 &&
                    text.equals("https://" + host + path)) return u.toURL();
        } catch (URISyntaxException | IOException ignored) { }
        throw new IllegalArgumentException("Invalid endpoint");
    }

    interface Transport { HttpsURLConnection connect(URL url) throws IOException; }

    /** Blocking. Call off the UI thread. Interrupt the caller on cancellation. */
    public byte[] get() throws IOException {
        return fetch(new Transport() {
            @Override public HttpsURLConnection connect(URL url) throws IOException {
                return (HttpsURLConnection) url.openConnection();
            }
        });
    }

    byte[] fetch(final Transport transport) throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        final long start = System.nanoTime();
        Future<byte[]> job;
        try {
            job = WORKERS.submit(new Callable<byte[]>() {
                @Override public byte[] call() throws IOException {
                    if (CookieHandler.getDefault() != null) throw new IOException();
                    checkTime(start);
                    HttpsURLConnection c = transport.connect(endpoint);
                    try {
                        c.setRequestMethod("GET");
                        c.setDoOutput(false);
                        c.setUseCaches(false);
                        c.setInstanceFollowRedirects(false);
                        c.setConnectTimeout(timeoutMs);
                        c.setReadTimeout(timeoutMs);
                        c.setRequestProperty("Accept-Encoding", "identity");
                        c.setRequestProperty("Cache-Control", "no-store");
                        checkTime(start);
                        if (c.getResponseCode() != 200) throw new IOException();
                        String encoding = c.getContentEncoding();
                        if (encoding != null && !"identity".equalsIgnoreCase(encoding))
                            throw new IOException();
                        long length = c.getContentLengthLong();
                        if (length > maxBytes) throw new IOException();
                        try (InputStream in = c.getInputStream()) {
                            ByteArrayOutputStream out = new ByteArrayOutputStream();
                            byte[] chunk = new byte[Math.min(maxBytes, 8192)];
                            while (true) {
                                checkTime(start);
                                int n = in.read(chunk, 0, Math.min(chunk.length, maxBytes-out.size()+1));
                                if (n == -1) break;
                                if (n <= 0 || n > maxBytes-out.size()) throw new IOException();
                                out.write(chunk, 0, n);
                            }
                            if (length >= 0 && length != out.size()) throw new IOException();
                            checkTime(start);
                            return out.toByteArray();
                        }
                    } finally { c.disconnect(); }
                }
            });
        } catch (RejectedExecutionException busy) {
            throw new IOException("Shield network busy");
        }
        try {
            long remaining = TimeUnit.MILLISECONDS.toNanos(timeoutMs) - (System.nanoTime() - start);
            byte[] result = job.get(remaining, TimeUnit.NANOSECONDS);
            checkTime(start);
            return result;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException();
        } catch (ExecutionException | TimeoutException failure) {
            // Do not propagate endpoint, headers, response text or provider errors.
            throw new IOException("Shield HTTPS unavailable");
        } finally { job.cancel(true); }
    }

    private void checkTime(long start) throws IOException {
        if (Thread.currentThread().isInterrupted() ||
            System.nanoTime() - start >= TimeUnit.MILLISECONDS.toNanos(timeoutMs))
            throw new InterruptedIOException();
    }
}
