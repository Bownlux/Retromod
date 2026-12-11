/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer.oit;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.client.renderer.pipeline.RenderPipelines;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

/** 26.3's OitPipelineSet on 26.4: one pipeline per transparency stage, which a render setup now asks for by stage. */
public final class LegacyOitPipelineSet {

    private final Function<OitStage, RenderPipeline> pipelines;
    private final Map<OitStage, RenderPipeline> built = new EnumMap<>(OitStage.class);

    public LegacyOitPipelineSet(RenderPipeline depthBounds, RenderPipeline transmittance, RenderPipeline accumulate) {
        this(stage -> stage == OitStage.DEPTH_BOUNDS ? depthBounds : stage == OitStage.TRANSMITTANCE ? transmittance : accumulate);
        built.put(OitStage.DEPTH_BOUNDS, depthBounds);
        built.put(OitStage.TRANSMITTANCE, transmittance);
        built.put(OitStage.ACCUMULATE, accumulate);
    }

    private LegacyOitPipelineSet(Function<OitStage, RenderPipeline> pipelines) {
        this.pipelines = pipelines;
    }

    /** A set whose stages 26.4 builds on first use, such as a vanilla variant built for each stage. */
    public static LegacyOitPipelineSet of(Function<OitStage, RenderPipeline> pipelines) {
        return new LegacyOitPipelineSet(pipelines);
    }

    public RenderPipeline getPipeline(OitStage stage) {
        synchronized (built) {
            return built.computeIfAbsent(Objects.requireNonNull(stage, "stage"), pipelines);
        }
    }

    public RenderPipeline depthBoundsPipeline() { return getPipeline(OitStage.DEPTH_BOUNDS); }
    public RenderPipeline transmittancePipeline() { return getPipeline(OitStage.TRANSMITTANCE); }
    public RenderPipeline accumulatePipeline() { return getPipeline(OitStage.ACCUMULATE); }

    public static Builder builder(String locationSuffix, RenderPipeline.Builder base) {
        return new Builder(base.buildSnippet(), locationSuffix);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof LegacyOitPipelineSet set && depthBoundsPipeline() == set.depthBoundsPipeline()
                && transmittancePipeline() == set.transmittancePipeline() && accumulatePipeline() == set.accumulatePipeline();
    }

    @Override
    public int hashCode() {
        return Objects.hash(depthBoundsPipeline(), transmittancePipeline(), accumulatePipeline());
    }

    @Override
    public String toString() {
        return "OitPipelineSet[" + depthBoundsPipeline() + ", " + transmittancePipeline() + ", " + accumulatePipeline() + "]";
    }

    /** Builds each stage from the base snippet and that stage's 26.4 snippet, then the mod's modifier for the stage. */
    public static class Builder {
        private final RenderPipeline.Snippet base;
        private final String locationSuffix;
        private Optional<Consumer<RenderPipeline.Builder>> depthBounds = Optional.empty();
        private Optional<Consumer<RenderPipeline.Builder>> transmittance = Optional.empty();
        private Optional<Consumer<RenderPipeline.Builder>> accumulate = Optional.empty();

        public Builder(RenderPipeline.Snippet base, String locationSuffix) {
            this.base = base;
            this.locationSuffix = locationSuffix;
        }

        public Builder withDepthBoundsModifier(Consumer<RenderPipeline.Builder> modifier) {
            depthBounds = then(depthBounds, modifier);
            return this;
        }

        public Builder withTransmittanceModifier(Consumer<RenderPipeline.Builder> modifier) {
            transmittance = then(transmittance, modifier);
            return this;
        }

        public Builder withAccumulateModifier(Consumer<RenderPipeline.Builder> modifier) {
            accumulate = then(accumulate, modifier);
            return this;
        }

        /** Every stage draws without a depth test. */
        public Builder withoutDepthTest() {
            Consumer<RenderPipeline.Builder> noDepth = pipeline -> pipeline.withDepthStencilState(Optional.empty());
            return withDepthBoundsModifier(noDepth).withTransmittanceModifier(noDepth).withAccumulateModifier(noDepth);
        }

        public LegacyOitPipelineSet build() {
            return new LegacyOitPipelineSet(
                    stage(RenderPipelines.OIT_DEPTH_BOUNDS_SNIPPET, "oit_depth_bounds_", depthBounds),
                    stage(RenderPipelines.OIT_TRANSMITTANCE_SNIPPET, "oit_transmittance_", transmittance),
                    stage(RenderPipelines.OIT_ACCUMULATE_SNIPPET, "oit_accumulate_", accumulate));
        }

        private RenderPipeline stage(RenderPipeline.Snippet stageSnippet, String prefix,
                Optional<Consumer<RenderPipeline.Builder>> modifier) {
            RenderPipeline.Builder pipeline = RenderPipeline.builder(base, stageSnippet).withLocation("pipeline/" + prefix + locationSuffix);
            modifier.ifPresent(change -> change.accept(pipeline));
            return pipeline.build();
        }

        private static Optional<Consumer<RenderPipeline.Builder>> then(Optional<Consumer<RenderPipeline.Builder>> first,
                Consumer<RenderPipeline.Builder> next) {
            return Optional.of(first.map(earlier -> earlier.andThen(next)).orElse(next));
        }
    }
}
