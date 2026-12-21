/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.util;

/** The tag type constants Fabric API's {@code NbtType} dropped in 26.1. */
public final class LegacyNbtTypes {

    /** The old any-number type, which {@code CompoundTag.contains(key, type)} once accepted. */
    public static final int NUMBER = 99;

    private LegacyNbtTypes() {}
}
