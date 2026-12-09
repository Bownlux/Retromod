/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.gui;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;

/** An old screen's background calls on 1.20 and 1.20.1, whose screens draw a background only when asked. */
public final class LegacyPoseBackgrounds120 {

    private LegacyPoseBackgrounds120() {}

    /** {@code screen.renderBackground(pose)}. */
    public static void renderBackground(Object screen, PoseStack pose) {
        GuiGraphics graphics = LegacyPoseGraphics.begin(pose);
        ((Screen) screen).renderBackground(graphics);
        LegacyPoseGraphics.end(pose, graphics);
    }

    /** {@code screen.renderBackground(pose, offset)}; the host has no offset. */
    public static void renderBackground(Object screen, PoseStack pose, int offset) {
        renderBackground(screen, pose);
    }

    /** {@code screen.renderDirtBackground(offset)}, drawn into the frame the old render draws into. */
    public static void renderDirtBackground(Object screen, int offset) {
        PoseStack pose = LegacyPoseGraphics.currentPose();
        GuiGraphics graphics = LegacyPoseGraphics.begin(pose);
        ((Screen) screen).renderDirtBackground(graphics);
        LegacyPoseGraphics.end(pose, graphics);
    }
}
