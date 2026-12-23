package local.family.vault.nativebridge;
import android.app.Activity;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.os.CancellationSignal;
import java.io.*;
import java.util.*;

/** User-scoped SAF URI selection. No URI or raw provider document ID crosses JNI. */
final class CoreSaf {
    static final class Resource {
        final Uri uri,anchor;final boolean folder,writable,created;
        final String name,mime;final long size;
        Resource(Uri u,Uri a,boolean f,boolean w,boolean c,String n,String m,long s){uri=u;anchor=a;folder=f;writable=w;created=c;name=n;mime=m;size=s;}
    }
    static Intent open(String mime,boolean multiple){
        return new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime)
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE,multiple).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }
    static Intent create(String mime,String name){
        return new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime)
            .putExtra(Intent.EXTRA_TITLE,name).addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }
    static Intent folder(boolean writable){
        return new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|(writable?Intent.FLAG_GRANT_WRITE_URI_PERMISSION:0));
    }
    private static boolean contentUri(Uri u){return u!=null&&"content".equals(u.getScheme())&&u.getAuthority()!=null&&!u.getAuthority().contains("@");}
    static boolean grant(Activity a,Uri u,int mode){return contentUri(u)&&a.checkUriPermission(u,android.os.Process.myPid(),android.os.Process.myUid(),mode)==android.content.pm.PackageManager.PERMISSION_GRANTED;}
    static List<Uri> parseSelection(Activity a,Intent data,boolean multiple,int required)throws IOException{
        if(data==null||(data.getFlags()&required)!=required)throw new IOException("Missing provider grant");
        LinkedHashSet<Uri> unique=new LinkedHashSet<>();
        if(data.getData()!=null)unique.add(data.getData());
        ClipData clip=data.getClipData();
        if(clip!=null){
            if(clip.getItemCount()>CoreContract.MAX_SELECTION)throw new IOException("Selection limit");
            for(int i=0;i<clip.getItemCount();i++){Uri u=clip.getItemAt(i).getUri();if(u==null)throw new IOException("Invalid selection");unique.add(u);}
        }
        if(unique.isEmpty()||unique.size()>CoreContract.MAX_SELECTION||(!multiple&&unique.size()!=1))throw new IOException("Invalid selection");
        for(Uri uri:unique)if(!grant(a,uri,required))throw new IOException("Provider grant denied");
        return new ArrayList<>(unique);
    }
    static Resource inspect(Activity a,Uri uri,boolean folder,boolean writable,boolean created,CancellationSignal signal)throws IOException{
        Uri anchor=uri;Uri target=folder?DocumentsContract.buildDocumentUriUsingTree(uri,DocumentsContract.getTreeDocumentId(uri)):uri;
        if(folder&&!DocumentsContract.isTreeUri(uri))throw new IOException("Invalid folder grant");
        String name="Document",mime=folder?DocumentsContract.Document.MIME_TYPE_DIR:"";long size=0;
        try(Cursor cursor=a.getContentResolver().query(target,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null,signal)){
            if(cursor!=null&&cursor.moveToFirst()){
                if(!cursor.isNull(0))name=label(cursor.getString(0),128,"Document");
                if(!cursor.isNull(1))size=Math.max(0,cursor.getLong(1));
            }
        }catch(IllegalArgumentException unsupported){/* provider metadata optional */}
        if(!folder){String declared=a.getContentResolver().getType(target);if(declared!=null&&CoreContract.validMime(declared))mime=declared;}
        return new Resource(target,anchor,folder,writable,created,name,mime,size);
    }
    static List<Resource> list(Activity a,Resource parent,CancellationSignal signal,int limit)throws IOException{
        if(!parent.folder||!grant(a,parent.anchor,Intent.FLAG_GRANT_READ_URI_PERMISSION))throw new IOException("Folder grant invalid");
        Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(parent.anchor,DocumentsContract.getDocumentId(parent.uri));
        ArrayList<Resource> result=new ArrayList<>();
        String[] projection={DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,DocumentsContract.Document.COLUMN_SIZE,DocumentsContract.Document.COLUMN_FLAGS};
        try(Cursor cursor=a.getContentResolver().query(children,projection,null,null,null,signal)){
            if(cursor==null)throw new IOException("Folder listing unavailable");
            while(cursor.moveToNext()){
                if(result.size()>=limit)throw new IOException("Folder exceeds result bound; select a smaller folder");
                String id=cursor.getString(0);if(id==null||id.length()>4096)throw new IOException("Invalid provider child");
                Uri u=DocumentsContract.buildDocumentUriUsingTree(parent.anchor,id);
                String mime=cursor.getString(2);if(!CoreContract.validMime(mime))mime="";
                boolean dir=DocumentsContract.Document.MIME_TYPE_DIR.equals(mime);
                boolean canCreate=dir&&parent.writable&&(cursor.getInt(4)&DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE)!=0;
                result.add(new Resource(u,parent.anchor,dir,canCreate,false,label(cursor.getString(1),128,"Document"),mime,cursor.isNull(3)?0:Math.max(0,cursor.getLong(3))));
            }
        }return result;
    }
    static Resource createChild(Activity a,Resource parent,String mime,String name)throws IOException{
        if(!parent.folder||!parent.writable||!grant(a,parent.anchor,Intent.FLAG_GRANT_WRITE_URI_PERMISSION))throw new IOException("Folder write grant invalid");
        Uri u=DocumentsContract.createDocument(a.getContentResolver(),parent.uri,mime,name);
        if(!contentUri(u)||!Objects.equals(u.getAuthority(),parent.anchor.getAuthority()))throw new IOException("Create unavailable");
        return new Resource(u,parent.anchor,false,true,true,name,mime,0);
    }
    private static String label(String value,int max,String fallback){
        if(value==null)return fallback;String s=Bounded.clean(value);
        if(s.length()>max){int end=max;if(Character.isHighSurrogate(s.charAt(end-1)))end--;s=s.substring(0,end);}
        return s.isEmpty()?fallback:s;
    }
}
