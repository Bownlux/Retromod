/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client;

import net.minecraft.resources.Identifier;

/** The 26.1 {@code Minecraft} font ids 26.2 removed; both fonts are still in the game's assets. */
public final class LegacyFonts {

    private static final Identifier UNIFORM = Identifier.withDefaultNamespace("uniform");
    private static final Identifier ALT = Identifier.withDefaultNamespace("alt");

    private LegacyFonts() {}

    /** Old {@code Minecraft.UNIFORM_FONT}: {@code minecraft:uniform}. */
    public static Identifier uniformFont() {
        return UNIFORM;
    }

    /** Old {@code Minecraft.ALT_FONT}: {@code minecraft:alt}. */
    public static Identifier altFont() {
        return ALT;
    }
}
