// Compile-only stub of an LWJGL type the 26.3 and newer clients ship, for src/legacyapi; never packaged.
package org.lwjgl.system;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;

public class MemoryStack implements AutoCloseable {
    public static MemoryStack stackPush() { throw new UnsupportedOperationException(); }
    public ByteBuffer UTF8(CharSequence text) { throw new UnsupportedOperationException(); }
    public IntBuffer callocInt(int size) { throw new UnsupportedOperationException(); }
    @Override
    public void close() { throw new UnsupportedOperationException(); }
}
