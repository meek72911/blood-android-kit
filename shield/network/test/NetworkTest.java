package local.shield;

import java.io.*;
import java.net.*;
import java.security.cert.Certificate;
import java.util.Arrays;
import javax.net.ssl.*;

public final class NetworkTest {
    private static int checks;
    private static final String URL_TEXT = "https://service.example.test/v1/check";
    private static final BoundedHttps GET = new BoundedHttps(URL_TEXT, 4, 3000);
    private static class Mock extends HttpsURLConnection implements BoundedHttps.Transport {
        int status = 200;
        long size = -1;
        String encoding;
        byte[] body = new byte[]{1,2,3,4};
        boolean ended, opened;
        Mock() throws IOException { super(new URL(URL_TEXT)); }
        @Override public HttpsURLConnection connect(URL target) {
            if (!target.toExternalForm().equals(URL_TEXT)) throw new AssertionError();
            return this;
        }
        @Override public void connect() { throw new AssertionError("real connection"); }
        @Override public String getCipherSuite() { return null; }
        @Override public Certificate[] getLocalCertificates() { return null; }
        @Override public Certificate[] getServerCertificates() { return null; }
        @Override public boolean usingProxy() { return false; }
        @Override public void disconnect() { ended = true; }
        @Override public int getResponseCode() throws IOException { return status; }
        @Override public long getContentLengthLong() { return size; }
        @Override public String getContentEncoding() { return encoding; }
        @Override public InputStream getInputStream() {
            opened = true;
            return new ByteArrayInputStream(body);
        }
    }
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
        System.out.println("PASS " + label);
    }
    private static void blocked(BoundedHttps client, Mock mock, String name) throws Exception {
        try { client.fetch(mock); }
        catch (IOException e) {
            check(!e.toString().contains("private") && !e.toString().contains("busy") && e.getCause() == null, name);
            return;
        }
        throw new AssertionError(name);
    }
    public static void main(String[] args) throws Exception {
        for (String url : new String[]{"http://service.test/", "https://a:b@service.test/",
             URL_TEXT+"?query",URL_TEXT+"#frag",URL_TEXT+"/../x",URL_TEXT+"/%2e%2e",
             "https://localhost/","https://127.0.0.1/","https://service.test:444/",
             URL_TEXT+"//path"}) {
            try { new BoundedHttps(url,4,100); throw new AssertionError(); }
            catch (IllegalArgumentException ok) { check(true,"invalid destination"); }
        }
        Mock mock = new Mock();
        check(Arrays.equals(GET.fetch(mock), mock.body), "exact limit");
        check(mock.ended && mock.opened && !mock.getInstanceFollowRedirects() &&
              !mock.getUseCaches() && !mock.getDoOutput() && "GET".equals(mock.getRequestMethod()) &&
              mock.getConnectTimeout() == 3000 && mock.getReadTimeout() == 3000 &&
              "identity".equals(mock.getRequestProperty("Accept-Encoding")), "request policy");
        mock = new Mock(); mock.status=302;
        blocked(GET,mock,"redirect");
        check(mock.ended && !mock.opened,"no redirect body");
        mock = new Mock(); mock.status=401;
        blocked(GET,mock,"auth challenge");
        mock = new Mock(); mock.encoding="gzip";
        blocked(GET,mock,"compressed body");
        mock = new Mock(); mock.size=5;
        blocked(GET,mock,"oversized declared");
        mock = new Mock(); mock.body=new byte[5];
        blocked(GET,mock,"oversized unknown");
        mock = new Mock(); mock.body=new byte[2]; mock.size=4;
        blocked(GET,mock,"short response");
        blocked(GET,new Mock() {
            @Override public int getResponseCode() throws IOException {
                throw new SSLHandshakeException("private");
            }
        },"TLS error redacted");
        blocked(new BoundedHttps(URL_TEXT,4,80),new Mock() {
            @Override public int getResponseCode() throws IOException {
                try { Thread.sleep(1000); }
                catch (InterruptedException e) { throw new InterruptedIOException(); }
                return 200;
            }
        },"deadline");
        Thread.currentThread().interrupt();
        try { blocked(GET,new Mock(),"cancellation"); }
        finally { Thread.interrupted(); }
        CookieHandler old = CookieHandler.getDefault();
        try {
            CookieHandler.setDefault(new CookieManager());
            blocked(GET,new Mock(),"global cookies");
        } finally { CookieHandler.setDefault(old); }
        System.out.println("Network JVM PASS " + checks + " checks (offline test doubles only)");
    }
}
