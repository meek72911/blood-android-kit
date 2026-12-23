package dev.blood.android.media;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
/** Pure policy reused by consent-gated hardware operations. */
public final class ScopedPolicy {
    private ScopedPolicy(){}
    public static boolean fixtureMarker(byte[] actual,byte[] expected){return actual!=null&&actual.length<=64&&Arrays.equals(actual,expected);}
    public static boolean newOutput(long n){return n==0;}
    public static boolean validCapture(long bytes,int width,int height){return bytes>0&&MediaPolicy.fileSize(bytes)&&MediaPolicy.imageDimensions(width,height);}
    public static boolean validAddress(String address){return address!=null&&address.matches("[0-9A-F]{2}(:[0-9A-F]{2}){5}");}
    public static boolean currentGeneration(int expected,int actual,boolean foreground,boolean locked){return expected==actual&&foreground&&!locked;}
}
