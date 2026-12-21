// Compile-only stub of a 1.21 to 26.4 host type for src/legacyapi; never packaged.
package com.mojang.blaze3d.vertex;

public class ByteBufferBuilder implements AutoCloseable {
    public ByteBufferBuilder(int capacity) {}

    public void close() { throw new UnsupportedOperationException(); }

    public static class Result implements AutoCloseable {
        public void close() { throw new UnsupportedOperationException(); }
    }
}
