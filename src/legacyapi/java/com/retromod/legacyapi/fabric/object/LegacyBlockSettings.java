/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.object;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.level.storage.loot.LootTable;

import java.util.Optional;

/** Old FabricBlockSettings setters that 26.x block properties have no setter of the same shape for; it links on 26.1 and newer. */
public final class LegacyBlockSettings {

    private LegacyBlockSettings() {}

    /** {@code luminance(int)} and {@code lightLevel(int)}: one light level for every state. */
    public static Properties lightLevel(Properties properties, int level) {
        return properties.lightLevel(state -> level);
    }

    /** {@code collidable(boolean)}: blocks collide unless told otherwise, so only false changes anything. */
    public static Properties collidable(Properties properties, boolean collidable) {
        return collidable ? properties : properties.noCollision();
    }

    /** {@code breakByHand(boolean)}: a block that cannot be broken by hand needs the right tool for its drops. */
    public static Properties breakByHand(Properties properties, boolean breakByHand) {
        return breakByHand ? properties : properties.requiresCorrectToolForDrops();
    }

    /** {@code drops(Identifier)}: the loot table by id, which 26.x names by key. */
    public static Properties drops(Properties properties, Identifier lootTable) {
        return drops(properties, ResourceKey.create(Registries.LOOT_TABLE, lootTable));
    }

    /** {@code drops(ResourceKey)}: 26.x keeps the override as an optional key. */
    public static Properties drops(Properties properties, ResourceKey<LootTable> lootTable) {
        return properties.overrideLootTable(Optional.of(lootTable));
    }
}
