package dev.blood.android.data;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.SecureRandom;
import java.util.*;
import javax.net.ssl.*;
/** Blocking, bounded explicit operations: run off the UI thread. No cookies, redirects or trust overrides. */
public final class DataExtended {
  private static final SecureRandom RANDOM=new SecureRandom();
  private DataExtended(){}
  public static final class Response{public final int status;public final byte[] body;Response(int s,byte[] b){status=s;body=b;}}
  private static HttpsURLConnection open(String url,int ms)throws Exception{
    URI u=DataExtendedPolicy.url(url,"https");
    if(ms<1||ms>30000||CookieHandler.getDefault()!=null)throw new IOException("invalid request state");
    HttpsURLConnection c=(HttpsURLConnection)u.toURL().openConnection();c.setConnectTimeout(ms);c.setReadTimeout(ms);
    c.setInstanceFollowRedirects(false);c.setUseCaches(false);c.setRequestProperty("Accept-Encoding","identity");return c;
  }
  private static byte[] read(InputStream in,int max,long deadline)throws IOException{
    if(in==null)return new byte[0];try(InputStream input=in;ByteArrayOutputStream out=new ByteArrayOutputStream()){
      byte[] b=new byte[4096];int n;while((n=input.read(b))!=-1){if(System.nanoTime()>=deadline||n>max-out.size())throw new IOException("response limit/deadline");out.write(b,0,n);}return out.toByteArray();
    }
  }
  /** Exact-origin scoped session credential, not an OAuth login/token issuer. */
  public static final class Credential implements AutoCloseable{
    private final URI origin; private char[] token;
    public Credential(String origin,char[] bearer){this.origin=DataExtendedPolicy.url(origin,"https");if(bearer==null||bearer.length==0||bearer.length>1024)throw new IllegalArgumentException("credential");for(char c:bearer)if(!(Character.isLetterOrDigit(c)||"-._~+/=".indexOf(c)>=0)||c>127)throw new IllegalArgumentException("credential");token=bearer.clone();}
    synchronized String header(URI target){if(token==null||!DataExtendedPolicy.sameOrigin(origin,target))throw new SecurityException("origin not authorized");return "Bearer "+new String(token);}
    public synchronized void close(){if(token!=null)Arrays.fill(token,'\0');token=null;}
  }
  public static Response get(String url,int timeout,int retries,Credential credential)throws Exception{
    if(retries<0||retries>2||timeout<1000||timeout>30000)throw new IllegalArgumentException("retry or timeout budget");
    long deadline=System.nanoTime()+timeout*1000000L;
    for(int attempt=0; ;attempt++){
      int remaining=(int)Math.min(timeout,(deadline-System.nanoTime())/1000000L);if(remaining<1)throw new IOException("timeout");
      HttpsURLConnection c=open(url,remaining);try{
        if(credential!=null)c.setRequestProperty("Authorization",credential.header(DataExtendedPolicy.url(url,"https")));
        int status=c.getResponseCode();
        if(attempt<retries&&DataExtendedPolicy.retryable(status)){
          String ra=c.getHeaderField("Retry-After"); long n=0;
          if(ra!=null){try{n=Long.parseLong(ra);}catch(NumberFormatException e){return new Response(status,new byte[0]);}if(n<0||n>3)return new Response(status,new byte[0]);}
          long delay=DataExtendedPolicy.retryDelay(attempt+1,n);c.disconnect();
          if(System.nanoTime()+delay*1000000L>=deadline)throw new IOException("retry deadline");Thread.sleep(delay);continue;
        }
        return new Response(status,read(status>=400?c.getErrorStream():c.getInputStream(),DataExtendedPolicy.MAX,deadline));
      }finally{c.disconnect();}
    }
  }
  /** Resume suffix from a known caller-held partial object and strong ETag; return only an atomically validated whole body. */
  public static byte[] resume(String url,int timeout,byte[] prefix,String strongEtag,String expectedSha256)throws Exception{
    return resumeBounded(url,timeout,prefix,strongEtag,expectedSha256,DataExtendedPolicy.MAX_DOWNLOAD);
  }
  public static byte[] resumeBounded(String url,int timeout,byte[] prefix,String strongEtag,String expectedSha256,int cap)throws Exception{
    if(timeout<1000||timeout>30000||cap<1||cap>DataExtendedPolicy.MAX_DOWNLOAD||prefix==null||prefix.length==0||prefix.length>=cap||!DataExtendedPolicy.strongEtag(strongEtag))throw new IllegalArgumentException("partial/validator");
    long deadline=System.nanoTime()+timeout*1000000L;
    HttpsURLConnection c=open(url,timeout);try{
      c.setRequestProperty("Range","bytes="+prefix.length+"-");c.setRequestProperty("If-Range",strongEtag);
      if(c.getResponseCode()!=206||!strongEtag.equals(c.getHeaderField("ETag")))throw new IOException("server refused safe resume");
      int suffix=DataExtendedPolicy.rangeLength(c.getHeaderField("Content-Range"),prefix.length,cap);
      byte[] tail=read(c.getInputStream(),suffix,deadline);if(tail.length!=suffix)throw new EOFException("truncated");
      byte[] completed=Arrays.copyOf(prefix,prefix.length+suffix);System.arraycopy(tail,0,completed,prefix.length,suffix);if(expectedSha256==null||!DataExtendedPolicy.digest(completed).equals(expectedSha256))throw new IOException("whole object hash mismatch");return completed;
    }finally{c.disconnect();}
  }
  public static Response upload(String url,int timeout,byte[] body,DataExtendedPolicy.Consent consent,long now)throws Exception{
    if(timeout<1000||timeout>30000||body==null||body.length>DataExtendedPolicy.MAX||consent==null||!consent.consume(url,body,now))throw new SecurityException("explicit exact upload consent required");
    HttpsURLConnection c=open(url,timeout);try{
      c.setRequestMethod("POST");c.setDoOutput(true);c.setFixedLengthStreamingMode(body.length);c.setRequestProperty("Content-Type","application/octet-stream");try(OutputStream out=c.getOutputStream()){out.write(body);}
      int code=c.getResponseCode();return new Response(code,read(code>=400?c.getErrorStream():c.getInputStream(),DataExtendedPolicy.MAX,System.nanoTime()+timeout*1000000L));
    }finally{c.disconnect();}
  }
  /** One bounded WSS binary request/reply; no fragmentation, compression, redirects or credentials. */
  public static byte[] websocket(String endpoint,int timeout,byte[] body)throws Exception{
    URI u=DataExtendedPolicy.url(endpoint,"wss");if(timeout<1000||timeout>30000||body==null||body.length>DataExtendedPolicy.MAX)throw new IllegalArgumentException("limits");
    int port=DataExtendedPolicy.port(u);
    try(Socket tcp=new Socket()){
      tcp.connect(new InetSocketAddress(u.getHost(),port),timeout);tcp.setSoTimeout(timeout);
      try(SSLSocket tls=(SSLSocket)((SSLSocketFactory)SSLSocketFactory.getDefault()).createSocket(tcp,u.getHost(),port,true)){
        SSLParameters p=tls.getSSLParameters();p.setEndpointIdentificationAlgorithm("HTTPS");tls.setSSLParameters(p);tls.startHandshake();tls.setSoTimeout(timeout);
        byte[] nonceBytes=new byte[16];RANDOM.nextBytes(nonceBytes);String nonce=Base64.getEncoder().encodeToString(nonceBytes);
        String path=u.getRawPath();if(path==null||path.isEmpty())path="/";if(u.getRawQuery()!=null)path+="?"+u.getRawQuery();
        if(!StandardCharsets.US_ASCII.newEncoder().canEncode(path))throw new IOException("use percent-encoded URL");
        String host=u.getHost()+(port==443?"":":"+port);
        OutputStream out=tls.getOutputStream();DataInputStream in=new DataInputStream(new BufferedInputStream(tls.getInputStream()));
        out.write(("GET "+path+" HTTP/1.1\r\nHost: "+host+"\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: "+nonce+"\r\nSec-WebSocket-Version: 13\r\n\r\n").getBytes(StandardCharsets.US_ASCII));out.flush();
        String status=line(in);if(!status.matches("HTTP/1\\.1 101(?: .*)?"))throw new IOException("upgrade rejected");
        Map<String,String> headers=new HashMap<>();int total=status.length();
        for(;;){String l=line(in);total+=l.length();if(total>8192||headers.size()>48)throw new IOException("header limits");if(l.isEmpty())break;int colon=l.indexOf(':');if(colon<=0)throw new IOException("header malformed");String key=l.substring(0,colon).toLowerCase(Locale.ROOT);if(headers.put(key,l.substring(colon+1).trim())!=null)throw new IOException("duplicate header");}
        if(!"websocket".equalsIgnoreCase(headers.get("upgrade"))||!Arrays.stream(headers.getOrDefault("connection","").split(",")).anyMatch(s->s.trim().equalsIgnoreCase("upgrade"))||!DataExtendedPolicy.wsAccept(nonce).equals(headers.get("sec-websocket-accept"))||headers.containsKey("sec-websocket-extensions")||headers.containsKey("sec-websocket-protocol"))throw new IOException("bad upgrade");
        send(out,2,body);
        for(int i=0;i<8;i++){DataExtendedPolicy.Frame f=DataExtendedPolicy.readFrame(in);if(f.opcode==9){send(out,10,f.body);continue;}if(f.opcode==10)continue;if(f.opcode!=2)throw new IOException("binary reply required");send(out,8,new byte[]{3,(byte)232});return f.body;}
        throw new IOException("frame budget");
      }
    }
  }
  private static String line(DataInputStream in)throws IOException{ByteArrayOutputStream b=new ByteArrayOutputStream();for(int i=0;i<2048;i++){int c=in.readUnsignedByte();if(c==13){if(in.readUnsignedByte()!=10)throw new IOException("CRLF");return b.toString("US-ASCII");}if(c<32||c>126)throw new IOException("header character");b.write(c);}throw new IOException("header length");}
  private static void send(OutputStream out,int opcode,byte[] payload)throws IOException{byte[] mask=new byte[4];RANDOM.nextBytes(mask);out.write(DataExtendedPolicy.clientFrame(opcode,payload,mask));out.flush();}
}
