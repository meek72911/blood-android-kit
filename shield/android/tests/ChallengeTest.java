package local.shield;
import java.security.*;
public class ChallengeTest {
    static byte[] sign(KeyPair pair, Challenge c) throws Exception {
        Signature s=Signature.getInstance("SHA256withECDSA");
        s.initSign(pair.getPrivate());
        s.update(c.message());
        return s.sign();
    }
    public static void main(String[] args) throws Exception {
        KeyPairGenerator g=KeyPairGenerator.getInstance("EC");
        g.initialize(256);
        KeyPair k=g.generateKeyPair();
        Challenge c=new Challenge(k.getPublic(),0);
        byte[] ok=sign(k,c);
        if (!c.accept(ok,1) || c.accept(ok,2)) throw new AssertionError();
        if (new Challenge(k.getPublic(),0).accept(ok,1)) throw new AssertionError();
        c=new Challenge(k.getPublic(),0);
        if (c.accept(sign(g.generateKeyPair(),c),1)) throw new AssertionError();
        c=new Challenge(k.getPublic(),0);
        if (c.accept(sign(k,c),60000)) throw new AssertionError();
        c=new Challenge(k.getPublic(),0);
        c.revoke();
        if (c.accept(sign(k,c),1)) throw new AssertionError();
        System.out.println("PASS 6 local approval checks");
    }
}
