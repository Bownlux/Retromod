/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer;

import com.mojang.blaze3d.pipeline.PipelineCache;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.ShaderSource;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.util.ScissorState;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.resources.FileToIdConverter;
import org.joml.Vector4fc;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;

/** 26.3's render passes and compiled pipelines on 26.4, which compiles a pipeline for the layout of the pass that draws it. */
public final class LegacyRenderPasses {

    private static final String LAYOUT_NAME = "Retromod 26.3 render pass";
    // Layouts compare by their attachment formats, so one per format list shares the host's compiled pipelines.
    private static final Map<String, RenderPassLayout> LAYOUTS = new ConcurrentHashMap<>();
    // 26.4 draws render types without this scissor; it is kept so old reads and writes of it still work.
    private static final ScissorState RENDER_TYPE_SCISSOR = new ScissorState();

    private LegacyRenderPasses() {}

    public static RenderPass createRenderPass(CommandEncoder encoder, Supplier<String> label, GpuTextureView color,
            Optional<Vector4fc> clearColor) {
        return encoder.createRenderPass(label, layout(color, null), color, clearColor);
    }

    public static RenderPass createRenderPass(CommandEncoder encoder, Supplier<String> label, GpuTextureView color,
            Optional<Vector4fc> clearColor, GpuTextureView depth, OptionalDouble clearDepth) {
        return encoder.createRenderPass(label, layout(color, depth), color, clearColor, depth, clearDepth);
    }

    public static RenderPass createRenderPass(CommandEncoder encoder, Supplier<String> label, GpuTextureView color,
            Optional<Vector4fc> clearColor, GpuTextureView depth, OptionalDouble clearDepth, RenderPass.RenderArea area) {
        return encoder.createRenderPass(label, layout(color, depth), color, clearColor, depth, clearDepth, area);
    }

    /** The layout a 26.3 pass had without naming it: one subpass that writes the color texture and, if given, the depth texture. */
    public static RenderPassLayout layout(GpuTextureView color, GpuTextureView depth) {
        GpuFormat colorFormat = color.texture().getFormat();
        GpuFormat depthFormat = depth == null ? null : depth.texture().getFormat();
        return layout(depthFormat == null ? new GpuFormat[] {colorFormat} : new GpuFormat[] {colorFormat, depthFormat});
    }

    /** A one-subpass layout over these attachment formats, color formats first and at most one depth format. */
    public static RenderPassLayout layout(GpuFormat... formats) {
        StringBuilder key = new StringBuilder();
        for (GpuFormat format : formats) key.append(format).append('+');
        return LAYOUTS.computeIfAbsent(key.toString(), unused -> {
            GpuFormat[] more = new GpuFormat[formats.length - 1];
            System.arraycopy(formats, 1, more, 0, more.length);
            return RenderPassLayout.simple(LAYOUT_NAME, formats[0], more);
        });
    }

    /** 26.3's {@code RenderSystem.getCompiledPipeline(pipeline)}: the pipeline is compiled when a pass sets it, for that pass. */
    public static CompiledRenderPipeline getCompiledPipeline(RenderPipeline pipeline) {
        return new Pending(pipeline, subpass -> RenderSystem.getCompiledPipeline(pipeline, subpass));
    }

    /** 26.3 answered null for a pipeline that does not compile; the check compiles it for the main target's layout. */
    public static CompiledRenderPipeline getCompiledPipelineNullable(RenderPipeline pipeline) {
        if (RenderSystem.getCompiledPipelineNullable(pipeline, mainSubpass()) == null) return null;
        return new Pending(pipeline, subpass -> RenderSystem.getCompiledPipelineNullable(pipeline, subpass));
    }

    /** 26.3's {@code new PipelineCache(device, shaders)}; 26.4 compiles through the game's one pipeline builder. */
    public static PipelineCache pipelineCache(Object device, ShaderSource shaders) {
        return new PipelineCache(RenderSystem.getPipelineBuilder(), shaders);
    }

