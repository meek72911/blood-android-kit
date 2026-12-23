package local.shield;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

public final class LeaseTest {
    static int checks;
    static void require(boolean ok) {
        if (!ok) throw new AssertionError();
        checks++;
    }
    public static void main(String[] args) throws Exception {
        Lease test = new Lease("a", 11, 2);
        require(!test.claim("b", 11, 2));
        require(!test.claim("a", 12, 2));
        require(!test.claim("a", 11, 1));
        require(test.accepts("a", 11, 2));
        require(test.claim("a", 11, Lease.TTL + 1));
        require(!test.claim("a", 11, Lease.TTL + 1));
        Lease expired = new Lease("a", 11, 2);
        require(!expired.claim("a", 11, Lease.TTL + 2));
        Lease revoked = new Lease("a", 11, 2);
        revoked.cancel();
        require(!revoked.claim("a", 11, 3));
        Lease raced = new Lease("a", 11, 2);
        AtomicInteger count = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        Runnable reader = () -> {
            try {
                start.await();
                if (raced.claim("a", 11, 5)) count.incrementAndGet();
            } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        };
        Thread first = new Thread(reader);
        Thread second = new Thread(reader);
        first.start(); second.start(); start.countDown(); first.join(); second.join();
        require(count.get() == 1);
        System.out.println("Share lease checks passed: " + checks);
    }
}
