package local.family.vault.nativebridge;
import java.io.*;
import java.util.*;

public final class CoreChecks {
    static int checks;
    static void yes(boolean condition){if(!condition)throw new AssertionError("Check "+(checks+1));checks++;}
    interface Op {void run()throws Exception;}
    static void rejects(Op op)throws Exception{try{op.run();throw new AssertionError("Expected failure");}catch(Exception expected){checks++;}}
    public static void main(String[] args)throws Exception{
        yes(CoreContract.validId("client_1"));yes(!CoreContract.validId("../path"));yes(!CoreContract.validId("x".repeat(65)));
        yes(CoreContract.validMime("*/*"));yes(CoreContract.validMime("image/png"));yes(!CoreContract.validMime("../bad"));yes(!CoreContract.validMime("image/png/a"));
        yes(CoreContract.validName("Family.pdf"));yes(CoreContract.validName("文件.pdf"));yes(!CoreContract.validName(".."));yes(!CoreContract.validName("../file"));yes(!CoreContract.validName("x\\y"));yes(!CoreContract.validName(" x"));yes(!CoreContract.validName("a\nb"));
        yes("android.permission.CAMERA".equals(CoreContract.permission("camera",30)));
        yes("android.permission.RECORD_AUDIO".equals(CoreContract.permission("microphone",30)));
        yes(CoreContract.permission("notifications",32)==null);
        yes("android.permission.POST_NOTIFICATIONS".equals(CoreContract.permission("notifications",33)));
        yes(CoreContract.permission("manage_external_storage",35)==null);
        yes(!CoreContract.supportedPermissionKey("contacts"));
        RequestFence f=new RequestFence(7100,3);int a=f.start();yes(a==7101);rejects(f::start);
        f.cancel();int b=f.start();yes(b==7102);yes(!f.accept(a));yes(f.accept(b));yes(!f.accept(b));
        int c=f.start();yes(c==7103);yes(f.owns(c));yes(!f.owns(8201));f.cancel();rejects(f::start);
        ScopedHandles<String> table=new ScopedHandles<>(5);
        ScopedHandles.Entry<String> ro=table.add("private_uri",ScopedHandles.Mode.FOLDER,false,null);
        yes(table.get(ro.id).value.equals("private_uri"));yes(!ro.id.contains("private_uri"));
        rejects(()->table.add("bad",ScopedHandles.Mode.CREATED_WRITE,true,ro.id));
        ScopedHandles.Entry<String> leaf=table.add("private_child",ScopedHandles.Mode.READ,false,ro.id);
        yes(table.isDescendantOrSelf(leaf.id,ro.id));yes(table.consumeWrite(leaf.id)==null);
        ScopedHandles.Entry<String> rw=table.add("folder",ScopedHandles.Mode.FOLDER,true,null);
        ScopedHandles.Entry<String> dest=table.add("write_uri",ScopedHandles.Mode.CREATED_WRITE,true,rw.id);
        yes(table.consumeWrite(dest.id)==dest);yes(table.consumeWrite(dest.id)==null);
        ScopedHandles.Entry<String> sub=table.add("subfolder",ScopedHandles.Mode.FOLDER,true,rw.id);
        yes(table.available()==0);rejects(()->table.add("extra",ScopedHandles.Mode.READ,false,null));
        yes(table.close(rw.id));yes(table.get(dest.id)==null&&table.get(sub.id)==null);yes(table.get(leaf.id)!=null);
        rejects(()->table.add("orphan",ScopedHandles.Mode.READ,false,rw.id));
        yes(table.close(ro.id));yes(table.get(leaf.id)==null&&table.available()==5);
        ScopedHandles.Entry<String> old=table.add("old",ScopedHandles.Mode.READ,false,null);table.clear();yes(table.get(old.id)==null);
        StreamBudget budget=new StreamBudget(8);yes(budget.remaining()==8);budget.reserve(3);yes(budget.total()==3);budget.reserve(5);yes(budget.remaining()==0);rejects(()->budget.reserve(1));budget.finish();yes(budget.terminal());rejects(()->budget.reserve(0));rejects(budget::finish);
        StreamBudget cancelled=new StreamBudget(8);cancelled.reserve(2);cancelled.abort();yes(cancelled.terminal());rejects(()->cancelled.reserve(1));
        rejects(()->new StreamBudget(CoreContract.MAX_STREAM_BYTES+1L));
        CoreMailbox mailbox=new CoreMailbox();byte[] oldest={1};
        yes(mailbox.offer(oldest));for(int i=2;i<=8;i++)yes(mailbox.offer(new byte[]{(byte)i}));
        yes(!mailbox.offer(new byte[]{9}));yes(mailbox.poll()[0]==1);yes(mailbox.offer(new byte[]{9}));
        mailbox.clear();yes(mailbox.poll()==null);rejects(()->mailbox.offer(new byte[CoreContract.MAX_EVENT+1]));
        // No terminal-event eviction; only caller's explicit epoch reset drops stale events.
        System.out.println(checks+" core host checks passed: MIME/permission bounds, stale codes, scoped handles, write single-use, recursive close, stream budget, mailbox overflow.");
    }
}
