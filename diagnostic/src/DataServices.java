package dev.blood.android.data;

import android.app.Activity;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.PersistableBundle;
import android.os.SystemClock;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

/** Standalone adapter. All terminal outcomes use the same bounded envelope.
 * Consumer may run on worker or UI thread: host must enqueue and wake its UI.
 */
public final class DataServices implements AutoCloseable {
    private final Activity activity;
    private final Context context;
    private final SharedPreferences prefs;
    private final LocalStore db;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final ExecutorService network=Executors.newFixedThreadPool(2);
    private final Map<String,DataLimits.Token> active=new HashMap<>();
    private final LinkedHashSet<String> recent=new LinkedHashSet<>();
    private volatile boolean closed=false;
    private final Object cacheLock=new Object();
    public DataServices(Activity activity){
        this.activity=Objects.requireNonNull(activity);context=activity.getApplicationContext();
        prefs=context.getSharedPreferences("blood_sdk_data_v1",Context.MODE_PRIVATE);
        db=new LocalStore(context);
    }
    public synchronized void cancelPending(){
        for(DataLimits.Token t:active.values())t.cancel();
    }
    @Override public synchronized void close(){
        if(closed)return;closed=true;cancelPending();network.shutdown();worker.execute(db::close);worker.shutdown();
    }
    private static String kind(int op){
        switch(op){
            case 200:return "pref_get";case 201:return "pref_put";case 202:return "pref_remove";
            case 203:return "db_get";case 204:return "db_put";case 205:return "db_remove";
            case 206:return "db_keys";case 207:return "db_batch";case 208:return "connectivity";
            case 209:return "https_get";case 210:return "download";case 211:return "progress";
            case 212:return "share";case 213:return "notify";case 214:return "notify_cancel";
            case 215:return "schedule";case 216:return "schedule_cancel";case 217:return "cancel";
            case 218:return "capabilities";case 219:return "download_read";case 220:return "download_remove";default:return "error";
        }
    }
    private static JSONObject data(){
        JSONObject d=new JSONObject();
        put(d,"found",false);put(d,"value","");put(d,"keys",new JSONArray());
        put(d,"connected",false);put(d,"validated",false);put(d,"metered",false);
        put(d,"httpCode",0);put(d,"byteCount",0);put(d,"bodyBase64","");
        put(d,"handle","");put(d,"accepted",false);put(d,"networkPermission",false);
        put(d,"notificationsAllowed",false);put(d,"hasMore",false);put(d,"rowCount",0);
        return d;
    }
    private static void put(JSONObject d,String k,Object v){try{d.put(k,v);}catch(JSONException e){throw new IllegalStateException(e);}}
    private static String response(String id,int op,String status,String message,JSONObject d){
        JSONObject r=new JSONObject();put(r,"requestId",id);put(r,"kind",kind(op));put(r,"status",status);put(r,"message",message);put(r,"data",d);return r.toString();
    }
    private static final class Outcome{
        final String status,message;final JSONObject data;
        Outcome(String status,String message,JSONObject data){this.status=status;this.message=message;this.data=data;}
    }
    private static Outcome ok(JSONObject d){return new Outcome("ok","",d);}
    private static Outcome failure(String s,String m){return new Outcome(s,m,data());}
    private static String text(JSONObject q,String field,int limit)throws JSONException{
        String v=q.getString(field);if(!DataLimits.text(v,limit))throw new IllegalArgumentException("invalid text");return v;
    }
    private static String key(JSONObject q,String field)throws JSONException{
        String k=q.getString(field);if(!DataLimits.key(k))throw new IllegalArgumentException("invalid key");return k;
    }
    private synchronized DataLimits.Token begin(String id,boolean control){
        if(closed || active.size()>=(DataLimits.MAX_ACTIVE+(control?2:0))||active.containsKey(id)||recent.contains(id))return null;
        DataLimits.Token token=new DataLimits.Token();active.put(id,token);return token;
    }
    private synchronized DataLimits.Token find(String id){return active.get(id);}
    private void finish(String id,int op,DataLimits.Token token,Outcome outcome,Consumer<String> sink){
        boolean wasCancelled=token.finish();
        synchronized(this){
            active.remove(id);recent.add(id);
            while(recent.size()>128){Iterator<String> i=recent.iterator();i.next();i.remove();}
        }
        if(wasCancelled)outcome=failure("cancelled","Request cancelled");
        if(!closed)sink.accept(response(id,op,outcome.status,outcome.message,outcome.data));
    }
    /** Returns false when opcode does not belong to this module. */
    public boolean dispatch(int op,String json,Consumer<String> sink){
        if(op<200||op>220)return false;
        Objects.requireNonNull(sink);
        JSONObject q;String id="";
        try{
            if(!DataLimits.text(json,DataLimits.REQUEST_BYTES))throw new IllegalArgumentException();
            q=new JSONObject(json);id=q.getString("requestId");
            if(!DataLimits.id(id))throw new IllegalArgumentException();
        }catch(RuntimeException|JSONException e){sink.accept(response("",op,"invalid","Invalid bounded request",data()));return true;}
        final String rid=id;
        DataLimits.Token t=begin(rid,op==217||op==211);
        if(t==null){sink.accept(response(rid,op,"unavailable","Closed, duplicate ID or queue full",data()));return true;}
        Runnable task=()->{
            Outcome out;
            try{out=t.cancelled()?failure("cancelled","Request cancelled"):execute(op,q,t);}
            catch(SecurityException e){out=failure("denied","Android permission denied");}
            catch(JSONException|IllegalArgumentException e){out=failure("invalid","Invalid request arguments or size limit");}
            catch(SocketTimeoutException e){out=failure("error","Network timeout");}
            catch(IOException e){out=failure("error","I/O failed");}
            catch(RuntimeException e){out=failure("error","Platform operation failed");}
            finish(rid,op,t,out,sink);
        };
        try{
            if(op==217 || op==211)task.run(); // cancellation must not wait behind worker queue
            else if(op==212)activity.runOnUiThread(task);
            else if(op==209||op==210)network.execute(task);
            else worker.execute(task);
        }catch(RejectedExecutionException e){finish(rid,op,t,failure("unavailable","Service closed"),sink);}
        return true;
    }
    private static boolean gate(DataLimits.Token t){return t.commit();}
    private Outcome execute(int op,JSONObject q,DataLimits.Token token)throws IOException,JSONException{
        JSONObject d=data();
        switch(op){
            case 200:{String v=prefs.getString(key(q,"key"),null);put(d,"found",v!=null);put(d,"value",v==null?"":v);break;}
            case 201:{String k=key(q,"key"),v=text(q,"value",DataLimits.VALUE_BYTES);
                if(!gate(token))return failure("cancelled","Request cancelled");
                if(!prefs.contains(k)&&prefs.getAll().size()>=DataLimits.MAX_PREFS)return failure("error","Preference quota reached");
                if(!prefs.edit().putString(k,v).commit())return failure("error","Preference commit failed");break;}
            case 202:{String k=key(q,"key");if(!gate(token))return failure("cancelled","Request cancelled");
                if(!prefs.edit().remove(k).commit())return failure("error","Preference commit failed");break;}
            case 203:{String v=db.get(key(q,"key"));put(d,"found",v!=null);put(d,"value",v==null?"":v);break;}
            case 204:{String k=key(q,"key"),v=text(q,"value",DataLimits.VALUE_BYTES);
                if(!gate(token))return failure("cancelled","Request cancelled");db.put(k,v);break;}
            case 205:{String k=key(q,"key");if(!gate(token))return failure("cancelled","Request cancelled");
                put(d,"found",db.remove(k));break;}
            case 206:{String after=q.optString("after","");if(!after.isEmpty()&&!DataLimits.key(after))throw new IllegalArgumentException();
                int limit=DataLimits.number(q.getInt("limit"),1,DataLimits.MAX_KEYS);
                List<String> keys=db.keys(after,limit+1);boolean more=keys.size()>limit;
                put(d,"hasMore",more);put(d,"keys",new JSONArray(more?keys.subList(0,limit):keys));break;}
            case 207:{JSONArray rows=q.getJSONArray("rows");int n=DataLimits.number(rows.length(),1,DataLimits.MAX_BATCH);
                List<String> ks=new ArrayList<>(),vs=new ArrayList<>();
                for(int i=0;i<n;i++){JSONObject row=rows.getJSONObject(i);String k=key(row,"key");if(ks.contains(k))throw new IllegalArgumentException();
                    ks.add(k);vs.add(text(row,"value",DataLimits.VALUE_BYTES));}
                if(!gate(token))return failure("cancelled","Request cancelled");db.batch(ks,vs);put(d,"rowCount",n);break;}
            case 208:{
                ConnectivityManager cm=context.getSystemService(ConnectivityManager.class);
                if(cm==null)return failure("unavailable","Connectivity service unavailable");
                Network net=cm.getActiveNetwork();NetworkCapabilities caps=net==null?null:cm.getNetworkCapabilities(net);
                put(d,"connected",caps!=null&&caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET));
                put(d,"validated",caps!=null&&caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED));
                put(d,"metered",cm.isActiveNetworkMetered());break;}
            case 209:return https(q,token,false);
            case 210:return https(q,token,true);
            case 211:{DataLimits.Token other=find(key(q,"targetRequestId"));if(other==null)return failure("unavailable","Request not active");
                put(d,"byteCount",other.bytes());break;}
            case 212:{
                String value=text(q,"value",2048),title=text(q,"title",128);
                if(activity.isFinishing()||activity.isDestroyed()||!activity.hasWindowFocus())return failure("unavailable","Foreground activity required");
                if(!gate(token))return failure("cancelled","Request cancelled");
                Intent share=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,value);
                activity.startActivity(Intent.createChooser(share,title));put(d,"accepted",true);break;}
            case 213:{int id=DataLimits.number(q.getInt("notificationId"),1,Integer.MAX_VALUE);
                String title=text(q,"title",128),body=text(q,"value",512);
                if(title.isEmpty())throw new IllegalArgumentException();
                if(!LocalNotifications.permitted(context))return failure("denied","Notification permission or channel disabled");
                if(!gate(token))return failure("cancelled","Request cancelled");
                if(!LocalNotifications.post(context,id,title,body))return failure("denied","Notification unavailable");
                put(d,"accepted",true);break;}
            case 214:{int id=DataLimits.number(q.getInt("notificationId"),1,Integer.MAX_VALUE);
                if(!gate(token))return failure("cancelled","Request cancelled");LocalNotifications.cancel(context,id);break;}
            case 215:{int id=DataLimits.number(q.getInt("notificationId"),1,Integer.MAX_VALUE);
                int delay=DataLimits.number(q.getInt("delayMs"),1000,86400000);
                String title=text(q,"title",128),body=text(q,"value",512);if(title.isEmpty())throw new IllegalArgumentException();
                if(!LocalNotifications.permitted(context))return failure("denied","Notifications disabled");
                int jobId=DataLimits.jobId(id);
                JobScheduler jobs=context.getSystemService(JobScheduler.class);
                if(jobs==null)return failure("unavailable","JobScheduler unavailable");
                ComponentName component=new ComponentName(context,LocalNotificationJob.class);
                JobInfo previous=jobs.getPendingJob(jobId);
                if(previous!=null&&!component.equals(previous.getService()))return failure("unavailable","Reserved job ID conflict");
                PersistableBundle extras=new PersistableBundle();extras.putString("title",title);extras.putString("body",body);extras.putInt("notificationId",id);
                JobInfo job=new JobInfo.Builder(jobId,component)
                    .setMinimumLatency(delay).setPersisted(false).setExtras(extras).build();
                if(!gate(token))return failure("cancelled","Request cancelled");
                if(jobs.schedule(job)!=JobScheduler.RESULT_SUCCESS)return failure("error","Scheduling refused");
                put(d,"accepted",true);break;}
            case 216:{int id=DataLimits.number(q.getInt("notificationId"),1,Integer.MAX_VALUE);
                JobScheduler jobs=context.getSystemService(JobScheduler.class);if(jobs==null)return failure("unavailable","JobScheduler unavailable");
                int jobId=DataLimits.jobId(id);
                JobInfo prior=jobs.getPendingJob(jobId);
                if(prior!=null&&!new ComponentName(context,LocalNotificationJob.class).equals(prior.getService()))return failure("unavailable","Reserved job ID conflict");
                if(!gate(token))return failure("cancelled","Request cancelled");if(prior!=null)jobs.cancel(jobId);break;}
            case 217:{DataLimits.Token other=find(key(q,"targetRequestId"));
                if(other==null||other==token||!other.cancel())return failure("unavailable","Target absent or already committing");
                put(d,"accepted",true);break;}
            case 218:{put(d,"networkPermission",context.checkSelfPermission(android.Manifest.permission.INTERNET)==android.content.pm.PackageManager.PERMISSION_GRANTED);
                put(d,"notificationsAllowed",LocalNotifications.permitted(context));break;}
            case 219:{
                String handle=key(q,"handle");int offset=DataLimits.number(q.getInt("offset"),0,DataLimits.MAX_DOWNLOAD);
                int amount=DataLimits.number(q.getInt("maxBytes"),1,8192);
                File f=cachedFile(handle);
                try(RandomAccessFile in=new RandomAccessFile(f,"r")){
                    long len=in.length();if(len>DataLimits.MAX_DOWNLOAD||offset>len)throw new IllegalArgumentException();
                    int count=(int)Math.min((long)amount,len-offset);byte[] out=new byte[count];
                    in.seek(offset);in.readFully(out);put(d,"byteCount",count);
                    put(d,"bodyBase64",Base64.getEncoder().encodeToString(out));put(d,"hasMore",offset+count<len);
                }
                break;}
            case 220:{
                File f=cachedFile(key(q,"handle"));if(!gate(token))return failure("cancelled","Request cancelled");
                synchronized(cacheLock){if(!f.delete()&&f.exists())return failure("error","Cache removal failed");}
                break;}
            default:return failure("invalid","Unknown operation");
        }
        return ok(d);
    }
    private File cachedFile(String handle)throws IOException{
        // Only our generated UUID handles can refer to our private cache files.
        try{if(!UUID.fromString(handle).toString().equals(handle))throw new IllegalArgumentException();}
        catch(IllegalArgumentException e){throw new IllegalArgumentException("invalid download handle");}
        File dir=new File(context.getCacheDir(),"blood_sdk_downloads");
        File file=new File(dir,handle);
        if(!file.isFile()||!file.getCanonicalFile().getParentFile().equals(dir.getCanonicalFile())||Files.isSymbolicLink(file.toPath()))
            throw new IOException("download unavailable");
        return file;
    }
    /** GET, never follows redirects. OS TLS and hostname verification left intact. */
    private Outcome https(JSONObject q,DataLimits.Token token,boolean download)throws IOException,JSONException{
        URI uri=DataLimits.https(text(q,"url",2048));
        int timeout=DataLimits.timeout(q.getInt("timeoutMs"));
        int max=DataLimits.number(q.getInt("maxBytes"),1,download?DataLimits.MAX_DOWNLOAD:DataLimits.MAX_BODY);
        if(context.checkSelfPermission(android.Manifest.permission.INTERNET)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
            return failure("denied","Internet permission not enabled");
        // No accidental cookies from a host's global account/session handler.
        if(CookieHandler.getDefault()!=null)return failure("unavailable","Global cookie handler not supported by this isolated fetch service");
        long deadline=SystemClock.elapsedRealtime()+timeout;
        HttpsURLConnection conn=(HttpsURLConnection)uri.toURL().openConnection();
        File tmp=null;File target=null;
        try{
            conn.setConnectTimeout(timeout);conn.setReadTimeout(Math.min(timeout,2000));conn.setInstanceFollowRedirects(false);
            conn.setRequestMethod("GET");conn.setUseCaches(false);conn.setRequestProperty("Accept-Encoding","identity");
            int code=conn.getResponseCode();JSONObject d=data();put(d,"httpCode",code);
            if(code<200||code>=300)return new Outcome("error","HTTP returned non-success; redirect not followed",d);
            long declared=conn.getContentLengthLong();if(declared>max)return failure("invalid","Response exceeds size limit");
            ByteArrayOutputStream memory=download?null:new ByteArrayOutputStream();
            if(download){
                File dir=new File(context.getCacheDir(),"blood_sdk_downloads");
                if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("cache unavailable");
                // Random opaque filename, no externally supplied path. Never replace an existing item.
                synchronized(cacheLock){
                    String[] files=dir.list();if(files==null||files.length>=DataLimits.MAX_CACHE)return failure("error","Download cache quota reached");
                    target=new File(dir,UUID.randomUUID().toString());
                    tmp=File.createTempFile("pending-",".part",dir);
                }
            }
            int total=0;
            try(InputStream in=conn.getInputStream();OutputStream out=download?new FileOutputStream(tmp):memory){
                total=DataLimits.copyBounded(in,out,max,declared,deadline,SystemClock::elapsedRealtime,token);
                out.flush();if(out instanceof FileOutputStream)((FileOutputStream)out).getFD().sync();
            }
            if(SystemClock.elapsedRealtime()>=deadline)throw new SocketTimeoutException();
            if(token.cancelled())return failure("cancelled","Request cancelled");
            put(d,"byteCount",total);
            if(download){
                if(!gate(token))return failure("cancelled","Request cancelled");
                synchronized(cacheLock){
                    if(target.exists())return failure("error","Download handle collision");
                    Files.move(tmp.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE);
                }
                put(d,"handle",target.getName());
            }else put(d,"bodyBase64",Base64.getEncoder().encodeToString(memory.toByteArray()));
            return ok(d);
        }finally{conn.disconnect();if(tmp!=null&&tmp.exists())tmp.delete();}
    }
}
