/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.mixin.MixinRelocations;

/** Registers the methods 26.4 moved out from under old mixin hooks, so their hooks follow them into new mixins. */
final class LegacyMovedMethods264 {

    static final String OVERRIDES = "/retromod/mixin/moved-overrides-26.4.tsv";
    private static final String DISPATCHER = "Lcom/mojang/brigadier/CommandDispatcher;";
    private static final String CONTEXT = "Lnet/minecraft/commands/CommandBuildContext;";
    private static final String SELECTION = "Lnet/minecraft/commands/Commands$CommandSelection;";

    private LegacyMovedMethods264() {}

    static void register(RetromodTransformer t) {
        // Overrides 26.4 removed, so the superclass's method now runs for the old class too.
        MixinRelocations.registerSuperclassMoves(t, OVERRIDES);
        // EnchantCommand.register lost its build context. registerVanillaCommands calls it once, holding the context
        // that 26.3's Commands constructor passed on, so an old hook at its head runs at that call.
        MixinRelocations.registerCallerMove(t, "net/minecraft/server/commands/EnchantCommand", "register",
                "(" + DISPATCHER + CONTEXT + ")V", "(" + DISPATCHER + ")V",
                "net/minecraft/commands/Commands", "registerVanillaCommands", "(" + DISPATCHER + SELECTION + CONTEXT + ")V",
                0, MixinRelocations.CALLER_ARGUMENT + 2);
    }
}
