/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;

/** Minecraft 1.20.1's {@code RenderSystem.getModelViewStack()}, a PoseStack, which 1.20.5 turned into a Matrix4fStack. */
public final class LegacyModelView {

    // Old code pushed on one call and popped on a later one, so the render thread keeps one stack.
    private static final PoseStack RENDER_THREAD_STACK = new PoseStack();
    // The stack's first entry: while it is on top, nothing is pushed. Every host keeps that entry for the stack's life.
    private static final PoseStack.Pose BOTTOM = RENDER_THREAD_STACK.last();
    // Whether old code took the stack since its matrix last went back to the game's, so an apply alone changes nothing.
    private static boolean taken;

    private LegacyModelView() {}

    /**
     * A PoseStack that starts from the game's model-view matrix. Where the host still uploads the matrix in
     * {@code applyModelViewMatrix}, {@link LegacyModelViewUpload} writes the stack's top back on that call; on later
     * hosts changes stay in the stack.
     */
    public static PoseStack stack() {
        // Another thread gets a stack of its own, as the old one belonged to the render thread.
        if (!RenderSystem.isOnRenderThread()) return seeded(new PoseStack());
        taken = true;
        // Between frames nothing is pushed, so the stack takes up the game's current matrix again.
        return RENDER_THREAD_STACK.last() == BOTTOM ? seeded(RENDER_THREAD_STACK) : RENDER_THREAD_STACK;
    }

    /** Writes the stack's top into the game's model-view stack, as the old stack was the game's own. */
    public static void copyToGame() {
        if (!taken || !RenderSystem.isOnRenderThread()) return;
        RenderSystem.getModelViewStack().set(RENDER_THREAD_STACK.last().pose());
        // With nothing pushed the game's matrix now matches the stack, so the next apply has nothing of the mod's to write.
        if (RENDER_THREAD_STACK.last() == BOTTOM) taken = false;
    }

    private static PoseStack seeded(PoseStack stack) {
        stack.last().pose().set(RenderSystem.getModelViewStack());
        return stack;
    }
}
