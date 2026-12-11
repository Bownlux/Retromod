/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.gui;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.retromod.shim.common.embedded.LegacyLog;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipPositioner;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.metadata.gui.GuiSpriteScaling;
import net.minecraft.resources.Identifier;

/** The extractor's private draws and tooltip that mods open with an access widener, on 26.4's {@code GuiPipeline} forms. */
public final class LegacyGuiPrivateDraws {

    private static final Map<String, Method> METHODS = new ConcurrentHashMap<>();

    private LegacyGuiPrivateDraws() {}

    public static void blitNineSlicedSprite(GuiGraphicsExtractor g, RenderPipeline p, TextureAtlasSprite sprite,
            GuiSpriteScaling.NineSlice slice, int x, int y, int width, int height, int color) {
        call(g, "blitNineSlicedSprite", new Class<?>[] {GuiPipeline.class, TextureAtlasSprite.class,
                GuiSpriteScaling.NineSlice.class, int.class, int.class, int.class, int.class, int.class},
                LegacyGuiPipelines.of(p), sprite, slice, x, y, width, height, color);
    }

    public static void blitTiledSprite(GuiGraphicsExtractor g, RenderPipeline p, TextureAtlasSprite sprite, int x, int y,
            int width, int height, int u, int v, int tileWidth, int tileHeight, int spriteWidth, int spriteHeight, int color) {
        call(g, "blitTiledSprite", withPipeline(TextureAtlasSprite.class, 11), LegacyGuiPipelines.of(p), sprite,
                x, y, width, height, u, v, tileWidth, tileHeight, spriteWidth, spriteHeight, color);
    }

    public static void blitSprite(GuiGraphicsExtractor g, RenderPipeline p, TextureAtlasSprite sprite, int spriteWidth,
            int spriteHeight, int u, int v, int x, int y, int width, int height, int color) {
        call(g, "blitSprite", withPipeline(TextureAtlasSprite.class, 9), LegacyGuiPipelines.of(p), sprite,
                spriteWidth, spriteHeight, u, v, x, y, width, height, color);
    }

    public static void innerBlit(GuiGraphicsExtractor g, RenderPipeline p, Identifier texture, int x0, int x1, int y0,
            int y1, float u0, float u1, float v0, float v1, int color) {
        call(g, "innerBlit", new Class<?>[] {GuiPipeline.class, Identifier.class, int.class, int.class, int.class, int.class,
                float.class, float.class, float.class, float.class, int.class},
                LegacyGuiPipelines.of(p), texture, x0, x1, y0, y1, u0, u1, v0, v1, color);
    }

    public static void innerFill(GuiGraphicsExtractor g, RenderPipeline p, TextureSetup setup, int x0, int y0, int x1,
            int y1, int color, Integer secondColor) {
        call(g, "innerFill", new Class<?>[] {GuiPipeline.class, TextureSetup.class, int.class, int.class, int.class,
                int.class, int.class, Integer.class}, LegacyGuiPipelines.of(p), setup, x0, y0, x1, y1, color, secondColor);
    }

    /** 26.3's form ended in a title flag, which 26.4 counts as title lines: one line or none. */
    public static void setTooltipForNextFrameInternal(GuiGraphicsExtractor g, Font font, List<?> lines, int x, int y,
            ClientTooltipPositioner positioner, Identifier style, boolean focused, boolean title) {
        call(g, "setTooltipForNextFrameInternal", new Class<?>[] {Font.class, List.class, int.class, int.class,
                ClientTooltipPositioner.class, Identifier.class, boolean.class, int.class},
                font, lines, x, y, positioner, style, focused, title ? 1 : 0);
    }

    // A pipeline, one other parameter, then ints: the sprite draws' shape.
    private static Class<?>[] withPipeline(Class<?> second, int ints) {
        Class<?>[] types = new Class<?>[ints + 2];
        types[0] = GuiPipeline.class;
        types[1] = second;
        for (int i = 2; i < types.length; i++) types[i] = int.class;
        return types;
    }

    // These are private on the host; an old mod's access widener named their 26.3 forms, so they are reached here.
    private static void call(GuiGraphicsExtractor g, String name, Class<?>[] types, Object... args) {
        Method method = METHODS.computeIfAbsent(name + types.length, key -> find(name, types));
        if (method == null) return;
        try {
            method.invoke(g, args);
        } catch (InvocationTargetException failed) {
            Throwable cause = failed.getCause();
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error error) throw error;
            throw new IllegalStateException(cause);
        } catch (IllegalAccessException unreachable) {
            LegacyLog.warnOnce("gui draw " + name, "Retromod could not reach GuiGraphicsExtractor." + name
                    + ", so an old mod's draw is skipped: " + unreachable);
        }
    }

    private static Method find(String name, Class<?>[] types) {
        try {
            Method method = GuiGraphicsExtractor.class.getDeclaredMethod(name, types);
            method.setAccessible(true);
            return method;
        } catch (ReflectiveOperationException | RuntimeException missing) {
            LegacyLog.warnOnce("gui draw " + name, "This Minecraft version has no GuiGraphicsExtractor." + name
                    + " in the shape Retromod expects, so an old mod's draw is skipped.");
            return null;
        }
    }
}
