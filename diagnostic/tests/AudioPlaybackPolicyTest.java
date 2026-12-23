import dev.blood.android.media.AudioPlaybackPolicy;
public final class AudioPlaybackPolicyTest {
    static int n;
    static void check(boolean expected,boolean actual){n++;if(expected!=actual)throw new AssertionError("check "+n);}
    public static void main(String[] args){
        for(int duration:new int[]{250,500,1250,5000}){
            check(true,AudioPlaybackPolicy.complete(true,true,0,duration,duration,false,false));
            check(true,AudioPlaybackPolicy.complete(true,false,25,duration,duration,false,false));
            check(false,AudioPlaybackPolicy.complete(false,true,100,duration,duration+2000,false,false));
            check(false,AudioPlaybackPolicy.complete(true,false,0,duration,duration,false,false));
            check(false,AudioPlaybackPolicy.complete(true,true,100,duration,1,false,false));
            check(false,AudioPlaybackPolicy.complete(true,true,100,duration,duration,true,false));
            check(false,AudioPlaybackPolicy.complete(true,true,100,duration,duration,false,true));
        }
        check(false,AudioPlaybackPolicy.complete(true,true,100,249,1000,false,false));
        check(false,AudioPlaybackPolicy.complete(true,true,100,5001,5001,false,false));
        System.out.println(n+" audio playback completion policy assertions passed");
    }
}
