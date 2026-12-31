// Compile-only stub of an LWJGL type the 26.3 and newer clients ship, for src/legacyapi; never packaged.
package org.lwjgl;

public class PointerBuffer {
    // position() and limit() are inherited from CustomBuffer on the host.
    public int position() { throw new UnsupportedOperationException(); }
    public int limit() { throw new UnsupportedOperationException(); }
    public long get(int index) { throw new UnsupportedOperationException(); }
}
