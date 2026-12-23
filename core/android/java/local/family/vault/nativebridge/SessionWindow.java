package local.family.vault.nativebridge;

/** A non-renewing UI authorization window, deliberately shorter than Keystore's 300 seconds. */
final class SessionWindow {
    static final long SESSION_MS=270000L;
    static final long BACKGROUND_MS=120000L;
    private long end=-1,awayEnd=-1;
    void begin(long authenticatedAt){end=authenticatedAt+SESSION_MS;awayEnd=-1;}
    boolean active(){return end>=0;}
    long deadline(){return end;}
    long remaining(long now){
        if(!active())return 0;
        return Math.max(0,Math.min(end,awayEnd<0?end:awayEnd)-now);
    }
    boolean valid(long now){return active()&&remaining(now)>0;}
    void leave(long now,boolean picker){
        if(!active())return;
        long deadline=Math.min(end,picker?end:now+BACKGROUND_MS);
        awayEnd=awayEnd<0?deadline:Math.min(awayEnd,deadline);
    }
    boolean enter(long now){
        if(!valid(now)){clear();return false;}
        awayEnd=-1;return true;
    }
    void clear(){end=-1;awayEnd=-1;}
}
