// Compile-only stub of a 1.21 to 26.1 host type for src/legacyapi; never packaged.
package net.minecraft.client.renderer;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;

public interface MultiBufferSource {
    static BufferSource immediate(ByteBufferBuilder buffer) { throw new UnsupportedOperationException(); }

    class BufferSource implements MultiBufferSource {
    }
}
