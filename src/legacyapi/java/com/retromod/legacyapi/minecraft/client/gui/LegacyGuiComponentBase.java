/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.gui;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;

/** The base that old classes extending {@code GuiComponent} or {@code AbstractGui} get on 1.20 to 1.21.1; it keeps no instance state. */
public abstract class LegacyGuiComponentBase {

    // The old constants, which subclasses read through their own name. From 1.20.2 the host has no icons.png.
    public static final ResourceLocation BACKGROUND_LOCATION = ResourceLocation.tryParse("textures/gui/options_background.png");
    public static final ResourceLocation STATS_ICON_LOCATION = ResourceLocation.tryParse("textures/gui/container/stats_icons.png");
    public static final ResourceLocation GUI_ICONS_LOCATION = ResourceLocation.tryParse("textures/gui/icons.png");

    protected LegacyGuiComponentBase() {}

    public static void fill(PoseStack pose, int minX, int minY, int maxX, int maxY, int color) {
        LegacyPoseGraphics.fill(pose, minX, minY, maxX, maxY, color);
    }

    public static void drawCenteredString(PoseStack pose, Font font, String text, int x, int y, int color) {
        LegacyPoseGraphics.drawCenteredString(pose, font, text, x, y, color);
    }

    public static void drawCenteredString(PoseStack pose, Font font, Component text, int x, int y, int color) {
        LegacyPoseGraphics.drawCenteredString(pose, font, text, x, y, color);
    }

    public static void drawCenteredString(PoseStack pose, Font font, FormattedCharSequence text, int x, int y, int color) {
        LegacyPoseGraphics.drawCenteredString(pose, font, text, x, y, color);
    }

    public static void drawString(PoseStack pose, Font font, String text, int x, int y, int color) {
        LegacyPoseGraphics.drawString(pose, font, text, x, y, color);
    }

    public static void drawString(PoseStack pose, Font font, Component text, int x, int y, int color) {
        LegacyPoseGraphics.drawString(pose, font, text, x, y, color);
    }

    public static void drawString(PoseStack pose, Font font, FormattedCharSequence text, int x, int y, int color) {
        LegacyPoseGraphics.drawString(pose, font, text, x, y, color);
    }

    public static void blit(PoseStack pose, int x, int y, int z, float u, float v, int width, int height,
            int textureHeight, int textureWidth) {
        LegacyPoseGraphics.blit(pose, x, y, z, u, v, width, height, textureHeight, textureWidth);
    }

    public static void blit(PoseStack pose, int x, int y, int width, int height, float u, float v, int uWidth, int vHeight,
            int textureWidth, int textureHeight) {
        LegacyPoseGraphics.blit(pose, x, y, width, height, u, v, uWidth, vHeight, textureWidth, textureHeight);
    }

    public static void blit(PoseStack pose, int x, int y, float u, float v, int width, int height,
            int textureWidth, int textureHeight) {
        LegacyPoseGraphics.blit(pose, x, y, u, v, width, height, textureWidth, textureHeight);
    }

    public static void blit(PoseStack pose, int x, int y, int z, int width, int height, TextureAtlasSprite sprite) {
        LegacyPoseGraphics.blit(pose, x, y, z, width, height, sprite);
    }

    public void blit(PoseStack pose, int x, int y, int u, int v, int width, int height) {
        LegacyPoseGraphics.blitInstance(this, pose, x, y, u, v, width, height);
    }

    protected void fillGradient(PoseStack pose, int minX, int minY, int maxX, int maxY, int from, int to) {
        LegacyPoseGraphics.fillGradient(this, pose, minX, minY, maxX, maxY, from, to);
    }

    protected void hLine(PoseStack pose, int minX, int maxX, int y, int color) {
        LegacyPoseGraphics.hLine(this, pose, minX, maxX, y, color);
    }

    protected void vLine(PoseStack pose, int x, int minY, int maxY, int color) {
        LegacyPoseGraphics.vLine(this, pose, x, minY, maxY, color);
    }

    public int getBlitOffset() {
        return LegacyPoseGraphics.getBlitOffset(this);
    }

    public void setBlitOffset(int offset) {
        LegacyPoseGraphics.setBlitOffset(this, offset);
    }
}
