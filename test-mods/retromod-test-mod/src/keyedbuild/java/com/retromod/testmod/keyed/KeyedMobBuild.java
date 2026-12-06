/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.keyed;

import net.fabricmc.fabric.api.object.builder.v1.entity.FabricEntityTypeBuilder;
import net.minecraft.entity.EntityDimensions;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.Identifier;
import net.minecraft.world.World;

/** A mob registered as a mod built for 1.21.2 to 26.1 registers it: the old mob builder and its keyed build. */
public final class KeyedMobBuild {

    private KeyedMobBuild() {}

    /** Builds and registers the keyed critter under {@code id}. */
    public static EntityType<KeyedCritter> register(Identifier id) {
        RegistryKey<EntityType<?>> key = RegistryKey.of(RegistryKeys.ENTITY_TYPE, id);
        return Registry.register(Registries.ENTITY_TYPE, id, FabricEntityTypeBuilder.<KeyedCritter>createMob()
                .defaultAttributes(KeyedCritter::createAttributes)
                .spawnGroup(SpawnGroup.CREATURE)
                .entityFactory(KeyedCritter::new)
                .dimensions(EntityDimensions.fixed(0.6f, 0.6f))
                .build(key));
    }

    public static class KeyedCritter extends PathAwareEntity {
        public KeyedCritter(EntityType<? extends PathAwareEntity> type, World world) {
            super(type, world);
        }

        static DefaultAttributeContainer.Builder createAttributes() {
            return MobEntity.createMobAttributes().add(EntityAttributes.GENERIC_MAX_HEALTH, 9.0);
        }
    }
}
