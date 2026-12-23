package local.family.vault.nativebridge;
import android.app.NativeActivity;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;

/** Optional reusable NativeActivity host. Composition via CoreServices also supported. */
public class CoreActivity extends NativeActivity {
    private CoreServices core;
    @Override public void onCreate(Bundle state){super.onCreate(state);core=new CoreServices(this);}
    public void request(int op,byte[] payload){CoreServices c=core;if(c!=null)c.request(op,payload);}
    public byte[] poll(){CoreServices c=core;return c==null?null:c.poll();}
    @Override public void onResume(){super.onResume();if(core!=null)core.onResume();}
    @Override public void onPause(){if(core!=null)core.onPause();super.onPause();}
    @Override public void onStop(){if(core!=null)core.onStop();super.onStop();}
    @Override public void onDestroy(){if(core!=null)core.onDestroy();core=null;super.onDestroy();}
    @Override public void onConfigurationChanged(Configuration c){super.onConfigurationChanged(c);if(core!=null)core.onConfigurationChanged(c);}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(core!=null)core.onActivityResult(request,result,data);}
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] grants){super.onRequestPermissionsResult(request,permissions,grants);if(core!=null)core.onRequestPermissionsResult(request,permissions,grants);}
}
