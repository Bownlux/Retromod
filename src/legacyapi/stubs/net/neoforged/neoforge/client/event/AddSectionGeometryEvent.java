// Compile-only stub of a NeoForge 26.4 host type for src/legacyapi; never packaged.
package net.neoforged.neoforge.client.event;

import com.mojang.blaze3d.vertex.SectionBufferBuilder;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;

public class AddSectionGeometryEvent extends net.neoforged.bus.api.Event {
    private AddSectionGeometryEvent() {}

    public static final class SectionRenderingContext {
        private SectionRenderingContext() {}
        // 26.4's form; 26.3 returned a VertexConsumer here.
        public SectionBufferBuilder getOrCreateChunkBuffer(ChunkSectionLayer layer) { throw new UnsupportedOperationException(); }
    }
}
