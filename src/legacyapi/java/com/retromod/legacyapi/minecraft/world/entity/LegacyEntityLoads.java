/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.entity;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;

import java.util.function.Function;

/** The 1.21.1 {@code EntityType.loadEntityRecursive(tag, level, function)} on hosts whose load takes a spawn reason, 1.21.11 and 26.1. */
public final class LegacyEntityLoads {

    private LegacyEntityLoads() {}

    /** The entity the tag saves, with its passengers, each passed through {@code function}; null for a type the game lacks. */
    public static Entity loadEntityRecursive(CompoundTag tag, Level level, Function<Entity, Entity> function) {
        // Loaded as saved data, as the old method was, the way the game loads a player's held entities.
        return EntityType.loadEntityRecursive(tag, level, EntitySpawnReason.LOAD, function::apply);
    }
}
