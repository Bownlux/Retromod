/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.util;

import net.minecraft.network.chat.Component;

/** Minecraft's old {@code OptionEnum}, which 1.21.11 removed, for a mod's own enum of option values. */
public interface OptionEnum {

    int getId();

    String getKey();

    /** The value's name, from its translation key. */
    default Component getCaption() {
        return Component.translatable(getKey());
    }
}
