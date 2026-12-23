package local.family.vault.nativebridge;
import java.util.*;

/** Opaque bounded temporary capability registry. Underlying provider references stay in Java. */
public final class ScopedHandles<T> {
    public enum Mode { READ, CREATED_WRITE, FOLDER }
    public static final class Entry<T> {
        public final String id,parent; public final T value;public final Mode mode;public final boolean writable;
        private boolean consumed;
        private Entry(String id,String parent,T v,Mode m,boolean w){this.id=id;this.parent=parent;value=v;mode=m;writable=w;}
    }
    private final LinkedHashMap<String,Entry<T>> entries=new LinkedHashMap<>();
    private final int max;
    public ScopedHandles(int bound){if(bound<1||bound>CoreContract.MAX_HANDLES)throw new IllegalArgumentException();max=bound;}
    public synchronized int available(){return max-entries.size();}
    public synchronized Entry<T> add(T value,Mode mode,boolean writable,String parent){
        if(value==null||mode==null||available()==0)throw new IllegalStateException("Handle limit");
        if(parent!=null){Entry<T> p=entries.get(parent);if(p==null||p.mode!=Mode.FOLDER||(!p.writable&&writable))throw new IllegalArgumentException("Invalid parent");}
        String id=UUID.randomUUID().toString();Entry<T> e=new Entry<>(id,parent,value,mode,writable);entries.put(id,e);return e;
    }
    public synchronized Entry<T> get(String id){return CoreContract.validId(id)?entries.get(id):null;}
    /** A created destination can be opened for write at most once, even on a failed attempt. */
    public synchronized Entry<T> consumeWrite(String id){
        Entry<T> e=get(id);if(e==null||e.mode!=Mode.CREATED_WRITE||!e.writable||e.consumed)return null;e.consumed=true;return e;
    }
    public synchronized boolean close(String id){
        if(!entries.containsKey(id))return false;
        Set<String> remove=new HashSet<>();remove.add(id);
        boolean grew;
        do{grew=false;for(Entry<T> e:entries.values())if(e.parent!=null&&remove.contains(e.parent)&&remove.add(e.id))grew=true;}while(grew);
        for(String item:remove)entries.remove(item);return true;
    }
    public synchronized boolean isDescendantOrSelf(String candidate,String ancestor){
        for(Entry<T> e=get(candidate);e!=null;e=e.parent==null?null:entries.get(e.parent))if(e.id.equals(ancestor))return true;
        return false;
    }
    public synchronized void clear(){entries.clear();}
}
