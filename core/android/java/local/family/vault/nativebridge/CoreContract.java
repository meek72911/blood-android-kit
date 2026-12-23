package local.family.vault.nativebridge;
import java.util.regex.Pattern;

/** Pure validation/constants shared by the reusable platform services and host tests. */
public final class CoreContract {
    public static final int MAX_REQUEST=4096, MAX_EVENT=512*1024, MAX_HANDLES=64, MAX_SELECTION=16, MAX_CHILDREN=32, MAX_STREAMS=2;
    public static final int READ_CHUNK=32*1024, WRITE_CHUNK=2048, MAX_STREAM_BYTES=8*1024*1024;
    private static final Pattern REQUEST_ID=Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private static final Pattern MIME=Pattern.compile("(?:[A-Za-z0-9][A-Za-z0-9+.-]*|\\*)/(?:[A-Za-z0-9][A-Za-z0-9+.-]*|\\*)");
    public static boolean validId(String value){return value!=null&&REQUEST_ID.matcher(value).matches();}
    public static boolean validMime(String value){return value!=null&&value.length()<=64&&MIME.matcher(value).matches()&&(!value.startsWith("*/")||value.equals("*/*"));}
    public static boolean validName(String value){
        if(value==null||value.length()==0||value.length()>128||value.equals(".")||value.equals("..")||!value.equals(value.trim()))return false;
        for(int i=0;i<value.length();i++){char c=value.charAt(i);if(c=='/'||c=='\\'||Character.isISOControl(c))return false;}
        return true;
    }
    /** Allow only explicit narrowly scoped known runtime permissions; no broad storage. */
    public static String permission(String key,int sdk){
        if("camera".equals(key)&&sdk>=23)return "android.permission.CAMERA";
        if("microphone".equals(key)&&sdk>=23)return "android.permission.RECORD_AUDIO";
        if("notifications".equals(key)&&sdk>=33)return "android.permission.POST_NOTIFICATIONS";
        return null;
    }
    public static boolean supportedPermissionKey(String key){return "camera".equals(key)||"microphone".equals(key)||"notifications".equals(key);}
}
