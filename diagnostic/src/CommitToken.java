package local.family.vault.nativebridge;
import java.io.InterruptedIOException;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

/** Linearizes cancellation and atomic publication. A committed save cannot be canceled afterwards. */
final class CommitToken {
    final AtomicBoolean cancelled = new AtomicBoolean();
    final boolean consumesInput;
    private boolean committed;
    private final java.util.function.LongSupplier clock;
    private final long deadline;
    CommitToken(boolean consumesInput){this(consumesInput,null,Long.MAX_VALUE);}
    CommitToken(boolean consumesInput,java.util.function.LongSupplier clock,long deadline){
        this.consumesInput=consumesInput;this.clock=clock;this.deadline=deadline;
    }
    interface Move {void run() throws IOException;}
    synchronized boolean cancel() {cancelled.set(true);return committed;}
    synchronized boolean committed(){return committed;}
    synchronized void publish(Move move) throws IOException {
        if(cancelled.get()||(clock!=null&&clock.getAsLong()>=deadline))throw new InterruptedIOException("Canceled or expired before commit");
        if(committed)throw new IOException("Already committed");
        move.run();
        committed=true;
    }
}
