// Compile-only stub of a 26.2 host type for src/legacyapi; 26.3 moved it to com.mojang.renderpearl.api.pipeline and 26.4 moved it back. Never packaged.
package com.mojang.blaze3d.pipeline;

import java.util.Optional;

public class RenderPipeline {
    private RenderPipeline() {}

    // 26.4, down to the next blank line.
    public net.minecraft.resources.Identifier getLocation() { throw new UnsupportedOperationException(); }
    public java.util.Map<com.mojang.renderpearl.api.pipeline.ShaderType, net.minecraft.resources.Identifier> getShaders() { throw new UnsupportedOperationException(); }
    public net.minecraft.client.renderer.ShaderDefines getShaderDefines() { throw new UnsupportedOperationException(); }
    public java.util.List<com.mojang.renderpearl.api.pipeline.BindGroupLayout> getBindGroupLayouts() { throw new UnsupportedOperationException(); }
    public java.util.List<com.mojang.renderpearl.api.pipeline.ColorTargetState> getColorTargetStates() { throw new UnsupportedOperationException(); }
    public com.mojang.renderpearl.api.pipeline.DepthStencilState getDepthStencilState() { throw new UnsupportedOperationException(); }
    public com.mojang.renderpearl.api.pipeline.PolygonMode getPolygonMode() { throw new UnsupportedOperationException(); }
    public boolean isCull() { throw new UnsupportedOperationException(); }
    public java.util.List<com.mojang.blaze3d.vertex.VertexFormat> getVertexFormatBindings() { throw new UnsupportedOperationException(); }
    public com.mojang.renderpearl.api.pipeline.PrimitiveTopology getPrimitiveTopology() { throw new UnsupportedOperationException(); }
    public int pushConstantSize() { throw new UnsupportedOperationException(); }

    // 26.4, down to the end.
    public static Builder builder(Snippet... snippets) { throw new UnsupportedOperationException(); }

    public static class Builder {
        private Builder() {}
        public Builder withLocation(String location) { throw new UnsupportedOperationException(); }
        public Builder withLocation(net.minecraft.resources.Identifier location) { throw new UnsupportedOperationException(); }
        public Builder withVertexShader(String shader) { throw new UnsupportedOperationException(); }
        public Builder withFragmentShader(String shader) { throw new UnsupportedOperationException(); }
        public Builder withShaderDefine(String flag) { throw new UnsupportedOperationException(); }
        public Builder withShaderDefine(String name, float value) { throw new UnsupportedOperationException(); }
        public Builder withBindGroupLayout(com.mojang.renderpearl.api.pipeline.BindGroupLayout layout) { throw new UnsupportedOperationException(); }
        public Builder withVertexBinding(int slot, com.mojang.blaze3d.vertex.VertexFormat format) { throw new UnsupportedOperationException(); }
        public Builder withPrimitiveTopology(com.mojang.renderpearl.api.pipeline.PrimitiveTopology topology) { throw new UnsupportedOperationException(); }
        public Builder withCull(boolean cull) { throw new UnsupportedOperationException(); }
        public Builder withColorTargetState(com.mojang.renderpearl.api.pipeline.ColorTargetState state) { throw new UnsupportedOperationException(); }
        public Builder withDepthStencilState(com.mojang.renderpearl.api.pipeline.DepthStencilState state) { throw new UnsupportedOperationException(); }
        public Builder withDepthStencilState(Optional<com.mojang.renderpearl.api.pipeline.DepthStencilState> state) {
            throw new UnsupportedOperationException();
        }
        public Snippet buildSnippet() { throw new UnsupportedOperationException(); }
        public RenderPipeline build() { throw new UnsupportedOperationException(); }
    }

    public static final class Snippet {
        public Snippet(java.util.Map<com.mojang.renderpearl.api.pipeline.ShaderType, net.minecraft.resources.Identifier> shaders,
                Optional<net.minecraft.client.renderer.ShaderDefines> defines,
                Optional<java.util.List<com.mojang.renderpearl.api.pipeline.BindGroupLayout>> bindGroupLayouts,
                com.mojang.renderpearl.api.pipeline.ColorTargetState[] colorTargetStates, int activeColorTargetStateCount,
                Optional<com.mojang.renderpearl.api.pipeline.DepthStencilState> depthStencilState,
                Optional<com.mojang.renderpearl.api.pipeline.PolygonMode> polygonMode, Optional<Boolean> cull,
                com.mojang.blaze3d.vertex.VertexFormat[] vertexFormatPerBuffer,
                Optional<com.mojang.renderpearl.api.pipeline.PrimitiveTopology> topology, int pushConstantSize) {
            throw new UnsupportedOperationException();
        }
    }
}
