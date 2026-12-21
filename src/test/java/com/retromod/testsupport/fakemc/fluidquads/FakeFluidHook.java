/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.fluidquads;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** Stands in for Fabric API's hook at the head of FluidRenderer.tesselate, which hands each draw to the fluid's handler. */
public final class FakeFluidHook {
    // A section build reaches the handler once; a draw that keeps coming back would overflow the stack.
    private static final int MAX_DEPTH = 4;

    private static Object registered;
    private static int vanillaDefault;
    private static int depth;

    private FakeFluidHook() {}

    /** Registers the handler Fabric API finds for the fluid being drawn. */
    public static void register(Object handler) {
        registered = handler;
    }

    /** The hook: true when the registered handler drew, so the host's own draw is skipped, as the hook cancels it. */
    public static boolean handOff(Object renderer, Object level, Object pos, Object output, Object block, Object fluid) {
        // Fabric's default draw switches the hook off for the host's own geometry.
        if (registered == null || vanillaDefault > 0) return false;
        if (++depth > MAX_DEPTH) {
            depth = 0;
            throw new AssertionError("tesselate came back to the registered fluid handler " + MAX_DEPTH
                    + " times; the section build would overflow its stack");
        }
        try {
            renderFluid(registered).invoke(registered, renderer, pos, level, output, block, fluid);
        } catch (InvocationTargetException thrown) {
            throw rethrow(thrown.getCause());
        } catch (ReflectiveOperationException unreachable) {
            throw new AssertionError(unreachable);
        } finally {
            depth = Math.max(0, depth - 1);
        }
        return true;
    }

    /** Fabric API's default draw has started: the hook leaves tesselate to the host until it ends. */
    public static void enterVanillaDefault() {
        vanillaDefault++;
    }

    /** Fabric API's default draw has ended. */
    public static void exitVanillaDefault() {
        vanillaDefault--;
    }

    // The handler's 26.x renderFluid, which takes the renderer and its output.
    private static Method renderFluid(Object handler) {
        for (Method method : handler.getClass().getMethods()) {
            if (method.getName().equals("renderFluid") && method.getParameterCount() == 6) {
                method.setAccessible(true);
                return method;
            }
        }
        throw new AssertionError(handler.getClass().getName() + " has no 26.x renderFluid");
    }

    private static RuntimeException rethrow(Throwable failure) {
        if (failure instanceof RuntimeException runtime) return runtime;
        if (failure instanceof Error error) throw error;
        return new IllegalStateException(failure);
    }
}
