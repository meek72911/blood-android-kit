package local.shield;
import java.io.*;
import java.security.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
public final class ReportTest {
    static String body="";
    static int count;
    static void require(boolean truth){if(!truth)throw new AssertionError(); count++;}
    static TestReport report(int n){return new TestReport(n,(done,summary,log)->body=log);}
    public static void main(String[] args) throws Exception {
        TestReport s=report(8);
        String secret="example-sensitive-marker";
        s.test("round trip",()->{});
        s.test("IO",()->{throw new IOException(secret);});
        s.test("Crypto",()->{throw new GeneralSecurityException(secret);});
        s.test("Unsupported",()->{throw new UnsupportedOperationException(secret);});
        s.test("Assertion",()->{throw new AssertionError(secret);});
        s.test("JNI",()->{throw new UnsatisfiedLinkError(secret);});
        s.manual("user",true);
        s.absent("offline");
        s.finish(false);
        require(!body.contains(secret));
        require(body.contains("COMPLETE  8/8"));
        require(body.contains("1 passed   4 failed   2 skipped   1 unavailable"));
        require(body.contains(" ms]"));
        require(body.contains("NOT_IMPLEMENTED"));
        require(body.contains("SKIP"));
        s=report(2);
        s.test("ok",()->{});
        s.cancel();
        try{s.test("must not run",()->{throw new AssertionError();});throw new AssertionError();}
        catch(InterruptedException e){s.finish(false);}
        require(body.contains("STOPPED  1/2"));
        require(!body.contains("must not run"));
        s=report(1);
        s.finish(false);
        require(body.contains("INCOMPLETE"));
        s=report(80);
        for(int i=0;i<80;i++)s.test(String.join("",Collections.nCopies(72,"x")),()->{throw new LinkageError(secret);});
        s.finish(false);
        require(body.getBytes(StandardCharsets.UTF_8).length<16384);
        require(!body.contains(secret));
        System.out.println("Report checks PASS "+count);
    }
}
