package dev.blood.android.data;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.*;
import java.io.*;
/** Bounded protocol helpers; no requests are initiated by these functions. */
public final class DataExtendedPolicy {
  public static final int MAX=96*1024;
  public static final int MAX_DOWNLOAD=8*1024*1024;
  private DataExtendedPolicy(){}
  public static URI url(String value, String scheme){
    if(value==null||value.length()>2048||value.indexOf('\r')>=0||value.indexOf('\n')>=0)throw new IllegalArgumentException("URL");
    URI u=URI.create(value);
    if(!scheme.equalsIgnoreCase(u.getScheme())||u.getHost()==null||u.getUserInfo()!=null||u.getFragment()!=null||u.getPort()==0||u.getPort()>65535)throw new IllegalArgumentException("URL");
    return u;
  }
  public static boolean sameOrigin(URI a,URI b){
    return a.getScheme().equalsIgnoreCase(b.getScheme())&&a.getHost().equalsIgnoreCase(b.getHost())&&port(a)==port(b);
  }
  public static int port(URI u){return u.getPort()==-1?443:u.getPort();}
  public static boolean retryable(int code){return code==408||code==429||code==502||code==503||code==504;}
  public static long retryDelay(int attempt,long serverSeconds){
    if(attempt<1||attempt>2||serverSeconds<0||serverSeconds>3) throw new IllegalArgumentException("retry budget");
    return Math.max(250L<<(attempt-1),serverSeconds*1000);
  }
  public static boolean strongEtag(String tag){return tag!=null&&tag.length()>=2&&tag.length()<=200&&tag.startsWith("\"")&&tag.endsWith("\"")&&tag.substring(1,tag.length()-1).chars().allMatch(c->c>=0x21&&c<=0x7e&&c!=34);}
  public static int rangeLength(String range,int expected,int cap){
    if(range==null||expected<0||cap>MAX_DOWNLOAD)throw new IllegalArgumentException("range");
    java.util.regex.Matcher m=java.util.regex.Pattern.compile("bytes ([0-9]+)-([0-9]+)/([0-9]+)").matcher(range);
    if(!m.matches())throw new IllegalArgumentException("range");
    long start=Long.parseLong(m.group(1)),end=Long.parseLong(m.group(2)),total=Long.parseLong(m.group(3));
    if(start!=expected||end<start||end>=total||total>cap||end!=total-1)throw new IllegalArgumentException("range");
    return (int)(end-start+1);
  }
  public static String wsAccept(String nonce)throws Exception{
    return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest((nonce+"258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII)));
  }
  public static byte[] clientFrame(int opcode,byte[] data,byte[] mask)throws IOException{
    if((opcode!=1&&opcode!=2&&opcode!=8&&opcode!=10)||data.length>MAX||mask.length!=4||(opcode>=8&&data.length>125))throw new IOException("frame");
    ByteArrayOutputStream out=new ByteArrayOutputStream();out.write(0x80|opcode);
    int n=data.length;if(n<126)out.write(0x80|n);else if(n<=65535){out.write(0x80|126);out.write(n>>8);out.write(n);}else{out.write(0x80|127);for(int i=7;i>=0;i--)out.write((int)(((long)n)>>(8*i)));}
    out.write(mask);for(int i=0;i<n;i++)out.write(data[i]^mask[i%4]);return out.toByteArray();
  }
  public static final class Frame {public final int opcode;public final byte[] body;Frame(int o,byte[] b){opcode=o;body=b;}}
  public static Frame readFrame(DataInputStream in)throws IOException{
    int a=in.readUnsignedByte(),b=in.readUnsignedByte(),op=a&15;
    if((a&0xf0)!=0x80||(b&0x80)!=0||!(op==1||op==2||op==8||op==9||op==10))throw new IOException("unsupported websocket frame");
    long len=b&127;
    if(len==126){len=in.readUnsignedShort();if(len<126)throw new IOException("noncanonical");}
    else if(len==127){len=in.readLong();if(len<65536)throw new IOException("noncanonical");}
    if(len<0||len>MAX||(op>=8&&len>125))throw new IOException("frame limit");
    byte[] body=new byte[(int)len];in.readFully(body);return new Frame(op,body);
  }
  public static String digest(byte[] body)throws Exception {return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(body));}
  /** A one-use grant bound to the exact URL and content hash. Creation is only for UI-confirmed consent. */
  public static final class Consent {
    private final String url,hash; private final long expires;private boolean used;
    public Consent(String url,byte[] body,long now)throws Exception{this.url=DataExtendedPolicy.url(url,"https").toASCIIString();hash=digest(body);expires=now+30000;}
    public synchronized boolean consume(String url,byte[] body,long now)throws Exception{
      if(used||now>=expires||!this.url.equals(DataExtendedPolicy.url(url,"https").toASCIIString())||!hash.equals(digest(body)))return false;
      used=true;return true;
    }
  }
}
