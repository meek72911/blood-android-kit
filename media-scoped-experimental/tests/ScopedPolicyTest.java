import dev.blood.android.media.ScopedPolicy;
public final class ScopedPolicyTest {
    static int n;static void check(boolean valid){if(!valid)throw new AssertionError("scoped check "+(++n));n++;}
    public static void main(String[] args){
        check(ScopedPolicy.newOutput(0));check(!ScopedPolicy.newOutput(-1));check(!ScopedPolicy.newOutput(1));
        check(ScopedPolicy.validCapture(123,1000,1000));check(!ScopedPolicy.validCapture(0,1000,1000));check(!ScopedPolicy.validCapture(134217729,10,10));check(!ScopedPolicy.validCapture(123,0,10));
        byte[] marker="BLOOD_SDK_TEST_V1".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        check(ScopedPolicy.fixtureMarker(marker,marker.clone()));check(!ScopedPolicy.fixtureMarker(new byte[65],marker));check(!ScopedPolicy.fixtureMarker(null,marker));check(!ScopedPolicy.fixtureMarker("other".getBytes(),marker));
        check(ScopedPolicy.validAddress("AA:BB:CC:DD:EE:FF"));check(!ScopedPolicy.validAddress("aa:bb:cc:dd:ee:ff"));check(!ScopedPolicy.validAddress("AA:BB:CC:DD:EE"));check(!ScopedPolicy.validAddress("AA:BB:CC:DD:EE:GG"));
        for(int i=1;i<=100;i++){check(ScopedPolicy.currentGeneration(i,i,true,false));check(!ScopedPolicy.currentGeneration(i,i+1,true,false));check(!ScopedPolicy.currentGeneration(i,i,false,false));check(!ScopedPolicy.currentGeneration(i,i,true,true));}
        System.out.println(n+" scoped media consent/fixture/policy assertions passed");
    }
}
