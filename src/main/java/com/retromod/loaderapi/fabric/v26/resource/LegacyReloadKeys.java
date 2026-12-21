/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.resource;

import com.retromod.loaderapi.fabric.v26.HostLink;
import com.retromod.loaderapi.fabric.v26.HostLink.Member;

import java.lang.invoke.MethodHandle;

/** Serves the old resource reload listener ids 26.x removed, and the profiler old reload listeners still take. */
public final class LegacyReloadKeys {

    private static final String IDENTIFIER = "net/minecraft/resources/Identifier";
    static final Member WITH_DEFAULT_NAMESPACE = Member.staticMethod(IDENTIFIER, "withDefaultNamespace",
            "(Ljava/lang/String;)L" + IDENTIFIER + ";");
    static final Member INACTIVE_PROFILER = new Member("net/minecraft/util/profiling/InactiveProfiler", "INSTANCE",
            "Lnet/minecraft/util/profiling/InactiveProfiler;", true);

    private LegacyReloadKeys() {}

    // These ids name vanilla reload listeners old Fabric API ordered against. 26.x loads tags and loot tables
    // with the registries, before any reload listener, and 26.3 dropped the recipe and advancement ids too.
    // Fabric API skips an ordering against an id no listener has, so a listener that named one loads as before.

    /** Old {@code ResourceReloadListenerKeys.TAGS}. */
    public static Object tags() {
        return vanillaId("tags");
    }

    /** Old {@code ResourceReloadListenerKeys.LOOT_TABLES}. */
    public static Object lootTables() {
        return vanillaId("loot_tables");
    }

    /** Old {@code ResourceReloadListenerKeys.RECIPES} and {@code ResourceReloaderKeys.Server.RECIPES}. */
    public static Object recipes() {
        return vanillaId("recipes");
    }

    /** Old {@code ResourceReloadListenerKeys.ADVANCEMENTS} and {@code ResourceReloaderKeys.Server.ADVANCEMENTS}. */
    public static Object advancements() {
        return vanillaId("advancements");
    }

    /** Old {@code ResourceReloaderKeys.Client.BLOCK_RENDER_MANAGER}, a client reloader 26.1 removed. */
    public static Object blockRenderManager() {
        return vanillaId("block_render_manager");
    }

    /** The profiler a reload listener built before 1.21.2 is given, since 26.x reloads without one. */
    public static Object profiler(Object ignored) {
        // The inactive profiler accepts every call and records nothing.
        return call(HostLink.require(INACTIVE_PROFILER));
    }

    private static Object vanillaId(String path) {
        return call(HostLink.require(WITH_DEFAULT_NAMESPACE), path);
    }

    private static Object call(MethodHandle handle, Object... args) {
        try {
            return handle.asFixedArity().invokeWithArguments(args);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("A host call failed: " + handle, e);
        }
    }
}
