package local.shield;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.security.*;
import java.security.cert.CertificateFactory;
import javax.net.ssl.*;
import java.util.Arrays;

/** Isolated test JVM. Uses the default hostname verifier throughout. */
public class Loopback {
    public static void main(String[] args) throws Exception {
        KeyStore ks=KeyStore.getInstance("PKCS12");
        ks.load(null,null);
        try(InputStream input=Files.newInputStream(Paths.get(args[0]))) {
            ks.setCertificateEntry("local", CertificateFactory.getInstance("X.509").generateCertificate(input));
        }
        TrustManagerFactory tm=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tm.init(ks);
        SSLContext ctx=SSLContext.getInstance("TLS");
        ctx.init(null,tm.getTrustManagers(),null);
        BoundedHttps client=new BoundedHttps("https://demo.example.test/status",64,5000);
        String[] tests={"valid","untrusted","hostname","redirect","large"};
        for(int i=0;i<tests.length;i++) {
            final int k=i;
            URL url=new URL("https://127.0.0.1:"+args[i==2?2:1]+"/"+tests[i]);
            try {
                byte[] result=client.fetch(unused->{
                    HttpsURLConnection c=(HttpsURLConnection)url.openConnection(Proxy.NO_PROXY);
                    if(k!=1) c.setSSLSocketFactory(ctx.getSocketFactory());
                    return c;
                });
                if(i!=0 || !Arrays.equals(result,new byte[]{79,75})) throw new AssertionError();
            } catch(IOException e) {
                if(i==0) throw e;
            }
            System.out.println("PASS loopback "+tests[i]);
        }
    }
}