    /** 26.3's {@code cache.get(pipeline)}, compiled from that cache for the subpass of the pass that sets it. */
    public static CompiledRenderPipeline get(PipelineCache cache, RenderPipeline pipeline) {
        // Mods read null as a shader that failed to compile, so the check compiles it for the main target's layout first.
        if (cache.get(pipeline, mainSubpass()) == null) return null;
        return new Pending(pipeline, subpass -> cache.get(pipeline, subpass));
    }

    /** Sets a pipeline on a pass, compiling a 26.3-style pending one for the pass's active subpass first. */
    @SuppressWarnings("unchecked")
    public static void setPipeline(RenderPass pass, CompiledRenderPipeline pipeline) {
        // A pending pipeline from another mod's copy of this class is still a Function, so the check is not by class.
        if (pipeline instanceof Function<?, ?> pending && pipeline.getClass().getName().endsWith("LegacyRenderPasses$Pending")) {
            pipeline = ((Function<Object, CompiledRenderPipeline>) pending).apply(subpassOf(pass));
        }
        pass.setPipeline(pipeline);
    }

    // A mod's own 26.3 RenderPass implementation has no activeSubpass, so its passes use the main target's layout.
    private static RenderPassLayout.Subpass subpassOf(RenderPass pass) {
        try {
            return pass.activeSubpass();
        } catch (AbstractMethodError ownImplementation) {
            return mainSubpass();
        }
    }

    private static RenderPassLayout.Subpass mainSubpass() {
        return RenderPassLayouts.COLOR_DEPTH.subpass(0);
    }

    /** A compiled pipeline 26.3 code holds before it knows the pass; it compiles for a subpass when set on one. */
    public static final class Pending implements CompiledRenderPipeline, Function<Object, CompiledRenderPipeline> {
        private final RenderPipeline pipeline;
        private final Function<RenderPassLayout.Subpass, CompiledRenderPipeline> compiler;

        Pending(RenderPipeline pipeline, Function<RenderPassLayout.Subpass, CompiledRenderPipeline> compiler) {
            this.pipeline = pipeline;
            this.compiler = compiler;
        }

        @Override
        public CompiledRenderPipeline apply(Object subpass) {
            CompiledRenderPipeline compiled = compiler.apply((RenderPassLayout.Subpass) subpass);
            // 26.4 rejects a null pipeline without naming it, so a failed compile names the pipeline here.
            if (compiled == null) {
                throw new IllegalStateException("Retromod could not compile render pipeline " + pipeline.getLocation()
                        + " for the render pass that set it. The shader error is earlier in the log; report both with the Retromod version.");
            }
            return compiled;
        }

        @Override
        public boolean isClosed() {
            return false;
        }

        // The host's cache owns the compiled pipelines, so closing the pending handle frees nothing.
        @Override
        public void close() {}
    }

    /** 26.3's draw, which named its own vertex and index buffers; 26.4 sets buffers on the pass, so the draw carries them. */
    public static <T> RenderPass.Draw<T> draw(int slot, GpuBuffer vertexBuffer, GpuBuffer indexBuffer, IndexType indexType,
            int firstIndex, int indexCount, int baseVertex, BiConsumer<T, RenderPass.UniformUploader> uploader) {
        return new RenderPass.Draw<>(firstIndex, indexCount, baseVertex,
                new DrawBuffers<>(slot, vertexBuffer, indexBuffer, indexType, uploader));
    }

    public static <T> RenderPass.Draw<T> draw(int slot, GpuBuffer vertexBuffer, GpuBuffer indexBuffer, IndexType indexType,
            int firstIndex, int indexCount, int baseVertex) {
        return draw(slot, vertexBuffer, indexBuffer, indexType, firstIndex, indexCount, baseVertex, null);
    }

