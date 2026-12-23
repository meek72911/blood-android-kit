package local.blood.sdk.diagnostic;
public interface LaneResult {
    void row(int id,String state,String detail,long elapsedMs);
    void done();
}
