package dev.blood.android.data;
import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.KeyStore;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
/** Small app-private encrypted record store. Key is non-exportable OS-managed AES-GCM.
 * No biometric authorization or recovery/export; record <=96 KiB, no cleartext disk.
 * Each instance represents one UUID record scope. Caller must own and authorize the scope.
 */
public final class ExtendedRecords {
  private final Context app;private final String name;private final Path path;
  public ExtendedRecords(Context context,String id)throws IOException{
    if(id==null||!id.matches("[A-Fa-f0-9-]{36}"))throw new IllegalArgumentException("opaque record ID");
    app=context.getApplicationContext();name="blood-sdk-record-"+id;path=app.getNoBackupFilesDir().toPath().resolve(name+".gcm");
  }
  private KeyStore store()throws Exception{KeyStore k=KeyStore.getInstance("AndroidKeyStore");k.load(null);return k;}
  private SecretKey get(KeyStore k,String alias)throws Exception{java.security.Key key=k.getKey(alias,null);if(!(key instanceof SecretKey))throw new SecurityException("record key missing/revoked");return (SecretKey)key;}
  private SecretKey create(KeyStore k,String alias)throws Exception{
    if(k.containsAlias(alias))throw new SecurityException("key already exists");
    KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
    g.init(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setRandomizedEncryptionRequired(true).build());
    return g.generateKey();
  }
  private byte[] enc(SecretKey key,byte[] value,int version)throws Exception{
    if(value==null||value.length>DataExtendedPolicy.MAX)throw new IllegalArgumentException("record bound");
    Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key);
    c.updateAAD((name+":"+version).getBytes(StandardCharsets.UTF_8));byte[] iv=c.getIV();if(iv.length!=12)throw new SecurityException("invalid nonce");
    byte[] encrypted=c.doFinal(value);ByteArrayOutputStream b=new ByteArrayOutputStream();try(DataOutputStream d=new DataOutputStream(b)){d.writeInt(version);d.write(iv);d.write(encrypted);}return b.toByteArray();
  }
  private byte[] dec(SecretKey key,byte[] data,int version)throws Exception{
    if(data.length<32||data.length>DataExtendedPolicy.MAX+32)throw new SecurityException("record length");
    Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,data,4,12));
    c.updateAAD((name+":"+version).getBytes(StandardCharsets.UTF_8));return c.doFinal(data,16,data.length-16);
  }
  private int version(byte[] data){if(data.length<32)throw new SecurityException("record format");int n=java.nio.ByteBuffer.wrap(data).getInt();if(n<1||n>32)throw new SecurityException("record version");return n;}
  private byte[] readEnvelope()throws Exception{long n=Files.size(path);if(n<32||n>DataExtendedPolicy.MAX+32)throw new IOException("record length");try(InputStream in=Files.newInputStream(path)){byte[] b=new byte[(int)n];DataInputStream d=new DataInputStream(in);d.readFully(b);if(d.read()!=-1)throw new IOException("concurrent growth");return b;}}
  private String alias(int version){return name+"-v"+version;}
  private void write(byte[] bytes)throws Exception{
    Path tmp=Files.createTempFile(path.getParent(),name,".tmp");
    try{try(FileOutputStream f=new FileOutputStream(tmp.toFile())){f.write(bytes);f.getFD().sync();}Files.move(tmp,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
    finally{Files.deleteIfExists(tmp);}
  }
  public synchronized void create(byte[] bytes)throws Exception{
    if(Files.exists(path))throw new SecurityException("record exists");
    KeyStore k=store();String alias=alias(1);SecretKey key=create(k,alias);
    try{write(enc(key,bytes,1));}catch(Exception e){k.deleteEntry(alias);throw e;}
  }
  public synchronized byte[] read()throws Exception{byte[] b=readEnvelope();int v=version(b);return dec(get(store(),alias(v)),b,v);}
  public synchronized void rotate()throws Exception{
    byte[] b=readEnvelope();int old=version(b);if(old>=32)throw new IllegalStateException("rotation limit");
    KeyStore ks=store();byte[] plain=dec(get(ks,alias(old)),b,old);String next=alias(old+1);
    try{SecretKey replacement=create(ks,next);try{write(enc(replacement,plain,old+1));}catch(Exception e){ks.deleteEntry(next);throw e;}ks.deleteEntry(alias(old));}
    finally{Arrays.fill(plain,(byte)0);}
  }
  /** Revocation removes all scoped nonexportable aliases; ciphertext cannot be restored after revoke. */
  public synchronized void revoke()throws Exception{
    KeyStore ks=store();for(int i=1;i<=32;i++)if(ks.containsAlias(alias(i)))ks.deleteEntry(alias(i));
    Files.deleteIfExists(path);
  }
  public synchronized boolean diagnosticTamperReject()throws Exception{
    byte[] b=readEnvelope();int v=version(b);b[b.length-1]^=1;
    try{dec(get(store(),alias(v)),b,v);return false;}catch(AEADBadTagException e){return true;}
  }
}
