// Compile-only stub of a 26.1 to 26.4 host type for src/legacyapi; never packaged.
package com.mojang.blaze3d.vertex;

public class QuadInstance {
    public QuadInstance() {}
    public void setColor(int argb) { throw new UnsupportedOperationException(); }
    public void setLightCoords(int lightCoords) { throw new UnsupportedOperationException(); }
    public void setOverlayCoords(int overlayCoords) { throw new UnsupportedOperationException(); }
    // 26.4, down to the end.
    public int getColor() { throw new UnsupportedOperationException(); }
    public short getBrightness(int vertex) { throw new UnsupportedOperationException(); }
    public void setBrightness(int vertex, short brightness) { throw new UnsupportedOperationException(); }
    public void setBrightness(short brightness) { throw new UnsupportedOperationException(); }
    public void scaleBrightness(float factor) { throw new UnsupportedOperationException(); }
}
