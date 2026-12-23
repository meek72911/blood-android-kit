package dev.blood.android.integration;

/** Fixed, non-content lifecycle messages only. Background response data always discarded. */
public final class RedactionReason {
    public static final String DEFAULT="Activity left foreground; result withheld. An external side effect may already have completed.";
    public static final String LOCKED="Media callback discarded: screen locked.";
    public static final String TIMEOUT="Media callback discarded: resume timeout.";
    public static final String CAMERA_TIMEOUT="Camera callback discarded: capture timeout.";
    private RedactionReason(){}
    public static String sanitized(String kind,String status,String message){
        if("host_error".equals(kind)&&"unavailable".equals(status)){
            if(LOCKED.equals(message))return LOCKED;
            if(TIMEOUT.equals(message))return TIMEOUT;
            if(CAMERA_TIMEOUT.equals(message))return CAMERA_TIMEOUT;
        }
        if(!"media_camera_preview".equals(kind)&&!"media_pick".equals(kind))return DEFAULT;
        if("cancelled".equals(status)&&("screen_locked".equals(message)||"screen_locked_or_finishing".equals(message)||"not_foreground_or_locked".equals(message)))return LOCKED;
        if("unavailable".equals(status)&&"callback_resume_timeout".equals(message))return TIMEOUT;
        if("media_camera_preview".equals(kind)&&"unavailable".equals(status)&&"camera_callback_timeout".equals(message))return CAMERA_TIMEOUT;
        return DEFAULT;
    }
}
