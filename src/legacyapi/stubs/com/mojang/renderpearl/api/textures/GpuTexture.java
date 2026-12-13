// Compile-only stub of a 26.3 and 26.4 host type for src/legacyapi; never packaged.
package com.mojang.renderpearl.api.textures;

public interface GpuTexture extends com.mojang.renderpearl.util.UncheckedAutoCloseable {
    com.mojang.renderpearl.api.GpuFormat getFormat();
    int getWidth(int mipLevel);
    int getHeight(int mipLevel);
    int getDepthOrLayers();
    int getMipLevels();
    int usage();
    String getLabel();
    boolean isClosed();
}
