package dev.blood.android.integration;
/** Pure accounting predicates; host serializes reservation/offer/finish under one lock. */
public final class TransferBudget {
    private TransferBudget(){}
    public static boolean canReserve(int queued,int pending){return queued>=0&&pending>=0&&queued<=ResponseQueue.MAX_QUEUED&&pending<ResponseQueue.MAX_QUEUED-queued;}
    public static boolean hasReservedTerminal(int queued,int pending){return queued>=0&&pending>0&&queued<ResponseQueue.MAX_QUEUED&&pending<=ResponseQueue.MAX_QUEUED-queued;}
}
