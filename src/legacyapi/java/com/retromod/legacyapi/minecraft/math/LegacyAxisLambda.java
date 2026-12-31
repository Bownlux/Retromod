/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.math;

import com.mojang.math.Axis;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/** An {@code Axis} made from an old rotation lambda, with the matrix rotations 26.3 made abstract. */
public final class LegacyAxisLambda implements Axis {

    /** The one method an {@code Axis} lambda implemented before 26.3. */
    @FunctionalInterface
    public interface Rotation {
        Quaternionf rotation(float angle);
    }

    private final Rotation rotation;

    private LegacyAxisLambda(Rotation rotation) {
        this.rotation = rotation;
    }

    /** What an old lambda's {@code invokedynamic} hands its rotation to. */
    public static Axis axis(Rotation rotation) {
        return new LegacyAxisLambda(rotation);
    }

    @Override
    public Quaternionf rotation(float angle) {
        return rotation.rotation(angle);
    }

    @Override
    public Matrix3f rotate(Matrix3f matrix, float angle) {
        return rotate(this, matrix, angle);
    }

    @Override
    public Matrix4f rotate(Matrix4f matrix, float angle) {
        return rotate(this, matrix, angle);
    }

    /** {@code axis.rotate(matrix, angle)} for any old axis: its rotation for the angle applied to the matrix, as 26.3's own axes turn it. */
    public static Matrix3f rotate(Axis axis, Matrix3f matrix, float angle) {
        return matrix.rotate(axis.rotation(angle));
    }

    /** The same for a 4x4 matrix. */
    public static Matrix4f rotate(Axis axis, Matrix4f matrix, float angle) {
        return matrix.rotate(axis.rotation(angle));
    }
}
