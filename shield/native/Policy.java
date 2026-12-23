package local.shield;
public final class Policy {
    static { System.loadLibrary("shield"); }
    private Policy() {}
    private static native int validate(int version, int modules, int bytes);
    public static boolean allowed(int version, int modules, int bytes) {
        return validate(version, modules, bytes) == 0;
    }
}
