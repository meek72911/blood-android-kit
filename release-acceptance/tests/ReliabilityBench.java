package local.blood.sdk.release;
import dev.blood.android.integration.*;
import java.util.*;
import java.nio.charset.StandardCharsets;

/** Synthetic JVM-only router benchmark; never reads native Android files/PII. */
public final class ReliabilityBench {
    static int assertions;
    static void check(boolean value){assertions++;if(!value)throw new AssertionError("Synthetic router invariant failed");}
    static long trial(int count,boolean verify){
        RequestGate gate=new RequestGate();ResponseQueue queue=new ResponseQueue();
        long start=System.nanoTime();
        for(int i=0;i<count;i++){
            String id="r"+i;
            boolean accepted=gate.begin(id,11,"")==RequestGate.Decision.ACCEPTED;
            if(verify)check(accepted);
            byte[] bytes=("{\"requestId\":\""+id+"\"}").getBytes(StandardCharsets.UTF_8);
            boolean offered=queue.offer(bytes);
            boolean finished=gate.finish(id);
            byte[] returned=queue.poll();
            if(verify){check(offered&&finished&&returned==bytes);check(gate.begin(id,11,"")==RequestGate.Decision.DUPLICATE);check(!gate.pending(id));}
            Arrays.fill(bytes,(byte)0);
        }
        if(verify)check(queue.size()==0&&gate.pendingCount()==0);
        queue.close();return System.nanoTime()-start;
    }
    public static void main(String[] args){
        for(int i=0;i<5;i++)trial(1500,false);
        long[] times=new long[20];
        for(int i=0;i<times.length;i++)times[i]=trial(1500,true);
        Arrays.sort(times);
        ResponseQueue wipe=new ResponseQueue();byte[] sample=new byte[]{1,2,3};
        check(wipe.offer(sample));wipe.close();check(Arrays.equals(sample,new byte[3]));
        byte[] oversize=new byte[Route.MAX_EVENT+1];oversize[0]=1;check(!wipe.offer(oversize));check(oversize[0]==0);
        check(Route.lane(-1)==Route.Lane.UNSUPPORTED);check(!Route.validId("../x"));check(!Route.validRequest(new byte[Route.MAX_REQUEST+1]));
        System.out.println("{\"scope\":\"host synthetic RequestGate/ResponseQueue batch; no Android callbacks\",\"trials\":20,\"operationsPerTrial\":1500,\"assertions\":"+assertions+",\"batchP50NanosPerOperation\":"+(times[9]/1500)+",\"batchP95NanosPerOperation\":"+(times[18]/1500)+"}");
    }
}
