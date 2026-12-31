// Compile-only stub of the LWJGL type the host ships, for src/legacyapi; never packaged.
package org.lwjgl.system;

public final class MemoryUtil {
    public static java.nio.ByteBuffer memAlloc(int size) { throw new UnsupportedOperationException(); }
    public static void memFree(java.nio.Buffer buffer) { throw new UnsupportedOperationException(); }
    public static java.nio.ByteBuffer memUTF8(CharSequence text) { throw new UnsupportedOperationException(); }
    public static String memUTF8(long address) { throw new UnsupportedOperationException(); }
    public static long memGetAddress(long address) { throw new UnsupportedOperationException(); }
}
