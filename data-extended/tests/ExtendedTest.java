package dev.blood.android.data;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
public final class ExtendedTest {
 private static int checks;
 static void yes(boolean b){checks++;if(!b)throw new AssertionError("check "+checks);}
 interface Action{void run()throws Exception;}
 static void reject(Action a)throws Exception{checks++;try{a.run();}catch(Exception e){return;}throw new AssertionError("accepted invalid");}
 public static void main(String[] args)throws Exception{
   yes(DataExtendedPolicy.wsAccept("dGhlIHNhbXBsZSBub25jZQ==").equals("s3pPLMBiTxaQ9kYGzzhZRbK+xOo="));
   byte[] payload="Hello".getBytes(StandardCharsets.US_ASCII),mask={0x37,(byte)0xfa,0x21,0x3d};
   yes(Arrays.equals(DataExtendedPolicy.clientFrame(1,payload,mask),new byte[]{(byte)0x81,(byte)0x85,0x37,(byte)0xfa,0x21,0x3d,0x7f,(byte)0x9f,0x4d,0x51,0x58}));
   DataExtendedPolicy.Frame f=DataExtendedPolicy.readFrame(new DataInputStream(new ByteArrayInputStream(new byte[]{(byte)0x82,3,1,2,3})));yes(f.opcode==2&&Arrays.equals(f.body,new byte[]{1,2,3}));
   reject(()->DataExtendedPolicy.readFrame(new DataInputStream(new ByteArrayInputStream(new byte[]{(byte)0x82,(byte)0x80}))));
   reject(()->DataExtendedPolicy.readFrame(new DataInputStream(new ByteArrayInputStream(new byte[]{0x02,0}))));
   reject(()->DataExtendedPolicy.readFrame(new DataInputStream(new ByteArrayInputStream(new byte[]{(byte)0x82,126,0,5}))));
   reject(()->DataExtendedPolicy.readFrame(new DataInputStream(new ByteArrayInputStream(new byte[]{(byte)0x82,4,1,2}))));
   for(int n:new int[]{0,1,125,126,1024,65535,65536,DataExtendedPolicy.MAX}){byte[] p=new byte[n];Arrays.fill(p,(byte)42);byte[] x=DataExtendedPolicy.clientFrame(2,p,mask);int offset=n<126?6:n<65536?8:14;yes(x.length==n+offset);for(int i=0;i<n;i++)if(x[offset+i]!=(byte)(p[i]^mask[i%4]))throw new AssertionError();}
   reject(()->DataExtendedPolicy.clientFrame(2,new byte[DataExtendedPolicy.MAX+1],mask));
   for(int code=100;code<600;code++)yes(DataExtendedPolicy.retryable(code)==(code==408||code==429||code==502||code==503||code==504));
   yes(DataExtendedPolicy.retryDelay(1,0)==250&&DataExtendedPolicy.retryDelay(2,0)==500&&DataExtendedPolicy.retryDelay(1,3)==3000);
   reject(()->DataExtendedPolicy.retryDelay(3,0));reject(()->DataExtendedPolicy.retryDelay(1,4));
   String origin="https://example.test";try(DataExtended.Credential c=new DataExtended.Credential(origin,"synthetic-token".toCharArray())){
     yes(c.header(DataExtendedPolicy.url(origin+"/a","https")).equals("Bearer synthetic-token"));
     reject(()->c.header(DataExtendedPolicy.url("https://other.test","https")));
     reject(()->c.header(DataExtendedPolicy.url("https://example.test:444","https")));
     c.close();reject(()->c.header(DataExtendedPolicy.url(origin,"https")));
   }
   reject(()->new DataExtended.Credential(origin,"x\r\n".toCharArray()));
   reject(()->DataExtendedPolicy.url("http://example.test","https"));reject(()->DataExtendedPolicy.url("https://user@example.test","https"));
   yes(DataExtendedPolicy.strongEtag("\"a\"")&&!DataExtendedPolicy.strongEtag("W/\"a\"")&&!DataExtendedPolicy.strongEtag("\"a\r\""));
   yes(DataExtendedPolicy.rangeLength("bytes 4-7/8",4,8)==4);
   for(String s:new String[]{"bytes 0-7/8","bytes 4-6/8","bytes 4-8/8","bytes 4-8/*","bytes 4-7/99","bytes 4-3/8","bytes 999999999999999999999-9/9"})reject(()->DataExtendedPolicy.rangeLength(s,4,8));
   byte[] b={1,2,3},wrong={1,2,4};String u=origin+"/upload";DataExtendedPolicy.Consent c=new DataExtendedPolicy.Consent(u,b,0);
   yes(!c.consume(origin+"/wrong",b,1));yes(!c.consume(u,wrong,1));yes(c.consume(u,b,1));yes(!c.consume(u,b,2));
   yes(!new DataExtendedPolicy.Consent(u,b,0).consume(u,b,30000));
   reject(()->DataExtended.upload(u,1000,b,null,0)); // denied before opening connection
   reject(()->DataExtended.resume(u,1000,b,"weak","none")); // denied before opening connection
   System.out.println(checks+" host protocol/auth/consent assertions PASS; no outbound connection");
 }
}
