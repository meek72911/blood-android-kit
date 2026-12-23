package local.shield;

final class Lease {
    static final long TTL = 60000;
    private final String address;
    private final int recipient;
    private final long start;
    private boolean closed;
    Lease(String address, int uid, long now) {
        this.address = address;
        recipient = uid;
        start = now;
    }
    synchronized boolean accepts(String uri, int uid, long now) {
        return !closed && address.equals(uri) && recipient == uid && now >= start && now - start < TTL;
    }
    synchronized boolean claim(String uri, int uid, long now) {
        if (!accepts(uri, uid, now)) return false;
        closed = true;
        return true;
    }
    synchronized void cancel() { closed = true; }
}
