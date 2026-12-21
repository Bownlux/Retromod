// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package com.mojang.renderpearl.api.commands;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.textures.GpuTextureView;

import java.util.Collection;
import java.util.function.BiConsumer;

public interface RenderPass extends com.mojang.renderpearl.util.UncheckedAutoCloseable {
    RenderPassLayout.Subpass activeSubpass();

    void setPipeline(CompiledRenderPipeline pipeline);

    void setVertexBuffer(int slot, GpuBufferSlice slice);

    void setIndexBuffer(GpuBuffer buffer, IndexType type);

    <T> void drawMultipleIndexed(Collection<Draw<T>> draws, Collection<String> uniforms, T userData);

    final class RenderArea {
        public RenderArea(int x, int y, int width, int height) { throw new UnsupportedOperationException(); }
        public RenderArea(GpuTextureView texture) { throw new UnsupportedOperationException(); }
    }

    interface UniformUploader {
    }

    final class Draw<T> {
        public Draw(int firstIndex, int indexCount, int baseVertex) { throw new UnsupportedOperationException(); }
        public Draw(int firstIndex, int indexCount, int baseVertex, BiConsumer<T, UniformUploader> uploader) {
            throw new UnsupportedOperationException();
        }
        public BiConsumer<T, UniformUploader> uniformUploaderConsumer() { throw new UnsupportedOperationException(); }
    }
}
