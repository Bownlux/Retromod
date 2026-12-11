/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.minecraft.core;

import net.minecraft.tags.TagKey;

public interface Holder<T> {
    boolean is(TagKey<T> tag);
}
