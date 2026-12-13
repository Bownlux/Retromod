/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.gui;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.font.GlyphRenderTypes;
import net.minecraft.client.gui.font.TextRenderable;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.Identifier;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;

/** The 26.3 GUI pipelines and draw calls on 26.4, which draws GUI quads through a GuiPipeline instead of a RenderPipeline. */
public final class LegacyGuiPipelines {

    // A mod's own pipeline gets one wrapper, so its sort key stays the same from frame to frame.
    private static final Map<RenderPipeline, GuiPipeline> WRAPPED = Collections.synchronizedMap(new IdentityHashMap<>());

    private LegacyGuiPipelines() {}

    // The old RenderPipelines.GUI_* constants, read when used because a GuiPipeline resolves its pipeline lazily.
    public static RenderPipeline gui() { return GuiPipeline.DEFAULT.pipeline(); }
    public static RenderPipeline guiInvert() { return GuiPipeline.INVERT.pipeline(); }
    public static RenderPipeline guiTextHighlight() { return GuiPipeline.TEXT_HIGHLIGHT.pipeline(); }
    public static RenderPipeline guiTextured() { return GuiPipeline.TEXTURED.pipeline(); }
    public static RenderPipeline guiTexturedPremultipliedAlpha() { return GuiPipeline.TEXTURED_PREMULTIPLIED_ALPHA.pipeline(); }
    public static RenderPipeline guiOpaqueTexturedBackground() { return GuiPipeline.OPAQUE_TEXTURED_BACKGROUND.pipeline(); }
    public static RenderPipeline guiNauseaOverlay() { return GuiPipeline.NAUSEA_OVERLAY.pipeline(); }
    public static RenderPipeline guiText() { return GuiPipeline.TEXT.pipeline(); }
    public static RenderPipeline guiTextGrayscale() { return GuiPipeline.TEXT_GRAYSCALE.pipeline(); }

    /** The GuiPipeline that draws {@code pipeline}: the host's own for a vanilla GUI pipeline, else a wrapper. */
    public static GuiPipeline of(RenderPipeline pipeline) {
        GuiPipeline[] known = {GuiPipeline.TEXTURED, GuiPipeline.DEFAULT, GuiPipeline.TEXT, GuiPipeline.TEXTURED_PREMULTIPLIED_ALPHA,
                GuiPipeline.INVERT, GuiPipeline.TEXT_HIGHLIGHT, GuiPipeline.OPAQUE_TEXTURED_BACKGROUND,
                GuiPipeline.NAUSEA_OVERLAY, GuiPipeline.TEXT_GRAYSCALE};
        for (GuiPipeline gui : known) {
            if (gui.pipeline() == pipeline) return gui;
        }
        return WRAPPED.computeIfAbsent(pipeline, own -> GuiPipeline.of(() -> own));
    }

    /** {@code renderable.guiPipeline()} as 26.3 returned it, the pipeline itself rather than 26.4's GUI wrapper. */
    public static RenderPipeline guiPipeline(TextRenderable renderable) {
        return renderable.guiPipeline().pipeline();
    }

    /** {@code types.guiPipeline()} as 26.3 returned it. */
    public static RenderPipeline guiPipeline(GlyphRenderTypes types) {
        return types.guiPipeline().pipeline();
    }

    public static void blit(GuiGraphicsExtractor g, RenderPipeline p, Identifier t, int a, int b, float c, float d, int e, int f,
            int h, int i) {
        g.blit(of(p), t, a, b, c, d, e, f, h, i);
    }

    public static void blit(GuiGraphicsExtractor g, RenderPipeline p, Identifier t, int a, int b, float c, float d, int e, int f,
            int h, int i, int j) {
        g.blit(of(p), t, a, b, c, d, e, f, h, i, j);
    }

    public static void blit(GuiGraphicsExtractor g, RenderPipeline p, Identifier t, int a, int b, float c, float d, int e, int f,
            int h, int i, int j, int k) {
        g.blit(of(p), t, a, b, c, d, e, f, h, i, j, k);
    }

    public static void blit(GuiGraphicsExtractor g, RenderPipeline p, Identifier t, int a, int b, float c, float d, int e, int f,
            int h, int i, int j, int k, int l) {
        g.blit(of(p), t, a, b, c, d, e, f, h, i, j, k, l);
    }

    public static void blitSprite(GuiGraphicsExtractor g, RenderPipeline p, TextureAtlasSprite s, int a, int b, int c, int d) {
        g.blitSprite(of(p), s, a, b, c, d);
    }

    public static void blitSprite(GuiGraphicsExtractor g, RenderPipeline p, TextureAtlasSprite s, int a, int b, int c, int d,
            int e) {
        g.blitSprite(of(p), s, a, b, c, d, e);
    }

    public static void blitSprite(GuiGraphicsExtractor g, RenderPipeline p, Identifier s, int a, int b, int c, int d) {
        g.blitSprite(of(p), s, a, b, c, d);
    }

    public static void blitSprite(GuiGraphicsExtractor g, RenderPipeline p, Identifier s, int a, int b, int c, int d, float e) {
        g.blitSprite(of(p), s, a, b, c, d, e);
    }

    public static void blitSprite(GuiGraphicsExtractor g, RenderPipeline p, Identifier s, int a, int b, int c, int d, int e) {
        g.blitSprite(of(p), s, a, b, c, d, e);
    }

    public static void blitSprite(GuiGraphicsExtractor g, RenderPipeline p, Identifier s, int a, int b, int c, int d, int e,
            int f, int h, int i) {
        g.blitSprite(of(p), s, a, b, c, d, e, f, h, i);
    }

    public static void blitSprite(GuiGraphicsExtractor g, RenderPipeline p, Identifier s, int a, int b, int c, int d, int e,
            int f, int h, int i, int j) {
        g.blitSprite(of(p), s, a, b, c, d, e, f, h, i, j);
    }

    public static void fill(GuiGraphicsExtractor g, RenderPipeline p, int a, int b, int c, int d, int e) {
        g.fill(of(p), a, b, c, d, e);
    }

    public static void fill(GuiGraphicsExtractor g, RenderPipeline p, TextureSetup setup, int a, int b, int c, int d) {
        g.fill(of(p), setup, a, b, c, d);
    }
}
