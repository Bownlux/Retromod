/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.fluids;

import com.retromod.shim.common.embedded.LegacyLog;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.common.SoundAction;
import net.neoforged.neoforge.common.SoundActions;
import net.neoforged.neoforge.common.extensions.FluidPropertiesExtension;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import net.neoforged.neoforge.registries.DeferredHolder;

/** NeoForge 26.3's {@code BaseFlowingFluid}, built as a 26.4 fluid whose NeoForge settings come from its fluid type. */
public abstract class LegacyFlowingFluid extends BaseFlowingFluid {

    // The id 26.4 gives a fluid without a bucket.
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static final ResourceKey<Item> NO_BUCKET = ResourceKey.create((ResourceKey) Registries.ITEM, Identifier.withDefaultNamespace("air"));
    private static final MethodType OLD_BUCKET_GETTER = MethodType.methodType(Item.class);

    private final Properties properties;
    private final LegacyFluidType type;

    protected LegacyFlowingFluid(Properties properties) {
        super(properties.fluidProperties(), properties.block);
        this.properties = properties;
        this.type = properties.type();
        type.addFluid(self());
    }

    private Fluid self() {
        return (Fluid) (Object) this;
    }

    /** The fluid type this fluid was built from. */
    public LegacyFluidType getFluidType() {
        return type;
    }

    /** {@code getFlowing()}: 26.3's flowing form, which on 26.4 is a state of every fluid. */
    public Fluid getFlowing() {
        return properties.flowing.get();
    }

    /** {@code getSource()}: 26.3's source form. */
    public Fluid getSource() {
        return properties.still.get();
    }

    /** 26.4's bucket: the old bucket supplier's item, or the old item getter a subclass still declares. */
    public ResourceKey<Item> getBucket() {
        // The fluid's own constructor runs before this class has its properties.
        Properties old = properties;
        if (old == null) return NO_BUCKET;
        ResourceKey<Item> key = old.bucketKey();
        if (key == null) key = keyOf(old.bucket == null ? oldBucketGetter() : old.bucket.get());
        return key == null ? NO_BUCKET : key;
    }

