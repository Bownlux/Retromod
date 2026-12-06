/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.fabricmc.fabric.api.object.builder.v1.entity;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityDimensions;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.registry.RegistryKey;

import java.util.function.Supplier;

/** Fabric API 1.21.2's old entity type builder, which builds from a key. A compile-time stand-in, never packaged. */
public class FabricEntityTypeBuilder<T extends Entity> {

    public static <T extends MobEntity> Mob<T> createMob() {
        throw new UnsupportedOperationException();
    }

    public EntityType<T> build(RegistryKey<EntityType<?>> key) {
        throw new UnsupportedOperationException();
    }

    public static class Living<T extends LivingEntity> extends FabricEntityTypeBuilder<T> {
        @Override
        public EntityType<T> build(RegistryKey<EntityType<?>> key) {
            throw new UnsupportedOperationException();
        }
    }

    public static class Mob<T extends MobEntity> extends Living<T> {
        public Mob<T> spawnGroup(SpawnGroup group) {
            throw new UnsupportedOperationException();
        }

        public <N extends T> Mob<N> entityFactory(EntityType.EntityFactory<N> factory) {
            throw new UnsupportedOperationException();
        }

        public Mob<T> dimensions(EntityDimensions dimensions) {
            throw new UnsupportedOperationException();
        }

        public Mob<T> defaultAttributes(Supplier<DefaultAttributeContainer.Builder> attributes) {
            throw new UnsupportedOperationException();
        }

        @Override
        public EntityType<T> build(RegistryKey<EntityType<?>> key) {
            throw new UnsupportedOperationException();
        }
    }
}
