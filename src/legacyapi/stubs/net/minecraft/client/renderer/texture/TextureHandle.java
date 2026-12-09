// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.client.renderer.texture;

import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;

public interface TextureHandle {
    GpuTextureView textureView();
    GpuSampler sampler();
}
