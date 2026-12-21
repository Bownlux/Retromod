// Compile-only stub of a 26.3 and 26.4 host type for src/legacyapi; never packaged.
package com.mojang.renderpearl.backend.common;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.GpuTexture;

public abstract class BaseGpuTexture implements GpuTexture {
    public BaseGpuTexture(int usage, String label, GpuFormat format, int width, int height, int depthOrLayers, int mipLevels) {
        throw new UnsupportedOperationException();
    }
    public int getWidth(int mipLevel) { throw new UnsupportedOperationException(); }
    public int getHeight(int mipLevel) { throw new UnsupportedOperationException(); }
    public int getDepthOrLayers() { throw new UnsupportedOperationException(); }
    public int getMipLevels() { throw new UnsupportedOperationException(); }
    public GpuFormat getFormat() { throw new UnsupportedOperationException(); }
    public int usage() { throw new UnsupportedOperationException(); }
    public String getLabel() { throw new UnsupportedOperationException(); }
}
