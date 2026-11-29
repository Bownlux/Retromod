// Compile-only stub of a 1.21 to 26.1 host type for src/legacyapi; never packaged.
package com.mojang.blaze3d.vertex;

// Every public method the builder declares on 1.21.1 to 26.1; setLineWidth is 1.21.11 and newer only.
public class BufferBuilder implements VertexConsumer {
    public BufferBuilder(ByteBufferBuilder buffer, VertexFormat.Mode mode, VertexFormat format) {}

    public MeshData build() { throw new UnsupportedOperationException(); }
    public MeshData buildOrThrow() { throw new UnsupportedOperationException(); }
    public VertexConsumer addVertex(float x, float y, float z) { throw new UnsupportedOperationException(); }
    public VertexConsumer setColor(int red, int green, int blue, int alpha) { throw new UnsupportedOperationException(); }
    public VertexConsumer setColor(int argb) { throw new UnsupportedOperationException(); }
    public VertexConsumer setUv(float u, float v) { throw new UnsupportedOperationException(); }
    public VertexConsumer setUv1(int u, int v) { throw new UnsupportedOperationException(); }
    public VertexConsumer setOverlay(int overlay) { throw new UnsupportedOperationException(); }
    public VertexConsumer setUv2(int u, int v) { throw new UnsupportedOperationException(); }
    public VertexConsumer setLight(int light) { throw new UnsupportedOperationException(); }
    public VertexConsumer setNormal(float x, float y, float z) { throw new UnsupportedOperationException(); }
    public VertexConsumer setLineWidth(float width) { throw new UnsupportedOperationException(); }
    public void addVertex(float x, float y, float z, int argb, float u, float v, int overlay, int light, float normalX, float normalY,
            float normalZ) {
        throw new UnsupportedOperationException();
    }
}
