package dev.blood.android.data;
import java.util.concurrent.*;
import java.io.*;
import java.net.SocketTimeoutException;
public final class DataLimitsTest{
 static int count;
 static void yes(boolean b){if(!b)throw new AssertionError("check "+count);count++;}
 static void rejects(Runnable r){try{r.run();throw new AssertionError("accepted bad request");}catch(IllegalArgumentException expected){count++;}}
 public static void main(String[] args)throws Exception{
  yes(DataLimits.id("hello-12_3"));yes(!DataLimits.id("../path"));yes(!DataLimits.id(""));yes(!DataLimits.id("é"));
  yes(!DataLimits.id("a".repeat(65)));yes(DataLimits.id("A".repeat(64)));
  yes(DataLimits.text("é",2));yes(!DataLimits.text("é",1));yes(!DataLimits.text("\ud800",4));
  yes(!DataLimits.text(null,10));yes(DataLimits.text("😀",4));yes(!DataLimits.text("😀",3));
  yes(DataLimits.https("https://example.test/files?q=a").getHost().equals("example.test"));
  for(String s:new String[]{"http://example.test","ftp://example.test","https://u:p@example.test","https:///path","https://example.test/#x","https://example.test:0","https://exa mple.test"})rejects(()->DataLimits.https(s));
  yes(DataLimits.timeout(1000)==1000);yes(DataLimits.timeout(30000)==30000);
  rejects(()->DataLimits.timeout(999));rejects(()->DataLimits.timeout(30001));
  yes(DataLimits.checkedCount(6,4,10)==10);rejects(()->DataLimits.checkedCount(6,5,10));rejects(()->DataLimits.checkedCount(-1,1,10));
  rejects(()->DataLimits.checkedCount(Integer.MAX_VALUE-1,20,Integer.MAX_VALUE));
  DataLimits.Token a=new DataLimits.Token();yes(a.cancel());yes(!a.commit());yes(a.cancelled());yes(a.finish());yes(!a.cancel());
  DataLimits.Token b=new DataLimits.Token();yes(b.commit());yes(!b.cancel());yes(!b.finish());b.bytes(23);yes(b.bytes()==23);
  yes(DataLimits.jobId(1)==0x424D0001);yes(DataLimits.jobId(65535)==0x424DFFFF);
  rejects(()->DataLimits.jobId(0));rejects(()->DataLimits.jobId(65536));
  byte[] fixture="abc".getBytes(java.nio.charset.StandardCharsets.UTF_8);
  ByteArrayOutputStream out=new ByteArrayOutputStream();DataLimits.Token copy=new DataLimits.Token();
  yes(DataLimits.copyBounded(new ByteArrayInputStream(fixture),out,3,3,5,()->0,copy)==3);
  yes(java.util.Arrays.equals(fixture,out.toByteArray())&&copy.bytes()==3);
  try{DataLimits.copyBounded(new ByteArrayInputStream(fixture),new ByteArrayOutputStream(),2,-1,5,()->0,new DataLimits.Token());throw new AssertionError();}catch(IllegalArgumentException expected){count++;}
  try{DataLimits.copyBounded(new ByteArrayInputStream(fixture),new ByteArrayOutputStream(),5,4,5,()->0,new DataLimits.Token());throw new AssertionError();}catch(IOException expected){count++;}
  try{DataLimits.copyBounded(new ByteArrayInputStream(fixture),new ByteArrayOutputStream(),5,3,5,()->5,new DataLimits.Token());throw new AssertionError();}catch(SocketTimeoutException expected){count++;}
  DataLimits.Token cancelledCopy=new DataLimits.Token();cancelledCopy.cancel();
  try{DataLimits.copyBounded(new ByteArrayInputStream(fixture),new ByteArrayOutputStream(),5,3,5,()->0,cancelledCopy);throw new AssertionError();}catch(InterruptedIOException expected){count++;}
  ExecutorService ex=Executors.newFixedThreadPool(2);
  try{
   for(int i=0;i<500;i++){
    DataLimits.Token t=new DataLimits.Token();
    Future<Boolean> c=ex.submit(t::cancel),m=ex.submit(t::commit);
    boolean first=c.get(), second=m.get();yes(first!=second);yes(t.finish()==first);
   }
  }finally{ex.shutdown();}
  System.out.println(count+" checks passed (host; validation, bounds and 500 cancellation/commit races)");
 }
}
