// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.client.renderer.texture;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;

import java.util.function.Supplier;

public final class TextureResources implements TextureHandle {
    private TextureResources() {}
    public static TextureResources from2dImage(Supplier<String> label, NativeImage image) { throw new UnsupportedOperationException(); }
    public GpuTexture texture() { throw new UnsupportedOperationException(); }
    @Override public GpuTextureView textureView() { throw new UnsupportedOperationException(); }
    @Override public GpuSampler sampler() { throw new UnsupportedOperationException(); }
    public void close() { throw new UnsupportedOperationException(); }
}
