package dev.blood.android.integration;
import java.util.HashSet;
import java.util.Set;

/** Single active cross-module operation. Request IDs cannot be reused in an Activity lifetime. */
public final class RequestGate {
    public enum Decision { ACCEPTED, DUPLICATE, BUSY, INVALID, LIMIT }
    private static final int MAX_IDS=8192;
    private String primary;
    private Route.Lane lane=Route.Lane.UNSUPPORTED;
    private final Set<String> auxiliary=new HashSet<>(),seen=new HashSet<>();
    public synchronized Decision begin(String id,int op,String target){
        if(!Route.validId(id))return Decision.INVALID;
        if(seen.contains(id))return Decision.DUPLICATE;
        if(seen.size()>=MAX_IDS)return Decision.LIMIT;
        // Even rejected well-formed IDs are consumed: a late response can never satisfy a later request.
        seen.add(id);
        if(Route.lane(op)==Route.Lane.UNSUPPORTED)return Decision.INVALID;
        boolean aux=op==5||op==108||op==118||op==211||op==217;
        if(aux){
            if(primary==null||!primary.equals(target)||lane!=Route.lane(op)||auxiliary.size()>=4)return Decision.BUSY;
            auxiliary.add(id);return Decision.ACCEPTED;
        }
        if(primary!=null||!auxiliary.isEmpty())return Decision.BUSY;
        primary=id;lane=Route.lane(op);return Decision.ACCEPTED;
    }
    public synchronized boolean pending(String id){return id!=null&&(id.equals(primary)||auxiliary.contains(id));}
    public synchronized int pendingCount(){return (primary==null?0:1)+auxiliary.size();}
    public synchronized boolean finish(String id){
        if(id==null)return false;
        if(id.equals(primary)){primary=null;lane=Route.Lane.UNSUPPORTED;return true;}
        return auxiliary.remove(id);
    }
    public synchronized void clear(){primary=null;lane=Route.Lane.UNSUPPORTED;auxiliary.clear();}
}
