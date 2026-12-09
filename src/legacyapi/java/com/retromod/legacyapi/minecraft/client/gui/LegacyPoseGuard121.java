/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.gui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;

/** The old GUI method guard on 1.21 and 1.21.1, where a failed old batch leaves its vertices in the shared tesselator. */
public final class LegacyPoseGuard121 {

    private LegacyPoseGuard121() {}

    /** The pose and the tint before the old method runs. */
    public static Object mark(PoseStack pose) {
        return LegacyPoseGraphics.mark(pose);
    }

    /** An old method that threw, which may have left vertices the game's next immediate draw would upload with its own. */
    public static void oldFailed(Object owner, String method, Throwable failure, PoseStack pose, Object mark) {
        // No game batch is open while an old GUI method runs, so this drops only what the old method left.
        Tesselator.getInstance().clear();
        LegacyPoseGraphics.oldFailed(owner, method, failure, pose, mark);
    }
}