    /** 26.3's draw list: each draw binds its own buffers, or the list's index buffer when it named none, then draws. */
    public static <T> void drawMultipleIndexed(RenderPass pass, Collection<RenderPass.Draw<T>> draws, GpuBuffer indexBuffer,
            IndexType indexType, Collection<String> uniforms, T userData) {
        for (RenderPass.Draw<T> draw : draws) {
            if (draw.uniformUploaderConsumer() instanceof DrawBuffers<?> buffers) {
                pass.setVertexBuffer(buffers.slot, buffers.vertexBuffer.slice());
                boolean own = buffers.indexBuffer != null;
                pass.setIndexBuffer(own ? buffers.indexBuffer : indexBuffer, own ? buffers.indexType : indexType);
            } else if (indexBuffer != null) {
                pass.setIndexBuffer(indexBuffer, indexType);
            }
            pass.drawMultipleIndexed(List.of(draw), uniforms, userData);
        }
    }

    /** The uploader of a 26.3-style draw: it remembers the draw's buffers and passes uploads to the mod's own uploader. */
    public static final class DrawBuffers<T> implements BiConsumer<T, RenderPass.UniformUploader> {
        final int slot;
        final GpuBuffer vertexBuffer;
        final GpuBuffer indexBuffer;
        final IndexType indexType;
        private final BiConsumer<T, RenderPass.UniformUploader> uploader;

        DrawBuffers(int slot, GpuBuffer vertexBuffer, GpuBuffer indexBuffer, IndexType indexType,
                BiConsumer<T, RenderPass.UniformUploader> uploader) {
            this.slot = slot;
            this.vertexBuffer = vertexBuffer;
            this.indexBuffer = indexBuffer;
            this.indexType = indexType;
            this.uploader = uploader;
        }

        @Override
        public void accept(T userData, RenderPass.UniformUploader upload) {
            if (uploader != null) uploader.accept(userData, upload);
        }
    }

    /** 26.3's copy with a completion callback; 26.4 runs the callback as a fenced task once the GPU is past the copy. */
    public static void copyTextureToBuffer(CommandEncoder encoder, GpuTexture texture, GpuBuffer buffer, long offset,
            Runnable done, int mipLevel) {
        encoder.copyTextureToBuffer(texture, buffer, offset, mipLevel);
        RenderSystem.queueFencedTask(done);
    }

    public static void copyTextureToBuffer(CommandEncoder encoder, GpuTexture texture, GpuBuffer buffer, long offset,
            Runnable done, int mipLevel, int x, int y, int width, int height) {
        encoder.copyTextureToBuffer(texture, buffer, offset, mipLevel, x, y, width, height);
        RenderSystem.queueFencedTask(done);
    }

    /** 26.3's {@code encoder.writeToTexture(texture, image, mip, layer, x, y)}: the image now writes itself. */
    public static void writeToTexture(CommandEncoder encoder, GpuTexture texture, NativeImage image, int mipLevel,
            int depthOrLayer, int x, int y) {
        image.writeToGpuTexture(encoder, texture, mipLevel, depthOrLayer, x, y);
    }

    /** 26.3's {@code ShaderType.idConverter()}: shader files sit under {@code shaders/} with the type's extension. */
    public static FileToIdConverter idConverter(ShaderType type) {
        return new FileToIdConverter("shaders", type.getExtension());
    }

    /** 26.3's {@code DeviceLimits.maxColorAttachments()}, now one limit for every device. */
    public static int maxColorAttachments(Object limits) {
        return RenderPassLayout.MAX_COLOR_ATTACHMENTS;
    }

    public static void enableScissorForRenderTypeDraws(int x, int y, int width, int height) {
        RENDER_TYPE_SCISSOR.enable(x, y, width, height);
    }

    public static void disableScissorForRenderTypeDraws() {
        RENDER_TYPE_SCISSOR.disable();
    }

    public static ScissorState getScissorStateForRenderTypeDraws() {
        return RENDER_TYPE_SCISSOR;
    }
}
