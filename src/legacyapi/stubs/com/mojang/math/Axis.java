// Compile-only stub of a 26.3 and newer host type for src/legacyapi; never packaged.
package com.mojang.math;

import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

public interface Axis {
    Quaternionf rotation(float angle);
    Matrix3f rotate(Matrix3f matrix, float angle);
    Matrix4f rotate(Matrix4f matrix, float angle);
}
