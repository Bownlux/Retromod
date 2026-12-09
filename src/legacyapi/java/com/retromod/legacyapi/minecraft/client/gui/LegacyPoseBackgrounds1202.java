/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.gui;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;

/** An old screen's background calls on 1.20.2 to 1.21.1, whose screens draw their background in render. */
public final class LegacyPoseBackgrounds1202 {

    private LegacyPoseBackgrounds1202() {}

    /** {@code screen.renderBackground(pose)}: drawn here; the screen's own background method lets only such a call through. */
    public static void renderBackground(Object screen, PoseStack pose) {
        GuiGraphics graphics = LegacyPoseGraphics.begin(pose);
        LegacyPoseGraphics.beginExplicitBackground(screen);
        try {
            ((Screen) screen).renderBackground(graphics, LegacyPoseGraphics.mouseX(), LegacyPoseGraphics.mouseY(),
                    LegacyPoseGraphics.partialTick());
        } finally {
            LegacyPoseGraphics.endExplicitBackground(screen, graphics);
            LegacyPoseGraphics.end(pose, graphics);
        }
    }

    /** {@code screen.renderBackground(pose, offset)}; the host has no offset. */
    public static void renderBackground(Object screen, PoseStack pose, int offset) {
        renderBackground(screen, pose);
    }

    /** {@code screen.renderDirtBackground(offset)}: the host's own background, drawn here. */
    public static void renderDirtBackground(Object screen, int offset) {
        renderBackground(screen, LegacyPoseGraphics.currentPose());
    }
}
