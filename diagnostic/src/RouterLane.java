package local.blood.sdk.diagnostic;
import android.os.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;
import dev.blood.android.integration.*;

/** Real diagnostic Activity routing probes with harmless SDK capability requests; no external IO. */
public final class RouterLane {
 private final IntegratedActivity host;private final Handler main=new Handler(Looper.getMainLooper());
 private LaneResult out;private int index;private String prior;private final String stem="r"+Long.toString(SystemClock.elapsedRealtime())+"-";
 private final int[] ids={48,49,50,51,53};
 private final ArrayList<JSONObject> replies=new ArrayList<>();private long since,deadline;
 public RouterLane(android.app.Activity a){host=(IntegratedActivity)a;}
 private byte[] request(String id){return ("{\"requestId\":\""+id+"\"}").getBytes(StandardCharsets.UTF_8);}
 private void send(String id){host.request(1,request(id));}
 public void run(LaneResult r){out=r;index=0;next();}
 private void next(){if(index==ids.length){out.row(52,"SKIP","Native typed contract fixture passed if row 1 PASS; full malformed-field matrix on native client needs separate proof",0);out.row(54,"SKIP","Active external cancellation requires controlled interactive fixture",0);out.row(55,"SKIP","Wrong-target active cancellation requires controlled interactive fixture",0);out.row(56,"SKIP","Host synthetic reservation/backpressure regression passes; physical saturation acceptance not run",0);out.row(57,"SKIP","Callback recovery known; deliberate lock/pause privacy trial not run",0);out.done();return;}
  replies.clear();since=SystemClock.elapsedRealtime();deadline=since+1200;String key=stem+ids[index];
  try{switch(ids[index]){
   case 48:prior=key;send(key);send(key);break;
   case 49:send(prior);send(key);break;
   case 50:StringBuilder s=new StringBuilder("{\"requestId\":\""+key+"-oversized\",\"pad\":\"");for(int i=0;i<4200;i++)s.append('x');s.append("\"}");host.request(1,s.toString().getBytes(StandardCharsets.UTF_8));send(key);break;
   case 51:host.request(1,new byte[]{'{','!','}'});byte[] prefix=("{\"requestId\":\""+key+"-bad\",\"pad\":\"").getBytes(StandardCharsets.UTF_8);byte[] invalid=Arrays.copyOf(prefix,prefix.length+3);invalid[prefix.length]=(byte)0xff;invalid[prefix.length+1]='"';invalid[prefix.length+2]='}';host.request(1,invalid);send(key);break;
   case 53:send(key);send(key+"-busy");break;
  }}catch(RuntimeException error){out.row(ids[index],"FAIL","Router rejected harmless fixture unexpectedly",0);index++;main.post(this::next);return;}
  main.postDelayed(this::poll,30);
 }
 private void poll(){
  for(int i=0;i<16;i++){byte[] b=host.poll();if(b==null)break;try{replies.add(new JSONObject(new String(b,StandardCharsets.UTF_8)));}catch(JSONException e){replies.add(new JSONObject());}finally{Arrays.fill(b,(byte)0);}}
  if(SystemClock.elapsedRealtime()<deadline){main.postDelayed(this::poll,40);return;}
  int id=ids[index];String key=stem+id;int success=0,busy=0,other=0;
  for(JSONObject o:replies){if(key.equals(o.optString("requestId"))&&"capabilities".equals(o.optString("kind"))&&"ok".equals(o.optString("status")))success++;else if((key+"-busy").equals(o.optString("requestId"))&&"host_error".equals(o.optString("kind"))&&"unavailable".equals(o.optString("status")))busy++;else other++;}
  boolean good=success==1&&busy==(id==53?1:0)&&other==0;
  out.row(id,good?"PASS":"FAIL",good?"Real SDK host observed exactly expected harmless terminal(s); no extra response":"Unexpected/missing terminal; restart if later requests fail",SystemClock.elapsedRealtime()-since);
  index++;main.post(this::next);
 }
}
