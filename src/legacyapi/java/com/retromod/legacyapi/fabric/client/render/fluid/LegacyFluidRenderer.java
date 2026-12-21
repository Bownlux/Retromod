/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.client.render.fluid;

import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.FluidModel;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

/** Draws a fluid whose old handler names its textures only once they load, or draws it itself, on 26.x's fluid renderer. */
final class LegacyFluidRenderer implements FluidRenderHandler {

    // The renderer of the draw in progress, for an old handler's super.renderFluid.
    private static final ThreadLocal<FluidRenderer> CURRENT = new ThreadLocal<>();
    // Fabric API's default draw for an old handler's super.renderFluid, which has no registered handler at hand.
    private static final FluidRenderHandler HOST_DRAW = new HostDraw();

    private final Object handler;
    private volatile Object reloadedAtlas;

    LegacyFluidRenderer(Object handler) {
        this.handler = handler;
    }

    @Override
    public void renderFluid(FluidRenderer renderer, BlockPos pos, BlockAndTintGetter level, FluidRenderer.Output output,
            BlockState blockState, FluidState fluidState) {
        if (LegacyFluidRenders.hasOwnDraw(handler)) {
            // The old handler draws itself into the layer old fluids drew to; a failed draw leaves that layer untouched.
            FluidRenderer previous = CURRENT.get();
            CURRENT.set(renderer);
            try {
                VertexConsumer translucent = LegacyFluidOutputs.builder(output, ChunkSectionLayer.TRANSLUCENT, pos);
                if (LegacyFluidRenders.drawOwn(handler, pos, level, translucent, blockState, fluidState)) {
                    return;
                }
            } finally {
                CURRENT.set(previous);
            }
        }
        draw(renderer, level, pos, output, blockState, fluidState);
    }

    // The host's fluid geometry, with the stand-in textures swapped for the handler's own one quad at a time. Fabric API's
    // hook at the head of tesselate hands every call to the fluid's handler, which is this one, so a direct call would
    // come straight back here. Fabric's default renderFluid switches the hook off for the host's own draw.
    private void draw(FluidRenderer renderer, BlockAndTintGetter level, BlockPos pos, FluidRenderer.Output output, BlockState blockState,
            FluidState fluidState) {
        reloadOnce();
        TextureAtlasSprite[] own = LegacyFluidRenders.sprites(handler, level, pos, fluidState);
        TextureAtlasSprite[] standIn = own == null ? null : standInSprites(fluidState);
        if (standIn == null) {
            FluidRenderHandler.super.renderFluid(renderer, pos, level, output, blockState, fluidState);
            return;
        }
        SwappedSprites swapped = new SwappedSprites(output, pos, standIn, own);
        FluidRenderHandler.super.renderFluid(renderer, pos, level, swapped, blockState, fluidState);
        swapped.commit();
    }

    /** An old handler's {@code super.renderFluid(...)}: the host's geometry with that handler's textures, into its consumer. */
    static void renderDefault(Object handler, BlockPos pos, BlockAndTintGetter level, VertexConsumer consumer, BlockState blockState,
            FluidState fluidState) {
        FluidRenderer renderer = CURRENT.get();
        if (renderer == null || consumer == null) return;
        TextureAtlasSprite[] own = LegacyFluidRenders.sprites(handler, level, pos, fluidState);
        TextureAtlasSprite[] standIn = own == null ? null : standInSprites(fluidState);
        LegacyFluidQuads quads = new LegacyFluidQuads(consumer, standIn, standIn == null ? null : own);
        HOST_DRAW.renderFluid(renderer, pos, level, new IntoConsumer(quads), blockState, fluidState);
        quads.commit();
    }

    // Old handlers looked their sprites up when the block atlas reloaded; this asks once per atlas.
    private void reloadOnce() {
        TextureAtlas atlas;
        try {
            atlas = Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(TextureAtlas.LOCATION_BLOCKS);
        } catch (RuntimeException | LinkageError notLoaded) {
            return;
        }
        if (atlas == reloadedAtlas) return;
        synchronized (this) {
            if (atlas == reloadedAtlas) return;
            LegacyFluidRenders.reload(handler, atlas);
            reloadedAtlas = atlas;
        }
    }

    // The sprites of the stand-in model Retromod gave the fluid, which the host's geometry is drawn with.
    private static TextureAtlasSprite[] standInSprites(FluidState fluidState) {
        try {
            FluidModel model = Minecraft.getInstance().getModelManager().getFluidStateModelSet().get(fluidState);
            if (model == null) return null;
            return new TextureAtlasSprite[]{sprite(model.stillMaterial()), sprite(model.flowingMaterial()), sprite(model.overlayMaterial())};
        } catch (RuntimeException | LinkageError none) {
            return null;
        }
    }

    private static TextureAtlasSprite sprite(net.minecraft.client.resources.model.sprite.Material.Baked material) {
        return material == null ? null : material.sprite();
    }

    /** A handler with only Fabric API's default draw, which is the host's own geometry. */
    private static final class HostDraw implements FluidRenderHandler {}

    // Both outputs below are classes rather than lambdas: a lambda names one shape's method, and 26.4 changed it from
    // getBuilder to put. Each declares put without @Override, and from 26.4 on the JVM matches it by name and descriptor.

    /** The host's fluid geometry passed on with the stand-in textures swapped for the handler's own. */
    private static final class SwappedSprites implements FluidRenderer.Output {
        private final FluidRenderer.Output output;
        private final BlockPos pos;
        private final TextureAtlasSprite[] standIn;
        private final TextureAtlasSprite[] own;
        private final List<LegacyFluidQuads> buffers = new ArrayList<>(2);

        SwappedSprites(FluidRenderer.Output output, BlockPos pos, TextureAtlasSprite[] standIn, TextureAtlasSprite[] own) {
            this.output = output;
            this.pos = pos;
            this.standIn = standIn;
            this.own = own;
        }

        // Up to 26.3: one held buffer per layer, passed on once the host's draw is done.
        @Override
        public VertexConsumer getBuilder(ChunkSectionLayer layer) {
            LegacyFluidQuads quads = new LegacyFluidQuads(LegacyFluidOutputs.builder(output, layer, pos), standIn, own);
            buffers.add(quads);
            return quads;
        }

        // 26.4: each whole quad goes on at once, since the host's draw cannot stop partway through one.
        public void put(ChunkSectionLayer layer, float x, float y, float z, BakedQuad quad, int color, int shade, int light) {
            LegacyFluidOutputs.put(output, layer, x, y, z, LegacyFluidOutputs.swapSprites(quad, standIn, own), color, shade, light);
        }

        void commit() {
            for (LegacyFluidQuads quads : buffers) quads.commit();
        }
    }

    /** The host's fluid geometry drawn into one old consumer, whatever layer it is for. */
    private static final class IntoConsumer implements FluidRenderer.Output {
        private final LegacyFluidQuads quads;

        IntoConsumer(LegacyFluidQuads quads) {
            this.quads = quads;
        }

        @Override
        public VertexConsumer getBuilder(ChunkSectionLayer layer) {
            return quads;
        }

        public void put(ChunkSectionLayer layer, float x, float y, float z, BakedQuad quad, int color, int shade, int light) {
            LegacyFluidOutputs.writeQuad(quads, x, y, z, quad, color, shade, light);
        }
    }
}
