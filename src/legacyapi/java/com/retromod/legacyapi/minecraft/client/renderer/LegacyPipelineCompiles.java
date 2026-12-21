/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.ShaderSource;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/** 26.3's {@code GpuDevice.compilePipeline(pipeline, shaders, executor)} on 26.4, which compiles through its pipeline builder. */
public final class LegacyPipelineCompiles {

    private LegacyPipelineCompiles() {}

    /** The pipeline compiles from the mod's shaders for the pass that sets it, as other old compiled pipelines do. */
    public static CompletableFuture<CompiledRenderPipeline.Pending> compilePipeline(GpuDevice device, RenderPipeline pipeline,
            ShaderSource shaders, Executor executor) {
        CompiledRenderPipeline.Pending pending =
                () -> LegacyRenderPasses.get(LegacyRenderPasses.pipelineCache(device, shaders), pipeline);
        return CompletableFuture.completedFuture(pending);
    }
}
