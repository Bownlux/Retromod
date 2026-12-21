/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.particle;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import java.lang.reflect.Method;
import java.util.function.Function;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.resources.Identifier;

/** 26.3's particle layer made from one pipeline, and its pipeline(), on 26.4, which asks a layer for a pipeline per transparency stage. */
public final class LegacyParticleLayers {

    private static volatile Method provider;

    private LegacyParticleLayers() {}

    /** {@code new Layer(translucent, atlas, pipeline)}, on 26.4's layer that asks for a pipeline per transparency stage. */
    public static SingleQuadParticle.Layer layer(boolean translucent, Identifier atlas, RenderPipeline pipeline) {
        // 26.3's layer drew plain draws (no stage) with its pipeline and had none for the transparency stages, which
        // 26.4 reports the same way 26.3 did.
        return new SingleQuadParticle.Layer(translucent, atlas, stage -> stage == null ? pipeline : null);
    }

    /** {@code layer.pipeline()}: the pipeline the layer draws plain draws with. */
    @SuppressWarnings("unchecked")
    public static RenderPipeline pipeline(SingleQuadParticle.Layer layer) {
        try {
            Method method = provider;
            if (method == null) provider = method = SingleQuadParticle.Layer.class.getMethod("pipelineProvider");
            return ((Function<Object, RenderPipeline>) method.invoke(layer)).apply(null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Retromod could not read the pipeline of particle layer " + layer, e);
        }
    }
}
