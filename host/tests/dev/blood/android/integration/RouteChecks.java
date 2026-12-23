package dev.blood.android.integration;
public final class RouteChecks {
    private static int checks;
    private static void yes(boolean ok){if(!ok)throw new AssertionError("routing contract check "+checks);checks++;}
    public static void main(String[] args){
        for(int op=-1;op<302;op++){
            Route.Lane expected=op<1||op>299?Route.Lane.UNSUPPORTED:op<100?Route.Lane.CORE:op<200?Route.Lane.MEDIA:Route.Lane.DATA;
            yes(Route.lane(op)==expected);
        }
        yes(!Route.validId(null));yes(!Route.validId(""));yes(!Route.validId("a".repeat(65)));yes(Route.validId("A_0-Z"));yes(!Route.validId("x/../"));yes(!Route.validId("é"));yes(!Route.validId("x\n"));yes(Route.validId("a".repeat(64)));
        yes(!Route.validRequest(null));yes(!Route.validRequest(new byte[0]));yes(Route.validRequest(new byte[4096]));yes(!Route.validRequest(new byte[4097]));yes(Route.validResponse(new byte[524288]));yes(!Route.validResponse(new byte[524289]));yes(!Route.validResponse(null));
        ResponseQueue q=new ResponseQueue();byte[] value={1};yes(q.offer(value));yes(q.poll()==value);yes(q.poll()==null);
        for(int i=0;i<16;i++)yes(q.offer(new byte[]{(byte)i}));byte[] overflow={9};yes(!q.offer(overflow));yes(overflow[0]==0);
        for(int i=0;i<16;i++)yes(q.poll()[0]==(byte)i);byte[] stale={7};yes(q.offer(stale));q.clear();yes(stale[0]==0);yes(q.poll()==null);
        byte[] last={4};yes(q.offer(last));q.close();yes(last[0]==0);yes(q.poll()==null);byte[] rejected={2};yes(!q.offer(rejected));yes(rejected[0]==0);
        RequestGate g=new RequestGate();yes(g.begin("doc",14,null)==RequestGate.Decision.ACCEPTED);yes(g.begin("media",101,null)==RequestGate.Decision.BUSY);yes(g.begin("wrong",108,"doc")==RequestGate.Decision.BUSY);yes(g.begin("cancel",5,"doc")==RequestGate.Decision.ACCEPTED);yes(g.begin("cancel",5,"doc")==RequestGate.Decision.DUPLICATE);yes(!g.finish("stale"));yes(g.pendingCount()==2);yes(g.finish("doc"));yes(g.begin("media",101,null)==RequestGate.Decision.DUPLICATE);yes(g.finish("cancel"));yes(g.begin("doc",14,null)==RequestGate.Decision.DUPLICATE);yes(g.begin("other-media",101,null)==RequestGate.Decision.ACCEPTED);yes(g.begin("abort",108,"other-media")==RequestGate.Decision.ACCEPTED);g.clear();yes(!g.finish("abort"));yes(g.begin("abort",108,"other-media")==RequestGate.Decision.DUPLICATE);yes(g.begin("data",209,null)==RequestGate.Decision.ACCEPTED);yes(g.begin("progress",211,"data")==RequestGate.Decision.ACCEPTED);yes(g.finish("progress"));yes(g.finish("data"));yes(g.begin("advanced-sensor",115,null)==RequestGate.Decision.ACCEPTED);yes(g.begin("advanced-cancel",118,"advanced-sensor")==RequestGate.Decision.ACCEPTED);yes(g.finish("advanced-cancel"));yes(g.finish("advanced-sensor"));
        RequestGate limit=new RequestGate();for(int i=0;i<8192;i++){String id="id"+i;yes(limit.begin(id,1,null)==RequestGate.Decision.ACCEPTED);yes(limit.finish(id));}yes(limit.begin("overflow",1,null)==RequestGate.Decision.LIMIT);yes(limit.begin("id0",1,null)==RequestGate.Decision.DUPLICATE);
        for(int n=0;n<=16;n++)for(int p=0;p<=16;p++){yes(TransferBudget.canReserve(n,p)==(n+p<16));yes(TransferBudget.hasReservedTerminal(n,p)==(p>0&&n+p<=16));}yes(!TransferBudget.canReserve(-1,0));yes(!TransferBudget.hasReservedTerminal(-1,1));
        System.out.println(checks+" unified router/response queue/request gate/terminal reservation assertions passed");
    }
}
