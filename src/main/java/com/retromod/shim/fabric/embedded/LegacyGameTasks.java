/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.fabric.embedded;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.concurrent.Executor;

/** An old channel mod's game-thread tasks, kept in Retromod's receiver guard when it runs and passed on unchanged without it. */
public final class LegacyGameTasks {

    // The guard's name before the embedder moves this class into a mod's own package. A string is never relocated.
    private static final String GUARD = "com.retromod.shim.api.fabric.embedded.RawChannels";
    private static final MethodHandle GUARD_TASK = findGuard();

    // The host's own executeIfPossible for each executor class: 26.x names it so, intermediary method_40000.
    private static final ClassValue<Method> EXECUTE_IF_POSSIBLE = new ClassValue<>() {
        @Override
        protected Method computeValue(Class<?> type) {
            return executeIfPossibleOf(type);
        }
    };

    private LegacyGameTasks() {}

    /** Old {@code execute(Runnable)} on the server, the client or their task loops. */
    public static void execute(Object executor, Runnable task) {
        ((Executor) executor).execute(guarded(task));
    }

    /** Old {@code executeIfPossible(Runnable)}, through the host's own method so its checks still run. */
    public static void executeIfPossible(Object executor, Runnable task) {
        Method method = EXECUTE_IF_POSSIBLE.get(executor.getClass());
        if (method == null) {
            execute(executor, task);
            return;
        }
        try {
            method.invoke(executor, guarded(task));
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error error) throw error;
            throw new IllegalStateException("executeIfPossible failed", cause);
        } catch (IllegalAccessException closed) {
            // The task has not run, so it queues as execute would queue it.
            execute(executor, task);
        }
    }

    /** {@code task} in Retromod's guard while an old receiver runs, or unchanged when Retromod is absent. */
    private static Runnable guarded(Runnable task) {
        if (GUARD_TASK == null) return task;
        try {
            return (Runnable) GUARD_TASK.invokeExact(task);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable checked) {
            throw new IllegalStateException("Retromod's channel guard failed", checked);
        }
    }

    /** Retromod's guard, found through this class's own loader, or null when Retromod is not installed. */
    private static MethodHandle findGuard() {
        try {
            Class<?> guard = Class.forName(GUARD, true, LegacyGameTasks.class.getClassLoader());
            return MethodHandles.publicLookup().findStatic(guard, "guardIfReceiving",
                    MethodType.methodType(Runnable.class, Runnable.class));
        } catch (ClassNotFoundException | NoSuchMethodException | IllegalAccessException | LinkageError absent) {
            return null;
        }
    }

    private static Method executeIfPossibleOf(Class<?> type) {
        for (String name : new String[] {"executeIfPossible", "method_40000"}) {
            try {
                Method method = type.getMethod(name, Runnable.class);
                // A public method that a package-private class declares needs opening before a call.
                method.trySetAccessible();
                return method;
            } catch (NoSuchMethodException other) {
                // The other name set.
            }
        }
        return null;
    }
}
