/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.screen;

/** Serves the internal creative tab hooks old mods reached into, where 26.x needs nothing done. */
public final class LegacyCreativeTabs {

    private LegacyCreativeTabs() {}

    /** {@code ItemGroupExtensions.fabric_expandArray()}: 1.18 and 1.19 grew the fixed tab array before a mod built a tab. */
    public static void expandArray(Object tab) {
        // Nothing to do: 26.x keeps tabs in a registry, so registering the tab is what places it.
    }
}
