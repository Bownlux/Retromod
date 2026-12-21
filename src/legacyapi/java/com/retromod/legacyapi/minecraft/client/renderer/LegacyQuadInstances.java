/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer;

import com.mojang.blaze3d.vertex.QuadInstance;

/** 26.3's per-vertex QuadInstance colors on 26.4, which keeps one color for the quad and a brightness for each vertex. */
public final class LegacyQuadInstances {

    // 26.4 draws a vertex as the quad's color with each color channel times brightness / 255, alpha kept.
    private static final int FULL = 255;

    private LegacyQuadInstances() {}

    /** {@code getColor(vertex)}: the color 26.4 draws that vertex with. */
    public static int getColor(QuadInstance quad, int vertex) {
        return scaled(quad.getColor(), quad.getBrightness(vertex));
    }

    /** {@code setColor(vertex, argb)}: 26.3 shaded each vertex with a gray, which is that vertex's brightness on 26.4. */
    public static void setColor(QuadInstance quad, int vertex, int argb) {
        quad.setBrightness(vertex, (short) brightest(argb));
    }

    /** {@code setColor(argb)}: 26.3 gave every vertex this color, so the brightness 26.4 keeps apart goes back to full. */
    public static void setColor(QuadInstance quad, int argb) {
        quad.setColor(argb);
        quad.setBrightness((short) FULL);
    }

    /** {@code multiplyColor(argb)}: every vertex's color times {@code argb}, which is the quad's one color times it. */
    public static void multiplyColor(QuadInstance quad, int argb) {
        quad.setColor(multiplied(quad.getColor(), argb));
    }

    /** {@code scaleColor(factor)}: every vertex's color channels times {@code factor}, which scales each brightness. */
    public static void scaleColor(QuadInstance quad, float factor) {
        quad.scaleBrightness(factor);
    }

    static int scaled(int argb, int brightness) {
        int red = (argb >>> 16 & 0xFF) * brightness / FULL;
        int green = (argb >>> 8 & 0xFF) * brightness / FULL;
        int blue = (argb & 0xFF) * brightness / FULL;
        return argb & 0xFF000000 | clamp(red) << 16 | clamp(green) << 8 | clamp(blue);
    }

    // A gray's channels are equal; for any other color the brightest channel stands for the shade and its hue is not kept.
    static int brightest(int argb) {
        return Math.max(argb >>> 16 & 0xFF, Math.max(argb >>> 8 & 0xFF, argb & 0xFF));
    }

    // Each channel of the two colors multiplied, alpha too, as 26.3's per-vertex multiply did.
    static int multiplied(int first, int second) {
        int alpha = (first >>> 24) * (second >>> 24) / FULL;
        int red = (first >>> 16 & 0xFF) * (second >>> 16 & 0xFF) / FULL;
        int green = (first >>> 8 & 0xFF) * (second >>> 8 & 0xFF) / FULL;
        int blue = (first & 0xFF) * (second & 0xFF) / FULL;
        return alpha << 24 | red << 16 | green << 8 | blue;
    }

    private static int clamp(int channel) {
        return Math.min(FULL, Math.max(0, channel));
    }
}
