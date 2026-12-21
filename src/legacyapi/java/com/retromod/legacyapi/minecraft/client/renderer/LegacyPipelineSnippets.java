/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.pipeline.RenderPipelines;

/** 26.3's shared pipeline snippets on 26.4, which folded them into its pipeline variants: the same shaders, bindings and formats. */
public final class LegacyPipelineSnippets {

    // 26.3's default cutout threshold. The entity shader compares alpha with it, so it must stay a value, not a flag.
    private static final float ALPHA_CUTOUT = 0.1f;

    private LegacyPipelineSnippets() {}

    public static RenderPipeline.Snippet matricesFogLightDir() {
        return matricesFog().withBindGroupLayout(BindGroupLayouts.LIGHTING).buildSnippet();
    }

    public static RenderPipeline.Snippet postProcessing() {
        return RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET).withPrimitiveTopology(PrimitiveTopology.TRIANGLES).buildSnippet();
    }

    public static RenderPipeline.Snippet entityNoLightmap() {
        return entityBase().buildSnippet();
    }

    public static RenderPipeline.Snippet entity() {
        return entityBase().withBindGroupLayout(BindGroupLayouts.LIGHTING).withBindGroupLayout(BindGroupLayouts.SAMPLER2).buildSnippet();
    }

    public static RenderPipeline.Snippet entityEmissive() {
        return shaded(matricesFog().withBindGroupLayout(BindGroupLayouts.LIGHTING), "core/entity")
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0).withShaderDefine("EMISSIVE")
                .withVertexBinding(0, DefaultVertexFormat.ENTITY).withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withDepthStencilState(DepthStencilState.DEFAULT).buildSnippet();
    }

    public static RenderPipeline.Snippet eyes() {
        return RenderPipeline.builder().withShaderDefine("EMISSIVE").withShaderDefine("NO_OVERLAY")
                .withShaderDefine("NO_CARDINAL_LIGHTING").buildSnippet();
    }

    public static RenderPipeline.Snippet energySwirl() {
        return shaded(matricesFog(), "core/entity").withShaderDefine("ALPHA_CUTOUT", ALPHA_CUTOUT).withShaderDefine("EMISSIVE")
                .withShaderDefine("NO_OVERLAY").withShaderDefine("NO_CARDINAL_LIGHTING").withShaderDefine("APPLY_TEXTURE_MATRIX")
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0).withCull(false)
                .withVertexBinding(0, DefaultVertexFormat.ENTITY).withPrimitiveTopology(PrimitiveTopology.QUADS).buildSnippet();
    }

    public static RenderPipeline.Snippet oitEntity() {
        return shaded(RenderPipeline.builder(), "core/entity").withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.FOG).withBindGroupLayout(BindGroupLayouts.LIGHTING)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0).withVertexBinding(0, DefaultVertexFormat.ENTITY)
                .withPrimitiveTopology(PrimitiveTopology.QUADS).withDepthStencilState(testOnlyDepth())
                .withShaderDefine("ALPHA_CUTOUT", ALPHA_CUTOUT).buildSnippet();
    }

    public static RenderPipeline.Snippet lines() {
        return linesBase(matricesFog()).withDepthStencilState(DepthStencilState.DEFAULT).buildSnippet();
    }

    public static RenderPipeline.Snippet oitLines() {
        return linesBase(RenderPipeline.builder().withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.FOG)).buildSnippet();
    }

    public static RenderPipeline.Snippet particle() {
        return shaded(matricesFog(), "core/particle").withBindGroupLayout(BindGroupLayouts.SAMPLER0_SAMPLER2)
                .withVertexBinding(0, DefaultVertexFormat.PARTICLE).withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withDepthStencilState(DepthStencilState.DEFAULT).buildSnippet();
    }

    public static RenderPipeline.Snippet oitParticle() {
        return shaded(RenderPipeline.builder(), "core/particle").withBindGroupLayout(BindGroupLayouts.SAMPLER0_SAMPLER2)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS).withBindGroupLayout(BindGroupLayouts.FOG)
                .withVertexBinding(0, DefaultVertexFormat.PARTICLE).withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withDepthStencilState(testOnlyDepth()).buildSnippet();
    }

    public static RenderPipeline.Snippet worldText() {
        // 26.3's text shader fogged and lit all world text; 26.4's does so only under this define.
        return shaded(globalsWithTransforms(), "core/text").withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withDepthStencilState(DepthStencilState.DEFAULT).withBindGroupLayout(BindGroupLayouts.FOG)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER2).withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_LIGHTMAP_COLOR)
                .withPrimitiveTopology(PrimitiveTopology.QUADS).withShaderDefine("AFFECTED_BY_FOG_AND_LIGHT").buildSnippet();
    }

    public static RenderPipeline.Snippet gui() {
        return shaded(globalsWithTransforms(), "core/gui").withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR).withPrimitiveTopology(PrimitiveTopology.QUADS).buildSnippet();
    }

    public static RenderPipeline.Snippet guiTextured() {
        return shaded(globalsWithTransforms(), "core/position_tex_color").withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR).withPrimitiveTopology(PrimitiveTopology.QUADS).buildSnippet();
    }

    public static RenderPipeline.Snippet debugFilled() {
        return shaded(globalsWithTransforms(), "core/position_color").withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR).withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withDepthStencilState(testOnlyDepth()).withCull(false).buildSnippet();
    }

    public static RenderPipeline.Snippet oitDebugFilled() {
        return shaded(RenderPipeline.builder().withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS), "core/position_color")
                .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR).withPrimitiveTopology(PrimitiveTopology.QUADS).withCull(false)
                .buildSnippet();
    }

    public static RenderPipeline.Snippet genericBlocks() {
        return genericBlocksBase().buildSnippet();
    }

    public static RenderPipeline.Snippet terrain() {
        return shaded(genericBlocksBase().withBindGroupLayout(BindGroupLayouts.SAMPLER2).withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.CHUNK_SECTION).withBindGroupLayout(BindGroupLayouts.TERRAIN_INFO), "core/terrain")
                .buildSnippet();
    }

    public static RenderPipeline.Snippet beaconBeam() {
        return shaded(matricesFog(), "core/rendertype_beacon_beam").withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withVertexBinding(0, DefaultVertexFormat.BLOCK).withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withDepthStencilState(DepthStencilState.DEFAULT).buildSnippet();
    }

    // The globals, projection, transforms and fog uniforms most world pipelines start from.
    private static RenderPipeline.Builder matricesFog() {
        return globalsWithTransforms().withBindGroupLayout(BindGroupLayouts.FOG);
    }

    private static RenderPipeline.Builder globalsWithTransforms() {
        return RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET).withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS);
    }

    private static RenderPipeline.Builder entityBase() {
        return shaded(matricesFog(), "core/entity").withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withVertexBinding(0, DefaultVertexFormat.ENTITY).withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withDepthStencilState(DepthStencilState.DEFAULT);
    }

    private static RenderPipeline.Builder linesBase(RenderPipeline.Builder uniforms) {
        VertexFormat format = DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH;
        return shaded(uniforms, "core/rendertype_lines").withCull(false).withVertexBinding(0, format)
                .withPrimitiveTopology(PrimitiveTopology.LINES);
    }

    private static RenderPipeline.Builder genericBlocksBase() {
        return RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET).withBindGroupLayout(BindGroupLayouts.FOG)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0).withVertexBinding(0, DefaultVertexFormat.BLOCK)
                .withPrimitiveTopology(PrimitiveTopology.QUADS).withDepthStencilState(DepthStencilState.DEFAULT);
    }

    private static RenderPipeline.Builder shaded(RenderPipeline.Builder builder, String shader) {
        return builder.withVertexShader(shader).withFragmentShader(shader);
    }

    // Depth tested against the reversed depth buffer, left unwritten.
    private static DepthStencilState testOnlyDepth() {
        return new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false);
    }
}
