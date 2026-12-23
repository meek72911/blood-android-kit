package local.family.vault.nativebridge;
import android.app.Activity;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.CancellationSignal;
import android.provider.OpenableColumns;
import java.io.*;

/** Android's user-selected document provider interface; no storage permission or raw path. */
final class SafDocuments {
    static Intent open(String... mimeTypes){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if(mimeTypes!=null&&mimeTypes.length>0)i.putExtra(Intent.EXTRA_MIME_TYPES,mimeTypes);
        return i;
    }
    static Intent save(String suggestedName,String mime){
        return new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime)
            .putExtra(Intent.EXTRA_TITLE,suggestedName).addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
    }
    static Uri selected(Activity a,int result,Intent data,int grant,String ownAuthority){
        if(result!=Activity.RESULT_OK||data==null)return null;
        Uri u=data.getData();if(u==null||!"content".equals(u.getScheme())||u.getAuthority()==null
            ||u.getAuthority().contains("@")||u.getAuthority().equals(ownAuthority))return null;
        if(a.checkUriPermission(u,android.os.Process.myPid(),android.os.Process.myUid(),grant)!=android.content.pm.PackageManager.PERMISSION_GRANTED)return null;
        return u;
    }
    static String name(ContentResolver resolver,Uri uri,CancellationSignal signal)throws IOException{
        try(Cursor c=resolver.query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null,signal)){
            if(c!=null&&c.moveToFirst()&&!c.isNull(0))return c.getString(0);
        }catch(RuntimeException e){throw new IOException("Document provider unavailable",e);}
        return "Document";
    }
}
