/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin.runtime;

import com.retromod.shim.common.embedded.LegacyLog;

import java.lang.reflect.Method;

/** Reads the frustums Minecraft 26.1 moved from the level renderer to the camera, for accessors written against the renderer. */
public final class CameraFrustumBridge {
    private CameraFrustumBridge() {}

    /** The frustum a debug capture froze, or null when none is captured, as {@code LevelRenderer.capturedFrustum} was. */
    public static Object capturedFrustum(Object levelRenderer) {
        return frustum(levelRenderer, "getCapturedFrustum");
    }

    /** The frustum the game culls with this frame, as {@code LevelRenderer.cullingFrustum} was. */
    public static Object cullingFrustum(Object levelRenderer) {
        return frustum(levelRenderer, "getCullFrustum");
    }

    private static Object frustum(Object levelRenderer, String getter) {
        try {
            Object camera = mainCamera(levelRenderer.getClass().getClassLoader());
            return camera == null ? null : camera.getClass().getMethod(getter).invoke(camera);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            // Every caller already handles a renderer without a frustum, so null keeps the game running.
            LegacyLog.warnOnce("CameraFrustumBridge." + getter, "Could not read the camera frustum (" + failure
                    + "), so a mod that reads LevelRenderer's frustum sees none.");
            return null;
        }
    }

    /** The game renderer's main camera, read through the client instance the level renderer belongs to. */
    private static Object mainCamera(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> minecraft = Class.forName("net.minecraft.client.Minecraft", false, loader);
        Object client = minecraft.getMethod("getInstance").invoke(null);
        Object gameRenderer = client == null ? null : minecraft.getField("gameRenderer").get(client);
        if (gameRenderer == null) return null;
        // 26.2 renamed getMainCamera() to mainCamera().
        for (String name : new String[] {"mainCamera", "getMainCamera"}) {
            Method method;
            try {
                method = gameRenderer.getClass().getMethod(name);
            } catch (NoSuchMethodException next) {
                continue;
            }
            return method.invoke(gameRenderer);
        }
        throw new NoSuchMethodException("GameRenderer.mainCamera()");
    }
}
