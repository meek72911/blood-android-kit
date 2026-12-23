package local.family.vault.nativebridge;

/** Distinct Activity callback request codes; never reused in an instance. */
public final class RequestFence {
    private final int base,limit;
    private int sequence,active;
    public RequestFence(int base,int limit){if(base<=0||limit<1||base+limit>65535)throw new IllegalArgumentException();this.base=base;this.limit=limit;}
    public int start(){
        if(active!=0||sequence>=limit)throw new IllegalStateException("Request code exhausted/busy");
        return active=base+(++sequence);
    }
    public boolean owns(int code){return code>base&&code<=base+limit;}
    public boolean accept(int code){if(code==0||code!=active)return false;active=0;return true;}
    public void cancel(){active=0;}
}
