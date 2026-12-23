package local.shield;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.ProviderException;

/** In-memory report. Only code-defined labels and fixed outcomes may enter the log. */
final class TestReport implements AutoChecks.Sink {
    interface View { void display(int done,String summary,String log); }
    private final View view;
    private final int total;
    private final long started=System.nanoTime();
    private final StringBuilder rows=new StringBuilder();
    private int passed, failed, skipped, missing;
    private volatile boolean stop;
    private boolean ended;
    private String last="Starting";
    TestReport(int total,View view) {
        if(total<1 || total>80) throw new IllegalArgumentException();
        this.total=total;
        this.view=view;
    }
    void cancel(){stop=true;}
    private void ready() throws InterruptedException {
        if(stop || Thread.currentThread().isInterrupted()) throw new InterruptedException();
        if(ended || done()>=total) throw new IllegalStateException();
    }
    private int done(){return passed+failed+skipped+missing;}
    private long millis(long since){return Math.max(0,(System.nanoTime()-since)/1000000);}
    private String label(String s){
        return s!=null && s.matches("[A-Za-z0-9 _+()/:.,=-]{1,72}")?s:"Local check";
    }
    private void record(String status,String name,String reason,long elapsed) {
        last=status+"  "+label(name);
        rows.append(last).append("  [").append(elapsed).append(" ms] ").append(reason).append('\n');
        publish("RUNNING");
    }
    private void publish(String state){
        String summary=passed+" passed   "+failed+" failed   "+skipped+" skipped   "+missing+" unavailable";
        String log="Blood Shield Auto Test 4.0-test  /  offline\n"+state+"  "+done()+"/"+total+
            "  |  "+millis(started)+" ms\n"+summary+"\nSynthetic fixtures only. Manual actions are separate.\n\n"+rows;
        view.display(done(),state.equals("RUNNING")?last:summary,log);
    }
    public void test(String name,AutoChecks.Check check) throws InterruptedException {
        ready();
        long start=System.nanoTime();
        last="Testing  "+label(name);
        publish("RUNNING");
        String reason=null;
        try {check.run();}
        catch(InterruptedException cancel){throw cancel;}
        catch(UnsupportedOperationException unavailable){
            skipped++;
            record("SKIP",name,"Unsupported on this device",millis(start));
            return;
        }
        catch(SecurityException denied){reason="Access denied";}
        catch(GeneralSecurityException | ProviderException crypto){reason="Crypto operation failed";}
        catch(Vault.StorageFailure storage){reason="Storage "+storage.stage.name()+" / "+storage.reason.name();}
        catch(java.nio.file.FileAlreadyExistsException exists){reason="Storage COMMIT / OCCUPIED";}
        catch(IOException io){reason="Storage operation failed";}
        catch(LinkageError link){reason="Native or platform code unavailable";}
        catch(AssertionError assertion){reason="Unexpected result";}
        catch(Exception e){reason="Check did not complete";}
        if(reason==null) passed++; else failed++;
        record(reason==null?"PASS":"FAIL",name,reason==null?"Expected result":reason,millis(start));
    }
    void manual(String name,boolean available) throws InterruptedException {
        ready();
        skipped++;
        record("SKIP",name,available?"Needs user action":"Unavailable or not enrolled",0);
    }
    void absent(String name) throws InterruptedException {
        ready();
        missing++;
        record("NOT_IMPLEMENTED",name,"Outside this offline build",0);
    }
    void finish(boolean error){
        if(ended) return;
        ended=true;
        String state=error?"INCOMPLETE - runner failure":stop?"STOPPED":
            done()!=total?"INCOMPLETE - check count changed":"COMPLETE";
        publish(state);
    }
}
