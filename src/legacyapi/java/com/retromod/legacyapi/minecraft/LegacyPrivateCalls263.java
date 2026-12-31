/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** Private Minecraft methods mods built for 26.2 or older reached through access wideners, called in the shape 26.3 gave them. */
public final class LegacyPrivateCalls263 {

    private static final String MINESHAFT = "net.minecraft.world.level.levelgen.structure.structures.MineshaftPieces";
    // A mod's widener names the old shape, so the retyped method stays private and is reached reflectively.
    private static volatile Method generateAndAddPiece;

    private LegacyPrivateCalls263() {}

    /** {@code MineshaftPieces.generateAndAddPiece(...)}: the builder 26.3 passes is the piece accessor a 26.2 caller passed. */
    public static Object generateAndAddPiece(Object piece, Object builder, Object random, int x, int y, int z, Object direction,
            int depth) {
        try {
            Method method = generateAndAddPiece;
            if (method == null) {
                method = findStatic(MINESHAFT, "generateAndAddPiece", 8);
                generateAndAddPiece = method;
            }
            return method.invoke(null, piece, builder, random, x, y, z, direction, depth);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error error) throw error;
            throw new IllegalStateException(cause);
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException("A mod built for 26.2 or older added a mineshaft piece, and Retromod could not find "
                    + "the 26.3 form of MineshaftPieces.generateAndAddPiece. Report this with the mod and the log.", e);
        }
    }

    // The one static method of that name taking this many arguments.
    private static Method findStatic(String owner, String name, int arguments) throws ReflectiveOperationException {
        Class<?> type = Class.forName(owner, false, LegacyPrivateCalls263.class.getClassLoader());
        for (Method method : type.getDeclaredMethods()) {
            if (method.getName().equals(name) && method.getParameterCount() == arguments && Modifier.isStatic(method.getModifiers())) {
                method.setAccessible(true);
                return method;
            }
        }
        throw new NoSuchMethodException(owner + "." + name);
    }
}
