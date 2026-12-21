/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.forge.fluids;

import com.retromod.shim.common.embedded.LegacyLog;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.material.Fluid;
import net.minecraftforge.fluids.ForgeFlowingFluid;
import net.minecraftforge.registries.RegistryObject;

/** Forge 26.3's {@code ForgeFlowingFluid} on Forge 26.4, where one fluid holds the source and flowing forms. */
public abstract class LegacyForgeFlowingFluid264 extends ForgeFlowingFluid {

    // The id 26.4 gives a fluid without a bucket.
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static final ResourceKey<Item> NO_BUCKET = ResourceKey.create((ResourceKey) Registries.ITEM, Identifier.withDefaultNamespace("air"));
    private static final MethodType OLD_BUCKET_GETTER = MethodType.methodType(Item.class);
    // The fluids whose old item getter runs now, per thread, by identity.
    private static final ThreadLocal<Set<LegacyForgeFlowingFluid264>> ASKING_OLD_GETTER =
            ThreadLocal.withInitial(() -> Collections.newSetFromMap(new IdentityHashMap<>()));

    private final Properties properties;

    protected LegacyForgeFlowingFluid264(Properties properties) {
        super(properties.fluidProperties(), properties.forgeProperties());
        this.properties = properties;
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
        // Forge's own constructor asks before this class has its properties.
        Properties old = properties;
        if (old == null) return NO_BUCKET;
        ResourceKey<Item> key = old.bucketKey();
        if (key == null) key = keyOf(old.bucket == null ? oldBucketGetter() : old.bucket.get());
        return key == null ? NO_BUCKET : key;
    }

    // A subclass written for 26.3 may still answer the bucket through getBucket(), returning the item.
    private Object oldBucketGetter() {
        // That getter's super call comes back here through the bucket helper. Forge 26.3's base answered it from the
        // properties alone, so a fluid already asking on this thread reads no bucket instead of asking again.
        Set<LegacyForgeFlowingFluid264> asking = ASKING_OLD_GETTER.get();
        if (!asking.add(this)) return null;
        try {
            MethodHandle getter = MethodHandles.lookup().findVirtual(getClass(), "getBucket", OLD_BUCKET_GETTER);
            return getter.invoke(this);
        } catch (NoSuchMethodException | IllegalAccessException absent) {
            return null;
        } catch (Throwable failed) {
            LegacyLog.warnOnce("old forge fluid bucket " + getClass().getName(), "An old fluid's bucket getter threw, so it"
                    + " has no bucket: " + failed);
            return null;
        } finally {
            asking.remove(this);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static ResourceKey<Item> keyOf(Object item) {
        if (!(item instanceof Item value)) return null;
        Optional<ResourceKey<Item>> key = ((net.minecraft.core.Registry) BuiltInRegistries.ITEM).getResourceKey(value);
        return key.orElse(null);
    }

    /** 26.3's source form of an old fluid. */
    public static class Source extends LegacyForgeFlowingFluid264 {
        public Source(Properties properties) {
            super(properties);
        }
    }

    /** 26.3's flowing form of an old fluid; on 26.4 it is a second fluid of the same kind that the world does not place. */
    public static class Flowing extends LegacyForgeFlowingFluid264 {
        public Flowing(Properties properties) {
            super(properties);
        }
    }

    /** Forge 26.3's {@code ForgeFlowingFluid.Properties}, with its defaults. */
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

        // A registry object knows its id before the item exists; 26.4 fills fluids before items.
        @SuppressWarnings("unchecked")
        ResourceKey<Item> bucketKey() {
            return bucket instanceof RegistryObject<?> registered ? (ResourceKey<Item>) (Object) registered.getKey() : null;
        }

        /** The vanilla 26.4 settings these properties carry. */
        Fluid.Properties fluidProperties() {
            Fluid.Properties settings = Fluid.Properties.of();
            ResourceKey<Item> bucketKey = bucketKey();
            if (bucketKey != null) settings.bucketItem(bucketKey);
            return settings.explosionResistance(explosionResistance);
        }

        /** Forge 26.4's own properties: the fluid type and the flow settings, which it keeps as 26.3 did. */
        ForgeFlowingFluid.Properties forgeProperties() {
            ForgeFlowingFluid.Properties forge = new ForgeFlowingFluid.Properties(fluidType);
            if (block != null) forge.block(block);
            return forge.slopeFindDistance(slopeFindDistance).levelDecreasePerBlock(levelDecreasePerBlock)
                    .explosionResistance(explosionResistance).tickRate(tickRate);
        }
    }
}
