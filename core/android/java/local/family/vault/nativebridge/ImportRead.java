package local.family.vault.nativebridge;
import android.content.ContentResolver;
import android.content.res.AssetFileDescriptor;
import android.net.Uri;
import android.os.CancellationSignal;
import java.io.*;

final class ImportRead {
    final CancellationSignal signal=new CancellationSignal();
    private volatile AssetFileDescriptor afd;
    private volatile InputStream input;
    final CommitToken token;
    ImportRead(CommitToken token){this.token=token;}
    byte[] read(ContentResolver resolver,Uri uri) throws IOException {
        if(token.cancelled.get())throw new InterruptedIOException();
        byte[] bytes=null;
        try(AssetFileDescriptor opened=resolver.openAssetFileDescriptor(uri,"r",signal)) {
            if(opened==null)throw new IOException("No provider stream");
            afd=opened;
            if(token.cancelled.get())throw new InterruptedIOException();
            try(InputStream stream=opened.createInputStream()){
                input=stream;
                bytes=Bounded.read(stream,opened.getLength(),token.cancelled);
                opened.getParcelFileDescriptor().checkError();
            } finally {input=null;}
        }catch(IOException|RuntimeException e){if(bytes!=null)java.util.Arrays.fill(bytes,(byte)0);throw e;}finally {afd=null;}
        return bytes;
    }
    void cancel(){
        // Android's provider cancellation can do IPC; never block the UI on a sender.
        Thread t=new Thread(()->{try{signal.cancel();}catch(RuntimeException ignored){}}, "vault-provider-cancel");
        t.setDaemon(true);t.start();
        Thread close=new Thread(()->{
            AssetFileDescriptor a=afd;InputStream s=input;
            // Closing the descriptor is preferable to waiting for a stalled provider.
            try{if(a!=null)a.close();else if(s!=null)s.close();}catch(IOException|RuntimeException ignored){}
        },"vault-provider-close");
        close.setDaemon(true);close.start();
    }
}
