package dev.blood.android.data;
import android.app.job.JobInfo;
import android.content.*;
import android.net.Uri;
import android.os.*;
import java.io.*;
/** Platform building blocks. No exported component or provider is created by default. */
public final class ExtendedPlatform {
  private ExtendedPlatform(){}
  public static final class ScopedBinder extends Binder{
    public static final String DESCRIPTOR="dev.blood.android.data.scoped_ipc_v1";
    private final int permittedUid;
    public ScopedBinder(){permittedUid=android.os.Process.myUid();attachInterface(null,DESCRIPTOR);}
    @Override protected boolean onTransact(int code,Parcel data,Parcel reply,int flags)throws RemoteException{
      if(code==INTERFACE_TRANSACTION){reply.writeString(DESCRIPTOR);return true;}
      if(code!=FIRST_CALL_TRANSACTION||reply==null)return super.onTransact(code,data,reply,flags);
      if(Binder.getCallingUid()!=permittedUid)throw new SecurityException("caller not authorized");
      data.enforceInterface(DESCRIPTOR);String value=data.readString();if(value==null||value.length()>128||data.dataAvail()!=0)throw new SecurityException("invalid IPC payload");
      reply.writeNoException();reply.writeString(value);return true;
    }
    public String echo(String fixture)throws RemoteException{
      Parcel data=Parcel.obtain(),reply=Parcel.obtain();
      try{data.writeInterfaceToken(DESCRIPTOR);data.writeString(fixture);if(!transact(FIRST_CALL_TRANSACTION,data,reply,0))throw new RemoteException("unhandled");reply.readException();return reply.readString();}
      finally{data.recycle();reply.recycle();}
    }
  }
  /** Developer must use an explicitly approved, nonexported JobService. No periodic or persisted jobs. */
  public static JobInfo constrainedJob(int id, ComponentName ownService,boolean unmetered,boolean charging,long delay){
    if(id<1||delay<1000||delay>86400000)throw new IllegalArgumentException("job limits");
    return new JobInfo.Builder(id,ownService).setMinimumLatency(delay).setRequiredNetworkType(unmetered?JobInfo.NETWORK_TYPE_UNMETERED:JobInfo.NETWORK_TYPE_NONE).setRequiresCharging(charging).setRequiresBatteryNotLow(true).setRequiresStorageNotLow(true).setPersisted(false).build();
  }
  /** Invoke picker only from explicit action; any cloud document provider remains staff/system controlled. */
  public static Intent providerOpen(String mime){if(!"application/octet-stream".equals(mime)&&!"application/pdf".equals(mime)&&!"text/plain".equals(mime))throw new IllegalArgumentException("mime");return new Intent(Intent.ACTION_OPEN_DOCUMENT).setType(mime).addCategory(Intent.CATEGORY_OPENABLE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);}
  public static Intent providerCreate(String mime,String name){Intent base=providerOpen(mime);if(name==null||!name.matches("[A-Za-z0-9_.-]{1,64}")||name.equals(".")||name.equals(".."))throw new IllegalArgumentException("name");return base.setAction(Intent.ACTION_CREATE_DOCUMENT).setFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION).putExtra(Intent.EXTRA_TITLE,name);}
  public static byte[] providerRead(Context c,Uri uri,int max)throws IOException{
    if(max<1||max>DataExtendedPolicy.MAX||uri==null||!"content".equals(uri.getScheme())||c.checkUriPermission(uri,android.os.Process.myPid(),android.os.Process.myUid(),Intent.FLAG_GRANT_READ_URI_PERMISSION)!=android.content.pm.PackageManager.PERMISSION_GRANTED)throw new SecurityException("scoped provider read required");
    try(InputStream in=c.getContentResolver().openInputStream(uri);ByteArrayOutputStream out=new ByteArrayOutputStream()){
      if(in==null)throw new IOException("provider unavailable");byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){if(n>max-out.size())throw new IOException("provider bound");out.write(b,0,n);}return out.toByteArray();
    }
  }
  /** Only call with freshly created URI, confirmed write and user-supplied bytes. Provider may leave partial write. */
  public static void providerWriteNew(Context c,Uri uri,byte[] data)throws IOException{
    if(data==null||data.length>DataExtendedPolicy.MAX||uri==null||!"content".equals(uri.getScheme())||c.checkUriPermission(uri,android.os.Process.myPid(),android.os.Process.myUid(),Intent.FLAG_GRANT_WRITE_URI_PERMISSION)!=android.content.pm.PackageManager.PERMISSION_GRANTED)throw new SecurityException("scoped new-document write required");
    try(OutputStream out=c.getContentResolver().openOutputStream(uri,"w")){if(out==null)throw new IOException("provider unavailable");out.write(data);}
  }
}
