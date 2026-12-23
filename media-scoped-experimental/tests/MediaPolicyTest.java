import dev.blood.android.media.MediaPolicy;
import java.io.*;
public final class MediaPolicyTest{
  static int n; static void check(boolean ok){n++;if(!ok)throw new AssertionError("check "+n);}
  public static void main(String[] x)throws Exception{
    check(MediaPolicy.id("req_01"));check(!MediaPolicy.id("../x"));check(!MediaPolicy.id(""));check(!MediaPolicy.id("x".repeat(65)));
    for(String s:new String[]{"image/*","video/*","audio/*"})check(MediaPolicy.pickMime(s));
    check(!MediaPolicy.pickMime("*/*"));check(!MediaPolicy.pickMime("file:///etc/passwd"));
    check(MediaPolicy.allowedMime("image/png"));check(!MediaPolicy.allowedMime("text/plain"));check(!MediaPolicy.allowedMime("image/"+"x".repeat(60)));
    check(MediaPolicy.edge(32));check(MediaPolicy.edge(320));check(!MediaPolicy.edge(321));check(!MediaPolicy.edge(-1));
    check(MediaPolicy.imageDimensions(100,100));check(!MediaPolicy.imageDimensions(Integer.MAX_VALUE,1));
    check(MediaPolicy.previewDimensions(320,1,320));check(!MediaPolicy.previewDimensions(321,1,320));check(!MediaPolicy.previewDimensions(0,50,320));
    check(MediaPolicy.fileSize(0));check(MediaPolicy.fileSize(MediaPolicy.MAX_INPUT_BYTES));check(!MediaPolicy.fileSize(-1));check(!MediaPolicy.fileSize(MediaPolicy.MAX_INPUT_BYTES+1));
    check(MediaPolicy.clipboard("abc"));check(!MediaPolicy.clipboard(""));check(!MediaPolicy.clipboard("a".repeat(1025)));check(!MediaPolicy.clipboard("😀".repeat(800)));
    check(MediaPolicy.nonnegative("123",123)==123);check(MediaPolicy.nonnegative(null,123)==-1);check(MediaPolicy.nonnegative("124",123)==-1);check(MediaPolicy.nonnegative("-1",123)==-1);check(MediaPolicy.nonnegative("9223372036854775808",Long.MAX_VALUE)==-1);
    byte[] fake={1,2,3,4,5};
    try(MediaPolicy.Limited in=new MediaPolicy.Limited(new ByteArrayInputStream(fake),3)){
      check(in.available()==3);check(in.read()==1);check(in.skip(1)==1);check(in.read()==3);check(in.read()==-1);check(in.read(fake,0,0)==0);check(in.available()==0);
    }
    try(MediaPolicy.Limited in=new MediaPolicy.Limited(new ByteArrayInputStream(fake),2)){byte[] b=new byte[8];check(in.read(b)==2);check(in.read(b)==-1);check(b[0]==1&&b[1]==2);}
    MediaPolicy.LimitedOutput out=new MediaPolicy.LimitedOutput();
    out.write(new byte[MediaPolicy.MAX_PREVIEW_BYTES]);check(out.bytes().length==MediaPolicy.MAX_PREVIEW_BYTES);
    try{out.write(1);throw new AssertionError("overflow accepted");}catch(IOException e){check(true);}
    MediaPolicy.PickerFence fence=new MediaPolicy.PickerFence();int a=fence.begin();check(a==0x4000);check(fence.accepts(a));check(fence.begin()==-1);fence.clear();check(!fence.accepts(a));int b=fence.begin();check(b==a+1);check(!fence.accepts(a));check(fence.accepts(b));fence.clear();check(!fence.accepts(b));
    for(int i=0;i<100;i++){int c=fence.begin();check(c>b);check(fence.accepts(c));fence.clear();check(!fence.accepts(c));b=c;}
    MediaPolicy.ResumeSlot<byte[]> slot=new MediaPolicy.ResumeSlot<>();
    byte[] pending={7,9},other={3};check(slot.peek()==null);check(slot.offer(pending));check(!slot.offer(other));check(slot.peek()==pending);check(slot.take()==pending);check(slot.take()==null);
    // Cancel/lock/destroy/timeout take and wipe one slot; a stale timer cannot take a newer callback.
    for(int i=0;i<100;i++){byte[] first={1,2};byte[] second={3,4};check(slot.offer(first));byte[] discarded=slot.take();java.util.Arrays.fill(discarded,(byte)0);check(first[0]==0&&first[1]==0);check(slot.offer(second));check(slot.peek()!=first);check(slot.take()==second);check(slot.peek()==null);}
    System.out.println("MediaPolicy "+n+" host checks passed");
  }
}
