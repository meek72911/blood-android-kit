package local.shield;

import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.function.LongSupplier;

/** Lifecycle guard only. Authorization always requires the prompt's Keystore cipher. */
class Operation {
    static final long TIMEOUT = 60000;
    private final LongSupplier clock;
    private final long start;
    private char[] password;
    private boolean consumed, cancelled, committed;

    Operation(char[] secret, LongSupplier clock) {
        this.clock = clock;
        this.start = clock.getAsLong();
        this.password = secret;
    }
    synchronized void cancel() {
        cancelled = true;
        Arrays.fill(password, '\0');
    }
    synchronized boolean valid() {
        return !cancelled && !committed && clock.getAsLong() - start < TIMEOUT;
    }
    synchronized char[] takePassword() throws GeneralSecurityException {
        if (consumed || !valid()) throw new GeneralSecurityException();
        consumed = true;
        char[] result = password;
        password = new char[0];
        return result;
    }
    // Crossing this point makes publication non-cancellable.
    synchronized void beginCommit() throws GeneralSecurityException {
        if (!consumed || !valid()) throw new GeneralSecurityException();
        committed = true;
    }
    synchronized boolean committing() { return committed; }
}
