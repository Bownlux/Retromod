/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.minecraft.tags;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;

public final class BlockTags {
    public static final TagKey<Object> NEEDS_STONE_TOOL = vanilla("needs_stone_tool");
    public static final TagKey<Object> NEEDS_IRON_TOOL = vanilla("needs_iron_tool");
    public static final TagKey<Object> NEEDS_DIAMOND_TOOL = vanilla("needs_diamond_tool");

    private BlockTags() {}

    private static TagKey<Object> vanilla(String path) {
        return TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath("minecraft", path));
    }
}
