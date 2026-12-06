/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client;

import com.retromod.shim.common.embedded.LegacyLog;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/** Fabric API's old level render context matrices, read from the camera and its render state. */
public final class LegacyLevelContextMatrices {

    private LegacyLevelContextMatrices() {}

    /** The camera's view rotation, copied so old code cannot change the game's own matrix. */
    public static Matrix4f positionMatrix(Object context) {
        Object camera = field(call(context, "levelState"), "cameraRenderState");
        if (field(camera, "viewRotationMatrix") instanceof Matrix4fc view) return new Matrix4f(view);
        LegacyLog.warnOnce("level context position matrix", "An old mod read the position matrix of a level render context,"
                + " which this Minecraft version does not offer there, so it got an identity matrix. Report this line with the mod.");
        return new Matrix4f();
    }

    /** The 1.21.9 to 1.21.11 extraction context's {@code viewMatrix()}: the camera's view rotation, as that context passed it. */
    public static Matrix4fc viewMatrix(Object context) {
        Object camera = call(context, "camera");
        if (camera != null) {
            try {
                Method rotation = camera.getClass().getMethod("getViewRotationMatrix", Matrix4f.class);
                if (rotation.invoke(camera, new Matrix4f()) instanceof Matrix4f view) return view;
            } catch (ReflectiveOperationException | RuntimeException failure) {
                // the render state below holds the same rotation once the camera was extracted
            }
        }
        return positionMatrix(context);
    }

    /** The extraction context's {@code cullProjectionMatrix()}: the projection the camera culls with, which ignores view bobbing. */
    public static Matrix4fc cullProjectionMatrix(Object context) {
        Object camera = call(context, "camera");
        // The camera builds it in a private method, which a Fabric host lets a mod's class call.
        for (Class<?> type = camera == null ? null : camera.getClass(); type != null; type = type.getSuperclass()) {
            try {
                Method culling = type.getDeclaredMethod("createProjectionMatrixForCulling");
                culling.setAccessible(true);
                if (culling.invoke(camera) instanceof Matrix4f projection) return projection;
                break;
            } catch (NoSuchMethodException walkUp) {
                // a subclass of the camera; keep climbing
            } catch (ReflectiveOperationException | RuntimeException failure) {
                break;
            }
        }
        Object state = field(call(context, "levelState"), "cameraRenderState");
        if (field(state, "projectionMatrix") instanceof Matrix4fc projection) return new Matrix4f(projection);
        LegacyLog.warnOnce("level context cull projection", "An old mod read the culling projection of a level extraction context,"
                + " which this Minecraft version does not offer there, so it got an identity matrix. Report this line with the mod.");
        return new Matrix4f();
    }

    private static Object call(Object target, String name) {
        if (target == null) return null;
        try {
            Method method = target.getClass().getMethod(name);
            return method.invoke(target);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return null;
        }
    }

    private static Object field(Object target, String name) {
        if (target == null) return null;
        try {
            Field field = target.getClass().getField(name);
            return field.get(target);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return null;
        }
    }
}
