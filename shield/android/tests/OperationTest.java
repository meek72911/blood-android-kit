package local.shield;

import java.security.GeneralSecurityException;

public final class OperationTest {
    interface Checked { void run() throws GeneralSecurityException; }
    static int checks;

    static void rejected(Checked operation) {
        try { operation.run(); throw new AssertionError("unexpected acceptance"); }
        catch (GeneralSecurityException expected) { checks++; }
    }
    static void require(boolean ok) {
        if (!ok) throw new AssertionError();
        checks++;
    }
    public static void main(String[] args) throws Exception {
        char[] secret = new char[]{'a'};
        Operation cancelled = new Operation(secret, () -> 1L);
        cancelled.cancel();
        require(secret[0] == 0);
        rejected(cancelled::takePassword);
        rejected(cancelled::beginCommit);
        long[] ms = {1};
        Operation expired = new Operation(new char[0], () -> ms[0]);
        ms[0] += Operation.TIMEOUT;
        rejected(expired::takePassword);
        Operation delayed = new Operation(new char[0], () -> ms[0]);
        delayed.takePassword();
        ms[0] += Operation.TIMEOUT;
        rejected(delayed::beginCommit);
        Operation stopped = new Operation(new char[0], () -> 1L);
        stopped.takePassword();
        stopped.cancel();
        rejected(stopped::beginCommit);
        Operation once = new Operation(new char[0], () -> 1L);
        rejected(once::beginCommit);
        once.takePassword();
        rejected(once::takePassword);
        once.beginCommit();
        rejected(once::beginCommit);
        once.cancel();
        require(once.committing() && !once.valid());
        System.out.println("Operation lifecycle checks passed: " + checks);
    }
}
