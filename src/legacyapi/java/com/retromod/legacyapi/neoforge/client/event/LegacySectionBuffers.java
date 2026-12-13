/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.client.event;

import com.mojang.blaze3d.vertex.SectionBufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.retromod.legacyapi.minecraft.client.renderer.block.LegacyFluidOutputs;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.neoforged.neoforge.client.event.AddSectionGeometryEvent;

/** NeoForge 26.3's section geometry buffer, a vertex consumer, on NeoForge 26.4's section builder, which takes whole quads. */
public final class LegacySectionBuffers {

    // One consumer per section and layer, so vertices a renderer writes across several calls still meet in their quad.
    private static final Map<AddSectionGeometryEvent.SectionRenderingContext, Map<ChunkSectionLayer, VertexConsumer>> BUFFERS =
            Collections.synchronizedMap(new WeakHashMap<>());

    private LegacySectionBuffers() {}

    /** {@code context.getOrCreateChunkBuffer(layer)}: a consumer that puts every four old vertices on the layer as one quad. */
    public static VertexConsumer getOrCreateChunkBuffer(AddSectionGeometryEvent.SectionRenderingContext context,
            ChunkSectionLayer layer) {
        Map<ChunkSectionLayer, VertexConsumer> layers = BUFFERS.computeIfAbsent(context,
                ignored -> Collections.synchronizedMap(new HashMap<>()));
        return layers.computeIfAbsent(layer,
                ignored -> LegacyFluidOutputs.getBuilder(new SectionOutput(context.getOrCreateChunkBuffer(layer)), layer));
    }

    /** Puts each finished quad on the section builder; the quad's corners are already relative to the section. */
    private static final class SectionOutput implements FluidRenderer.Output {
        private final SectionBufferBuilder section;

        SectionOutput(SectionBufferBuilder section) {
            this.section = section;
        }

        // 26.3's method, which 26.4's output no longer declares; the quad consumer never asks for it.
        @Override
        public VertexConsumer getBuilder(ChunkSectionLayer layer) {
            throw new UnsupportedOperationException("26.4 section outputs take whole quads");
        }

        @Override
        public void put(ChunkSectionLayer layer, float x, float y, float z, BakedQuad quad, int color, int shade, int light) {
            section.addFluidQuad(x, y, z, quad, color, shade, light);
        }
    }
}
