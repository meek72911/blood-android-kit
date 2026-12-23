package dev.blood.android.integration;

/** Package-independent router. Android transport and activities have their own lifecycle. */
public final class Route {
    public static final int MAX_REQUEST=4096,MAX_EVENT=524288;
    public enum Lane { CORE, MEDIA, DATA, UNSUPPORTED }
    private Route() {}
    public static Lane lane(int opcode) {
        if(opcode>=1 && opcode<=99)return Lane.CORE;
        if(opcode>=100&&opcode<=199)return Lane.MEDIA;
        if(opcode>=200&&opcode<=299)return Lane.DATA;
        return Lane.UNSUPPORTED;
    }
    public static boolean validId(String s){
        if(s==null||s.isEmpty()||s.length()>64)return false;
        for(int i=0;i<s.length();i++){
            char c=s.charAt(i);
            if(!(c>='0'&&c<='9'||c>='a'&&c<='z'||c>='A'&&c<='Z'||c=='_'||c=='-'))return false;
        }
        return true;
    }
    public static boolean validRequest(byte[] data){return data!=null&&data.length>0&&data.length<=MAX_REQUEST;}
    public static boolean validResponse(byte[] data){return data!=null&&data.length>0&&data.length<=MAX_EVENT;}
}
