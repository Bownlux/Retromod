/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer.state.gui;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.retromod.legacyapi.minecraft.client.gui.LegacyGuiPipelines;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.BlitRenderState;
import net.minecraft.client.renderer.state.gui.ColoredRectangleRenderState;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.client.renderer.state.gui.TiledBlitRenderState;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fc;

/** 26.3's GUI render states on 26.4, which builds them from a GuiPipeline where 26.3 took a RenderPipeline. */
public final class LegacyGuiRenderStates {

    private LegacyGuiRenderStates() {}

    public static BlitRenderState blit(RenderPipeline pipeline, TextureSetup textures, Matrix3x2f pose, int x0, int y0, int x1,
            int y1, float u0, float u1, float v0, float v1, int color, ScreenRectangle scissor) {
        return new BlitRenderState(LegacyGuiPipelines.of(pipeline), textures, pose, x0, y0, x1, y1, u0, u1, v0, v1, color, scissor);
    }

    public static BlitRenderState blit(RenderPipeline pipeline, TextureSetup textures, Matrix3x2fc pose, int x0, int y0, int x1,
            int y1, float u0, float u1, float v0, float v1, int color, ScreenRectangle scissor, ScreenRectangle bounds) {
        return new BlitRenderState(LegacyGuiPipelines.of(pipeline), textures, pose, x0, y0, x1, y1, u0, u1, v0, v1, color, scissor,
                bounds);
    }

    public static ColoredRectangleRenderState coloredRectangle(RenderPipeline pipeline, TextureSetup textures, Matrix3x2fc pose,
            int x0, int y0, int x1, int y1, int color0, int color1, ScreenRectangle scissor) {
        return new ColoredRectangleRenderState(LegacyGuiPipelines.of(pipeline), textures, pose, x0, y0, x1, y1, color0, color1,
                scissor);
    }

    public static ColoredRectangleRenderState coloredRectangle(RenderPipeline pipeline, TextureSetup textures, Matrix3x2fc pose,
            int x0, int y0, int x1, int y1, int color0, int color1, ScreenRectangle scissor, ScreenRectangle bounds) {
        return new ColoredRectangleRenderState(LegacyGuiPipelines.of(pipeline), textures, pose, x0, y0, x1, y1, color0, color1,
                scissor, bounds);
    }

    public static TiledBlitRenderState tiledBlit(RenderPipeline pipeline, TextureSetup textures, Matrix3x2f pose, int x0, int y0,
            int x1, int y1, int tileWidth, int tileHeight, float u0, float u1, float v0, float v1, int color,
            ScreenRectangle scissor) {
        return new TiledBlitRenderState(LegacyGuiPipelines.of(pipeline), textures, pose, x0, y0, x1, y1, tileWidth, tileHeight,
                u0, u1, v0, v1, color, scissor);
    }

    public static TiledBlitRenderState tiledBlit(RenderPipeline pipeline, TextureSetup textures, Matrix3x2f pose, int x0, int y0,
            int x1, int y1, int tileWidth, int tileHeight, float u0, float u1, float v0, float v1, int color,
            ScreenRectangle scissor, ScreenRectangle bounds) {
        return new TiledBlitRenderState(LegacyGuiPipelines.of(pipeline), textures, pose, x0, y0, x1, y1, tileWidth, tileHeight,
                u0, u1, v0, v1, color, scissor, bounds);
    }

    /** {@code state.pipeline()}: the render pipeline behind the GuiPipeline the state answers 26.4 with. */
    public static RenderPipeline pipeline(GuiElementRenderState state) {
        GuiPipeline gui = state.pipeline();
        return gui == null ? null : gui.pipeline();
    }
}
