/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client;

import net.minecraft.client.OptionInstance;

/** 26.3's {@code OptionInstance.CycleableValueSet.ValueSetter} on 26.4, which removed it: how a cycle button stores a value. */
@FunctionalInterface
public interface LegacyOptionValueSetter<T> {

    void set(OptionInstance<T> option, T value);
}
