package local.blood.sdk.diagnostic;
import android.app.Activity;
import android.os.*;
import dev.blood.android.integration.IntegratedActivity;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
public final class DataReliabilityLane {
 private final Activity activity;private final IntegratedActivity host;private final Handler main=new Handler(Looper.getMainLooper());
 private LaneResult result;private int seq;private final String stem="diagpage-"+SystemClock.elapsedRealtime();
 private interface Reply {void accept(JSONObject r);}
 public DataReliabilityLane(Activity a){activity=a;host=(IntegratedActivity)a;}
 private static JSONObject j(Object... values){JSONObject o=new JSONObject();try{for(int i=0;i<values.length;i+=2)o.put((String)values[i],values[i+1]);}catch(JSONException e){throw new IllegalStateException(e);}return o;}
 private static boolean ok(JSONObject r){return r!=null&&"ok".equals(r.optString("status"));}
 private static boolean invalid(JSONObject r){return r!=null&&"invalid".equals(r.optString("status"));}
 private static JSONObject data(JSONObject r){JSONObject d=r==null?null:r.optJSONObject("data");return d==null?new JSONObject():d;}
 private long start;
 private void call(int op,JSONObject q,Reply recv){String id=stem+"-"+(++seq);try{q.put("requestId",id);host.request(op,q.toString().getBytes(StandardCharsets.UTF_8));}catch(Exception e){recv.accept(null);return;}
  long end=SystemClock.elapsedRealtime()+3500;main.postDelayed(new Runnable(){public void run(){
   byte[] b=host.poll();if(b!=null){try{JSONObject r=new JSONObject(new String(b,StandardCharsets.UTF_8));if(id.equals(r.optString("requestId"))){recv.accept(r);return;}}catch(JSONException e){recv.accept(null);return;}finally{Arrays.fill(b,(byte)0);}}
   if(SystemClock.elapsedRealtime()>end){recv.accept(null);return;}main.postDelayed(this,35);
  }},30);
 }
 public void run(LaneResult r){result=r;for(int id=78;id<=83;id++)r.row(id,"SKIP",id==78?"Offline state and safe failure require controlled network toggle":id==79?"Controlled invalid TLS fixture required":id==80?"Controlled redirect fixture required":id==81?"Bounded body rejection requires explicit network fixture":id==82?"Slow controlled download plus cancellation needed":"Controlled slow transfer progress fixture needed",0);r.row(85,"SKIP","Host quota tests passed; physical quota saturation not run to avoid changing app data",0);r.row(87,"SKIP","Scheduled notification requires explicit background consent and delayed observation",0);cache();}
 private void cache(){start=SystemClock.elapsedRealtime();String name=UUID.randomUUID().toString();File dir=new File(activity.getCacheDir(),"blood_sdk_downloads"),file=new File(dir,name);
  try{if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException();try(FileOutputStream f=new FileOutputStream(file)){f.write(new byte[]{1,2,3});}}catch(IOException e){result.row(84,"FAIL","Could not create app-private synthetic cache fixture",0);db();return;}
  call(219,j("handle",name,"offset",4,"maxBytes",1),a->call(219,j("handle",name,"offset",0,"maxBytes",8193),b->call(220,j("handle",name),c->{boolean passed=invalid(a)&&invalid(b)&&ok(c)&&!file.exists();if(file.exists())file.delete();result.row(84,passed?"PASS":"FAIL",passed?"Actual SDK rejects past-EOF and oversized chunk; dummy cache removed":"Unexpected cache boundary result; only synthetic fixture cleaned",SystemClock.elapsedRealtime()-start);db();})));
 }
 private void db(){start=SystemClock.elapsedRealtime();String a=stem+"-a",b=stem+"-b",c=stem+"-c";
  JSONArray rows=new JSONArray().put(j("key",a,"value","dummy")).put(j("key",b,"value","dummy")).put(j("key",c,"value","dummy"));
  call(207,j("rows",rows),i->call(206,j("after",stem,"limit",2),first->call(206,j("after",b,"limit",1),second->{
    JSONArray one=data(first).optJSONArray("keys"),two=data(second).optJSONArray("keys");boolean valid=ok(i)&&ok(first)&&ok(second)&&one!=null&&two!=null&&one.length()==2&&a.equals(one.optString(0))&&b.equals(one.optString(1))&&data(first).optBoolean("hasMore")&&two.length()==1&&c.equals(two.optString(0));
    call(205,j("key",a),x->call(205,j("key",b),y->call(205,j("key",c),z->{boolean passed=valid&&ok(x)&&ok(y)&&ok(z);result.row(86,passed?"PASS":"FAIL",passed?"Actual SDK first+next page exact dummy keys; all three removed":"Unexpected pagination/cleanup result",SystemClock.elapsedRealtime()-start);result.done();})));
  })));
 }
}
