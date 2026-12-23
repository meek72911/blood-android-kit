package local.family.vault.nativebridge;
import dev.blood.android.integration.*;
import dev.blood.android.media.MediaPolicy;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;
/** Existing production guard classes, invoked with synthetic inputs only. */
public final class GuardChecks {
 static int n=0;
 static void yes(boolean x){if(!x)throw new AssertionError("check "+(n+1));n++;}
 interface Run {void run() throws Exception;}
 static void rejects(Run r)throws Exception{try{r.run();throw new AssertionError("expected rejection");}catch(Exception expected){n++;}}
 static void report(String ids,int before){System.out.println(ids+" | "+(n-before)+" host assertions passed");}
 public static void main(String[] args)throws Exception {
  int b=n;
  RequestGate g=new RequestGate();yes(g.begin("primary",104,null)==RequestGate.Decision.ACCEPTED);
  yes(g.begin("primary",108,"primary")==RequestGate.Decision.DUPLICATE);
  yes(g.pending("primary"));yes(g.begin("second",1,null)==RequestGate.Decision.BUSY);
  yes(g.begin("wrong",108,"different")==RequestGate.Decision.BUSY);yes(g.pending("primary"));
  yes(g.begin("wronglane",5,"primary")==RequestGate.Decision.BUSY);yes(g.pending("primary"));
  yes(g.begin("cancel",108,"primary")==RequestGate.Decision.ACCEPTED);
  yes(g.finish("primary"));yes(!g.finish("primary"));yes(g.finish("cancel"));yes(!g.finish("cancel"));
  yes(!g.pending("primary"));yes(g.begin("primary",104,null)==RequestGate.Decision.DUPLICATE);
  yes(g.begin("second",104,null)==RequestGate.Decision.DUPLICATE);
  yes(g.begin("fresh",104,null)==RequestGate.Decision.ACCEPTED);
  yes(!g.finish("primary"));yes(g.pending("fresh"));g.clear();yes(!g.pending("fresh"));yes(g.begin("fresh",1,null)==RequestGate.Decision.DUPLICATE);
  report("48,49,53,54*,55*",b);b=n;
  yes(Route.validRequest(new byte[4096]));yes(!Route.validRequest(new byte[4097]));yes(!Route.validRequest(new byte[0]));yes(!Route.validRequest(null));
  // Exact decoder primitive used in IntegratedActivity; Android JSONObject itself not run here.
  yes(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(new byte[]{'{','}'})).toString().equals("{}"));
  for(byte[] invalid:new byte[][]{{(byte)0xff},{(byte)0xc0,(byte)0x80},{(byte)0xed,(byte)0xa0,(byte)0x80},{(byte)0xe2,(byte)0x82}})
   rejects(()->StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(invalid)));
  report("50,51*",b);b=n;
  // Reservation budget and queue: model the real sequence under serialized transfer lock.
  ResponseQueue q=new ResponseQueue();RequestGate r=new RequestGate();
  for(int i=0;i<15;i++){yes(TransferBudget.canReserve(q.size(),r.pendingCount()));yes(q.offer(new byte[]{(byte)i}));}
  yes(r.begin("reserved",1,null)==RequestGate.Decision.ACCEPTED);
  yes(!TransferBudget.canReserve(q.size(),r.pendingCount()));
  yes(TransferBudget.hasReservedTerminal(q.size(),r.pendingCount()));yes(q.offer(new byte[]{99}));yes(r.finish("reserved"));
  yes(q.size()==16);for(int i=0;i<15;i++)yes(q.poll()[0]==(byte)i);yes(q.poll()[0]==99);
  byte[] junk={1,2,3};yes(q.offer(junk));q.clear();yes(Arrays.equals(junk,new byte[3]));yes(q.poll()==null);
  report("56*,70*,77*",b);b=n;
  // Picker lifecycle fences, bounded deferred slot and opaque capability IDs.
  RequestFence rf=new RequestFence(7100,5);int first=rf.start();rf.cancel();int second=rf.start();
  yes(second>first);yes(!rf.accept(first));yes(rf.accept(second));yes(!rf.accept(second));
  MediaPolicy.ResumeSlot<byte[]> slot=new MediaPolicy.ResumeSlot<>();byte[] raw={7,8,9};
  yes(slot.offer(raw));yes(!slot.offer(new byte[]{1}));yes(slot.take()==raw);Arrays.fill(raw,(byte)0);yes(slot.take()==null);
  report("57*,61*,71*,73*,75*",b);b=n;
  yes(CoreContract.permission("notifications",30)==null);yes(CoreContract.permission("notifications",31)==null);
  yes(CoreContract.permission("notifications",32)==null);yes("android.permission.POST_NOTIFICATIONS".equals(CoreContract.permission("notifications",33)));
  yes(!CoreContract.supportedPermissionKey("location"));yes(!CoreContract.supportedPermissionKey("manage_external_storage"));
  report("59*,60",b);b=n;
  ScopedHandles<String> h=new ScopedHandles<>(5);
  ScopedHandles.Entry<String> parent=h.add("synthetic-folder",ScopedHandles.Mode.FOLDER,true,null);
  ScopedHandles.Entry<String> child=h.add("synthetic-doc",ScopedHandles.Mode.READ,false,parent.id);
  ScopedHandles.Entry<String> folder=h.add("synthetic-nested",ScopedHandles.Mode.FOLDER,true,parent.id);
  ScopedHandles.Entry<String> inner=h.add("synthetic-nested-doc",ScopedHandles.Mode.READ,false,folder.id);
  ScopedHandles.Entry<String> dest=h.add("synthetic-new",ScopedHandles.Mode.CREATED_WRITE,true,parent.id);
  yes(!child.id.equals(inner.id));yes(!child.id.contains("synthetic"));yes(h.consumeWrite(child.id)==null);
  yes(h.consumeWrite(dest.id)==dest);yes(h.consumeWrite(dest.id)==null);yes(h.available()==0);
  rejects(()->h.add("extra",ScopedHandles.Mode.READ,false,null));
  yes(h.isDescendantOrSelf(inner.id,parent.id));yes(h.close(parent.id));yes(h.available()==5);
  yes(h.get(child.id)==null&&h.get(folder.id)==null&&h.get(inner.id)==null&&h.get(dest.id)==null);
  ScopedHandles<String> fresh=new ScopedHandles<>(5);yes(fresh.get(parent.id)==null);yes(fresh.get(child.id)==null);
  ScopedHandles.Entry<String> ro=fresh.add("readonly",ScopedHandles.Mode.FOLDER,false,null);
  rejects(()->fresh.add("write",ScopedHandles.Mode.CREATED_WRITE,true,ro.id));
  StreamBudget budget=new StreamBudget(3);budget.reserve(2);yes(budget.remaining()==1);
  rejects(()->budget.reserve(2));budget.abort();yes(budget.terminal());rejects(()->budget.reserve(1));rejects(budget::finish);
  StreamBudget ok=new StreamBudget(3);ok.reserve(3);ok.finish();yes(ok.terminal());rejects(ok::finish);
  report("62*,63*,64*,65*,66*,67*,72*,76*",b);b=n;
  // Simulated monotonic timestamps directly exercise production SessionWindow.
  SessionWindow w=new SessionWindow();yes(!w.valid(0));w.begin(1000);yes(w.valid(1000));
  yes(w.remaining(1000)==SessionWindow.SESSION_MS);yes(w.valid(270999));yes(!w.valid(271000));
  yes(!w.enter(271000));yes(!w.active());w.begin(5000);w.leave(6000,false);
  yes(w.valid(125999));yes(!w.valid(126000));yes(!w.enter(126000));
  w.begin(1000);w.leave(10000,true);yes(w.enter(100000));yes(w.deadline()==271000);
  w.clear();yes(!w.valid(100000));
  report("68*,69*,70*",b);b=n;
  CommitToken c=new CommitToken(false,()->100L,100L);rejects(()->c.publish(()->{throw new AssertionError("must not publish");}));
  CommitToken cancelled=new CommitToken(false);yes(!cancelled.cancel());rejects(()->cancelled.publish(()->{}));
  CommitToken committed=new CommitToken(false);committed.publish(()->{});yes(committed.cancel());yes(committed.committed());rejects(()->committed.publish(()->{}));
  yes(RedactionReason.DEFAULT.equals(RedactionReason.sanitized("media_pick","ok","fixture-secret@example.invalid")));
  yes(RedactionReason.LOCKED.equals(RedactionReason.sanitized("media_camera_preview","cancelled","screen_locked")));
  CoreMailbox m=new CoreMailbox();byte[] bytes={1,2};yes(m.offer(bytes));m.clear();yes(Arrays.equals(bytes,new byte[2]));yes(m.poll()==null);
  report("76*,77*",b);
  System.out.println("TOTAL "+n+" host assertions passed; '*' is partial guard evidence only, not Android functional acceptance.");
 }
}
