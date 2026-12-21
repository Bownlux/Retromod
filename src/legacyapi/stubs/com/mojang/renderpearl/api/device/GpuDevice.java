// Compile-only stub of a 26.3 and 26.4 host type for src/legacyapi; never packaged.
package com.mojang.renderpearl.api.device;

import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;

public interface GpuDevice {
    GpuTextureView createTextureView(GpuTexture texture);
    GpuTextureView createTextureView(GpuTexture texture, int baseMipLevel, int mipLevels);
}
