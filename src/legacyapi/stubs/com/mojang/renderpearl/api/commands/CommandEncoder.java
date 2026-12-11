// Compile-only stub of a 26.3 and 26.4 host type for src/legacyapi; never packaged.
package com.mojang.renderpearl.api.commands;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import org.joml.Vector4fc;

import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Supplier;

public interface CommandEncoder {
    // 26.4, down to the end.
    RenderPass createRenderPass(Supplier<String> label, RenderPassLayout layout, GpuTextureView color, Optional<Vector4fc> clearColor);
    RenderPass createRenderPass(Supplier<String> label, RenderPassLayout layout, GpuTextureView color, Optional<Vector4fc> clearColor,
            GpuTextureView depth, OptionalDouble clearDepth);
    RenderPass createRenderPass(Supplier<String> label, RenderPassLayout layout, GpuTextureView color, Optional<Vector4fc> clearColor,
            GpuTextureView depth, OptionalDouble clearDepth, RenderPass.RenderArea area);
    void copyTextureToBuffer(GpuTexture texture, GpuBuffer buffer, long offset, int mipLevel);
    void copyTextureToBuffer(GpuTexture texture, GpuBuffer buffer, long offset, int mipLevel, int x, int y, int width, int height);
}
