package android.util;

/** JVM-only stand-in for the two Android Base64 methods used by standalone tests. */
public final class Base64 {
    public static final int NO_WRAP = 2;
    private Base64() {}
    public static String encodeToString(byte[] input, int flags) {
        if (flags != NO_WRAP) throw new IllegalArgumentException("unsupported fixture flags");
        return java.util.Base64.getEncoder().encodeToString(input);
    }
    public static byte[] decode(String input, int flags) {
        if (flags != NO_WRAP) throw new IllegalArgumentException("unsupported fixture flags");
        return java.util.Base64.getDecoder().decode(input);
    }
}
