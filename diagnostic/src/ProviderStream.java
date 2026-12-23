package local.family.vault.nativebridge;
import android.content.ContentResolver;
import android.net.Uri;
import android.os.*;
import java.io.*;
import java.util.Arrays;

/** Bounded forward-only stream. Caller owns explicit close; cancellation invalidates stream. */
final class ProviderStream implements AutoCloseable {
    final String owner;final boolean writable;final StreamBudget budget=new StreamBudget(CoreContract.MAX_STREAM_BYTES);
    final ParcelFileDescriptor fd;final InputStream in;final OutputStream out;
    private volatile boolean closed,eof,failed;
    ProviderStream(ContentResolver resolver,String owner,Uri uri,boolean writable,CancellationSignal signal)throws IOException{
        this.owner=owner;this.writable=writable;
        ParcelFileDescriptor opened=resolver.openFileDescriptor(uri,writable?"w":"r",signal);
        if(opened==null)throw new IOException("Provider stream unavailable");
        try{
            if(!writable&&opened.getStatSize()>CoreContract.MAX_STREAM_BYTES)throw new IOException("File exceeds stream limit");
            fd=opened;in=writable?null:new ParcelFileDescriptor.AutoCloseInputStream(fd);
            out=writable?new ParcelFileDescriptor.AutoCloseOutputStream(fd):null;
        }catch(IOException|RuntimeException e){opened.close();throw e;}
    }
    byte[] read(int count)throws IOException{
        if(writable||closed||failed||count<1||count>CoreContract.READ_CHUNK)throw new IOException("Invalid read");
        if(eof)return new byte[0];
        if(budget.remaining()==0){
            if(in.read()!=-1){failed=true;throw new IOException("Input exceeds stream limit");}
            fd.checkError();eof=true;return new byte[0];
        }
        byte[] bytes=new byte[(int)Math.min(count,budget.remaining())];
        try{
            int n=in.read(bytes);
            if(n<0){fd.checkError();eof=true;Arrays.fill(bytes,(byte)0);return new byte[0];}
            if(n==0)throw new IOException("Provider made no progress");
            budget.reserve(n);
            if(n==bytes.length)return bytes;
            byte[] result=Arrays.copyOf(bytes,n);Arrays.fill(bytes,(byte)0);return result;
        }catch(IOException e){failed=true;Arrays.fill(bytes,(byte)0);throw e;}
    }
    void write(byte[] bytes)throws IOException{
        if(!writable||closed||failed||bytes.length==0||bytes.length>CoreContract.WRITE_CHUNK)throw new IOException("Invalid write");
        try{budget.reserve(bytes.length);out.write(bytes);}
        catch(IOException e){failed=true;throw e;}
    }
    boolean eof(){return eof;}
    long total(){return budget.total();}
    void finish()throws IOException{
        if(closed||failed)throw new IOException("Stream failed or closed");
        try{if(out!=null)out.flush();fd.checkError();budget.finish();close();}
        catch(IOException e){failed=true;close();throw e;}
    }
    @Override public void close()throws IOException{
        if(closed)return;closed=true;
        try{if(out!=null)out.close();else if(in!=null)in.close();else fd.close();}
        catch(IOException failure){try{fd.close();}catch(IOException ignored){}throw failure;}
    }
    void abort(){
        failed=true;budget.abort();
        // Close the descriptor itself, not BufferedOutputStream; never flush incomplete data
        // merely because a user canceled. Provider may still have partial bytes.
        try{fd.close();}catch(IOException|RuntimeException ignored){}
    }
}