    // A subclass written for 26.3 may still answer the bucket through getBucket(), returning the item.
    private Object oldBucketGetter() {
        try {
            MethodHandle getter = MethodHandles.lookup().findVirtual(getClass(), "getBucket", OLD_BUCKET_GETTER);
            return getter.invoke(this);
        } catch (NoSuchMethodException | IllegalAccessException absent) {
            return null;
        } catch (Throwable failed) {
            LegacyLog.warnOnce("old fluid bucket " + getClass().getName(), "An old fluid's bucket getter threw, so it has no"
                    + " bucket: " + failed);
            return null;
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static ResourceKey<Item> keyOf(Object item) {
        if (!(item instanceof Item value)) return null;
        Optional<ResourceKey<Item>> key = ((net.minecraft.core.Registry) BuiltInRegistries.ITEM).getResourceKey(value);
        return key.orElse(null);
    }

    protected boolean canConvertToSource(ServerLevel level) {
        // A server level is a level reader on the host.
        return type.canConvertToSource(self().defaultFluidState(), (LevelReader) (Object) level, BlockPos.ZERO);
    }

    protected int getSlopeFindDistance(LevelReader level) {
        return properties.slopeFindDistance;
    }

    protected int getDropOff(LevelReader level) {
        return properties.levelDecreasePerBlock;
    }

    public int getTickDelay(LevelReader level) {
        return properties.tickRate;
    }

    /** A 26.3 flowing subclass's state properties, without the ones 26.4's fluid already has. */
    public static StateDefinition.Builder<?, ?> addMissing(StateDefinition.Builder<?, ?> builder, Property<?>[] properties) {
        for (Property<?> property : properties) {
            try {
                builder.add(property);
            } catch (IllegalArgumentException duplicate) {
                // The old flowing form added the level property itself; 26.4's fluid has it already, so it is left out.
            }
        }
        return builder;
    }

    /** 26.3's source form of an old fluid. */
    public static class Source extends LegacyFlowingFluid {
        public Source(Properties properties) {
            super(properties);
        }
    }

    /** 26.3's flowing form of an old fluid; on 26.4 it is a second fluid of the same kind that the world does not place. */
    public static class Flowing extends LegacyFlowingFluid {
        public Flowing(Properties properties) {
            super(properties);
        }
    }

    /** NeoForge 26.3's {@code BaseFlowingFluid.Properties}, with its defaults. */
    public static class Properties {

        private final Supplier<?> fluidType;
        private final Supplier<? extends Fluid> still;
        private final Supplier<? extends Fluid> flowing;
        private Supplier<?> bucket;
        private Supplier<?> block;
        private int slopeFindDistance = 4;
        private int levelDecreasePerBlock = 1;
        private float explosionResistance = 1.0F;
        private int tickRate = 5;
        private LegacyFluidType resolvedType;

        public Properties(Supplier<?> fluidType, Supplier<? extends Fluid> still, Supplier<? extends Fluid> flowing) {
            this.fluidType = fluidType;
            this.still = still;
            this.flowing = flowing;
        }

        public Properties bucket(Supplier<?> bucket) {
            this.bucket = bucket;
            return this;
        }

        public Properties block(Supplier<?> block) {
            this.block = block;
            return this;
        }

        public Properties slopeFindDistance(int slopeFindDistance) {
            this.slopeFindDistance = slopeFindDistance;
            return this;
        }

        public Properties levelDecreasePerBlock(int levelDecreasePerBlock) {
            this.levelDecreasePerBlock = levelDecreasePerBlock;
            return this;
        }

        public Properties explosionResistance(float explosionResistance) {
            this.explosionResistance = explosionResistance;
            return this;
        }

        public Properties tickRate(int tickRate) {
            this.tickRate = tickRate;
            return this;
        }

        // The type is built on first use, so it exists when the fluids are, though 26.4 fills fluids before any mod registry.
        synchronized LegacyFluidType type() {
            if (resolvedType == null) {
                Object value = null;
                try {
                    value = fluidType == null ? null : fluidType.get();
                } catch (RuntimeException unbound) {
                    LegacyLog.warn("An old fluid's fluid type could not be read, so it uses the default fluid settings: " + unbound);
                }
                resolvedType = value instanceof LegacyFluidType legacy ? legacy
                        : new LegacyFluidType(LegacyFluidType.Properties.create());
            }
            return resolvedType;
        }

        // A register's holder knows its id before the item exists; 26.4 fills fluids before items.
        @SuppressWarnings("unchecked")
        ResourceKey<Item> bucketKey() {
            return bucket instanceof DeferredHolder<?, ?> holder ? (ResourceKey<Item>) (Object) holder.key() : null;
        }

        /** The 26.4 fluid settings: the vanilla ones from these properties, NeoForge's from the fluid type. */
        Fluid.Properties fluidProperties() {
            LegacyFluidType type = type();
            LegacyFluidType.Properties values = type.properties();
            Fluid.Properties settings = Fluid.Properties.of();
            ResourceKey<Item> bucketKey = bucketKey();
            if (bucketKey != null) settings.bucketItem(bucketKey);
            settings.explosionResistance(explosionResistance);
            settings.fallDistanceMultiplier(values.fallDistanceModifier);
            SoundEvent fill = type.getSound(LegacyFluidTypes.bucketFill());
            if (fill != null) settings.soundEvent(fill);
            // The type's getters run here, so a subclass that overrides one is read once, as the fluid is built.
            FluidPropertiesExtension neo = (FluidPropertiesExtension) (Object) settings;
            String descriptionId = type.getDescriptionId();
            if (descriptionId != null && !descriptionId.equals("fluid_type.unregistered")) neo.descriptionId(descriptionId);
            neo.canPushEntity(values.canPushEntity);
            neo.canDrown(values.canDrown);
            neo.canExtinguish(values.canExtinguish);
            neo.supportsBoating(values.supportsBoating);
            neo.pathType(values.pathType);
            neo.adjacentPathType(values.adjacentPathType);
            neo.canHydrate(values.canHydrate);
            neo.lightEmission(type.getLightLevel());
            neo.rarity(type.getRarity());
            for (SoundAction action : List.of(SoundActions.BUCKET_EMPTY, SoundActions.FLUID_VAPORIZE)) {
                SoundEvent sound = type.getSound(action);
                if (sound != null) neo.sound(action, sound);
            }
            if (values.dripParticle != null && values.dripCauldron != null) {
                neo.dripstoneTransfer(values.dripChance, values.dripParticle, () -> values.dripCauldron, values.dripSound);
            }
            return settings;
        }
    }
}
