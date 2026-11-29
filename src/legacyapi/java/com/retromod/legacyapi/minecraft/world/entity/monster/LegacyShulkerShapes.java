/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.entity.monster;

import net.minecraft.core.Direction;
import net.minecraft.world.entity.monster.Shulker;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** The shulker lid boxes in the shapes older mods ask for, which a shulker box opening checks for room. */
public final class LegacyShulkerShapes {

    private LegacyShulkerShapes() {}

    /** {@code Shulker.getProgressAabb(scale, facing, progress)}: the box at the origin corner, as before. */
    public static AABB getProgressAabb(float scale, Direction facing, float progress) {
        return Shulker.getProgressAabb(scale, facing, progress, corner(scale));
    }

    /** {@code Shulker.getProgressDeltaAabb(scale, facing, from, to)}. */
    public static AABB getProgressDeltaAabb(float scale, Direction facing, float from, float to) {
        return Shulker.getProgressDeltaAabb(scale, facing, from, to, corner(scale));
    }

    /** 1.20.1's {@code Shulker.getProgressAabb(facing, progress)}, for a full-size box. */
    public static AABB getProgressAabb(Direction facing, float progress) {
        return getProgressAabb(1.0F, facing, progress);
    }

    /** 1.20.1's {@code Shulker.getProgressDeltaAabb(facing, from, to)}, for a full-size box. */
    public static AABB getProgressDeltaAabb(Direction facing, float from, float to) {
        return getProgressDeltaAabb(1.0F, facing, from, to);
    }

    // The host centers the box on a bottom-center position; the old box started at the origin corner.
    private static Vec3 corner(float scale) {
        return new Vec3(scale * 0.5, 0.0, scale * 0.5);
    }
}
