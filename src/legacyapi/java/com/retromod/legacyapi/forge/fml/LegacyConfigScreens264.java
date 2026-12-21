/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.forge.fml;

import java.util.function.BiFunction;
import java.util.function.Function;
import net.minecraftforge.client.ConfigScreenHandler;

/** Forge 26.3's {@code MinecraftForge.registerConfigScreen} on Forge 26.4, which files the factory through the mod's context. */
public final class LegacyConfigScreens264 {

    private LegacyConfigScreens264() {}

    /** {@code registerConfigScreen(factory)}: the screen factory of the mod FML has active, as Forge 26.3 filed it. */
    public static void registerConfigScreen(Function<?, ?> factory) {
        ConfigScreenHandler.ConfigScreenFactory.register(LegacyModContexts.get(), factory);
    }

    /** {@code registerConfigScreen(factory)}, the form that also takes the game. */
    public static void registerConfigScreen(BiFunction<?, ?, ?> factory) {
        ConfigScreenHandler.ConfigScreenFactory.register(LegacyModContexts.get(), factory);
    }
}
