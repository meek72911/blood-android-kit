package dev.blood.android.media;

import java.io.*;
import java.util.regex.Pattern;

public final class MediaPolicy {
    public static final int MAX_REQUEST = 4096, MAX_EVENT = 524288;
    public static final int MAX_ITEMS = 16, MAX_PREVIEW_EDGE = 320, MAX_PREVIEW_BYTES = 96 * 1024;
    public static final long MAX_INPUT_BYTES = 128L * 1024 * 1024;
    public static final int MAX_METADATA_BYTES = 8 * 1024 * 1024;
    public static final long JOB_MS = 15_000;
    public static final long CAMERA_CALLBACK_MS = 120_000;
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private MediaPolicy() {}
    public static boolean id(String v) { return v != null && ID.matcher(v).matches(); }
    public static boolean pickMime(String v) { return "image/*".equals(v) || "video/*".equals(v) || "audio/*".equals(v); }
    public static boolean allowedMime(String v) {
        return v != null && v.length() <= 64 && (v.startsWith("image/") || v.startsWith("video/") || v.startsWith("audio/"));
    }
    public static boolean edge(int edge) { return edge >= 32 && edge <= MAX_PREVIEW_EDGE; }
    public static boolean imageDimensions(int w,int h) {return w > 0 && h > 0 && w <= 65535 && h <= 65535;}
    public static boolean previewDimensions(int w,int h,int edge) {return edge(edge) && w > 0 && h > 0 && w <= edge && h <= edge;}
    public static boolean fileSize(long size) {return size >= 0 && size <= MAX_INPUT_BYTES;}
    public static boolean clipboard(String text) {return text != null && !text.isEmpty() && text.length() <= 1024 && text.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 3072;}
    public static long nonnegative(String value, long max) {
        try { long n=Long.parseLong(value); return n >= 0 && n <= max ? n : -1; } catch(RuntimeException e) { return -1; }
    }
    // Strict bounded stream; never consume bytes outside the declared budget.
    public static final class Limited extends FilterInputStream {
        private long remaining;
        public Limited(InputStream in,long max) {super(in); if(max < 0) throw new IllegalArgumentException(); remaining=max;}
        @Override public int read() throws IOException {if(remaining == 0) return -1; int v=super.read(); if(v>=0)remaining--;return v;}
        @Override public int read(byte[] bytes, int off, int len) throws IOException {
            if(off<0||len<0||off>bytes.length-len)throw new IndexOutOfBoundsException();
            if(len == 0) return 0;
            if(remaining == 0) return -1;
            int n=super.read(bytes,off,(int)Math.min(remaining,len));if(n>0)remaining-=n;return n;
        }
        @Override public long skip(long n) throws IOException {if(n<=0)return 0;long s=super.skip(Math.min(remaining,n));remaining-=s;return s;}
        @Override public int available() throws IOException {return (int)Math.min(super.available(),remaining);}
        @Override public boolean markSupported() {return false;}
        @Override public void mark(int limit) {}
        @Override public void reset() throws IOException {throw new IOException("mark unsupported");}
    }
    public static final class LimitedOutput extends OutputStream {
        private final ByteArrayOutputStream buffer=new ByteArrayOutputStream();
        @Override public void write(int b)throws IOException {if(buffer.size() >= MAX_PREVIEW_BYTES)throw new IOException("preview_too_large");buffer.write(b);}
        @Override public void write(byte[] b,int off,int len)throws IOException {
            if(off<0||len<0||off>b.length-len)throw new IndexOutOfBoundsException();
            if(len > MAX_PREVIEW_BYTES-buffer.size())throw new IOException("preview_too_large");
            buffer.write(b,off,len);
        }
        public byte[] bytes(){return buffer.toByteArray();}
    }
    // A single bounded callback slot: no Intent/Bitmap is retained by the service.
    public static final class ResumeSlot<T> {
        private T pending;
        public boolean offer(T value){if(value==null||pending!=null)return false;pending=value;return true;}
        public T peek(){return pending;}
        public T take(){T v=pending;pending=null;return v;}
    }
    public static final class PickerFence {
        private int next=0x4000, active=-1;
        public int begin(){if(active!=-1 || next>0x7ffe)return -1;active=next++;return active;}
        public boolean accepts(int code){return code==active && active!=-1;}
        /** Consume a callback/deadline only when it still names the exact active generation. */
        public boolean consume(int code){if(!accepts(code))return false;active=-1;return true;}
        public void clear(){active=-1;}
    }
}
