package local.shield;

import java.security.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Local test double only. A real verifier must run behind a trusted service. */
final class Challenge {
    static final String ACTION = "Approve 15 demo points for Fictional Co";
    final PublicKey enrolled;
    private final byte[] payload;
    private final long issued;
    private boolean spent;

    Challenge(PublicKey enrolled, long now) {
        this.enrolled = enrolled;
        issued = now;
        byte[] action = ("shield.demo.v1|" + ACTION + "|").getBytes(StandardCharsets.UTF_8);
        payload = new byte[action.length+32];
        new SecureRandom().nextBytes(payload);
        System.arraycopy(action,0,payload,0,action.length);
    }
    byte[] message() { return payload.clone(); }
    synchronized void revoke() { spent = true; }
    synchronized boolean accept(byte[] signature, long now) throws GeneralSecurityException {
        if (spent || now < issued || now-issued >= 60000) return false;
        spent = true;
        Signature verifier = Signature.getInstance("SHA256withECDSA");
        verifier.initVerify(enrolled);
        verifier.update(payload);
        return verifier.verify(signature);
    }
}
