/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.render264;

/** Stands in for PoseStack: a fresh stack's last pose is the identity, at depth 0. */
public class FakePoseStack {
    private int depth;

    public FakePoseStack() {}

    public void pushPose() {
        depth++;
    }

    public Pose last() {
        return new Pose(depth);
    }

    /** Stands in for PoseStack.Pose, keeping how many pushes deep it was taken. */
    public static final class Pose {
        public final int depth;

        Pose(int depth) {
            this.depth = depth;
        }
    }
}
