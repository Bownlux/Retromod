/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.entity;

import com.mojang.serialization.Codec;
import java.util.Optional;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityProcessor;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntitySpawnRequest;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;

/** The 26.1 {@code EntityType} calls that took a spawn reason where 26.2 takes a spawn request. */
public final class LegacyEntitySpawnReasons {

    private LegacyEntitySpawnReasons() {}

    /** Old static {@code create(input, level, reason)}: the saved entity, loaded, or empty for a type the level cannot have. */
    public static Optional<Entity> create(ValueInput input, Level level, EntitySpawnReason reason) {
        // 26.1 refused only a type the level's features turn off. 26.2 also refuses a type that cannot exist in peaceful,
        // unless the request skips its checks, so the feature check is made here and the host's checks are skipped.
        // The id is read through a codec that never fails, so a bad id is reported once, when the host reads it.
        boolean enabled = input.read("id", Codec.PASSTHROUGH)
                .flatMap(id -> id.asString().result())
                .map(Identifier::tryParse)
                .flatMap(BuiltInRegistries.ENTITY_TYPE::getOptional)
                .map(type -> type.isEnabled(level.enabledFeatures()))
                .orElse(false);
        // An unknown or turned off type keeps the checks, so the host refuses it and logs it as 26.1 did.
        return EntityType.create(input, level, new EntitySpawnRequest(reason, enabled));
    }

    /** Old {@code loadEntityRecursive(tag, level, reason, processor)}: the saved entity and its passengers, loaded. */
    public static Entity loadEntityRecursive(CompoundTag tag, Level level, EntitySpawnReason reason, EntityProcessor processor) {
        // As in create above, only a type the level's features turn off is refused. The passengers share the request,
        // so a passenger of another type that the level turns off loads too, where 26.1 refused it.
        boolean enabled = tag.getString("id")
                .map(Identifier::tryParse)
                .flatMap(BuiltInRegistries.ENTITY_TYPE::getOptional)
                .map(type -> type.isEnabled(level.enabledFeatures()))
                .orElse(false);
        return EntityType.loadEntityRecursive(tag, level, new EntitySpawnRequest(reason, enabled), processor);
    }
}
