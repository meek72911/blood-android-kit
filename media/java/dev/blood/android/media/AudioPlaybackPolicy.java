package dev.blood.android.media;
/** Pure acceptance rule: a successful start invocation alone, timeout or early completion never passes. */
public final class AudioPlaybackPolicy {
    private AudioPlaybackPolicy(){}
    public static boolean complete(boolean completed,boolean observedPlaying,long progressMs,long durationMs,long elapsedMs,boolean failed,boolean cancelled){
        return completed&&!failed&&!cancelled&&durationMs>=250&&durationMs<=5000&&elapsedMs>=Math.max(100,durationMs*2/3)&&(observedPlaying||progressMs>0);
    }
}
