/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.entity;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityType;

import java.util.Optional;

/** The {@code EntityType.by(tag)} lookup that later hosts removed. */
public final class LegacyEntityTypes {

    private LegacyEntityTypes() {}

    /** Old {@code EntityType.by(tag)}: the type a saved entity's {@code id} names, if the game has it. */
    public static Optional<EntityType<?>> by(CompoundTag tag) {
        Identifier key = Identifier.tryParse(tag.getStringOr("id", ""));
        return key == null ? Optional.empty() : BuiltInRegistries.ENTITY_TYPE.getOptional(key);
    }
}
