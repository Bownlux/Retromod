// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package com.mojang.renderpearl.api.commands;

import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import org.joml.Vector4fc;

import java.util.function.Supplier;

public final class RenderPassDescriptor {
    private RenderPassDescriptor() {}

    public static Builder builder(Supplier<String> label, RenderPassLayout layout) { throw new UnsupportedOperationException(); }

    public static class Builder {
        public Builder(Supplier<String> label, RenderPassLayout layout) { throw new UnsupportedOperationException(); }
        public GpuTextureView withAttachment(GpuTextureView view) { throw new UnsupportedOperationException(); }
        public GpuTextureView withAttachment(GpuTextureView view, Vector4fc clearColor) { throw new UnsupportedOperationException(); }
        public GpuTextureView withAttachment(GpuTextureView view, float clearDepth) { throw new UnsupportedOperationException(); }
        public RenderPassDescriptor build() { throw new UnsupportedOperationException(); }
        public RenderPassDescriptor build(RenderPass.RenderArea area) { throw new UnsupportedOperationException(); }
    }
}
