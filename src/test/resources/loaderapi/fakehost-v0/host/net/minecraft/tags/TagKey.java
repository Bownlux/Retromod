/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.minecraft.tags;

import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;

public record TagKey<T>(ResourceKey<?> registry, Identifier location) {
    public static <T> TagKey<T> create(ResourceKey<?> registry, Identifier location) {
        return new TagKey<>(registry, location);
    }
}
