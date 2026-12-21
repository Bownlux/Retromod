/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level.material;

import java.util.Optional;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.material.FogType;

/** What an old fluid class answers for the settings 26.4 moved into {@code Fluid.Properties}; it links only on 26.4 and newer. */
public final class LegacyFluidSettings264 {

    // The id 26.4 gives a fluid without a bucket.
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static final ResourceKey<Item> NO_BUCKET = ResourceKey.create((ResourceKey) Registries.ITEM, Identifier.withDefaultNamespace("air"));
    // 26.3's flying movement outside water and lava kept this much speed each tick; 26.4 uses it when no fluid drags.
    private static final float AIR_DRAG = 0.91F;
    // 26.3 left a fall alone outside water and lava.
    private static final float WHOLE_FALL = 1.0F;

    private LegacyFluidSettings264() {}

    /** The fluid's drag: water's or lava's when its tags make it one, as 26.3's entities decided, else air's. */
    public static float drag(Fluid fluid) {
        Fluid like = vanillaLike(fluid);
        return like == null ? AIR_DRAG : like.getDrag();
    }

    /** How much of a fall the fluid keeps, read the same way; any other fluid keeps all of it, where 26.4's default cancels it. */
    public static float fallDistanceMultiplier(Fluid fluid) {
        Fluid like = vanillaLike(fluid);
        return like == null ? WHOLE_FALL : like.getFallDistanceMultiplier();
    }

    /** Whether mobs may path through the fluid's block: 26.3 let them unless the fluid was in the lava tag. */
    public static boolean pathfindable(Fluid fluid) {
        return !isIn(fluid, FluidTags.LAVA);
    }

    /** How hard the fluid's current pushes, read the same way. */
    public static double flowScale(Fluid fluid, Level level, double own) {
        Fluid like = vanillaLike(fluid);
        return like == null ? own : like.getFlowScale(level);
    }

    /** The fog inside the fluid, read the same way, as 26.3's camera decided. */
    public static FogType fogType(Fluid fluid, FogType own) {
        Fluid like = vanillaLike(fluid);
        return like == null ? own : like.getFogType();
    }

    /** Whether the camera's own position decides the fog, read the same way. */
    public static boolean cameraFog(Fluid fluid, boolean own) {
        Fluid like = vanillaLike(fluid);
        return like == null ? own : like.getUseCameraPositionForFogDetection();
    }

    /** 26.4's bucket id for the item an old {@code getBucket()} returned, or air's when it named none. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static ResourceKey<Item> bucketKey(Item item) {
        if (item == null) return NO_BUCKET;
        Optional<ResourceKey<Item>> key = ((Registry) BuiltInRegistries.ITEM).getResourceKey(item);
        return key.orElse(NO_BUCKET);
    }

    /** An old flowing form's state properties, without the ones 26.4's fluid already has. */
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

    // 26.3 gave a fluid water's behavior when it was in the water tag, else lava's when it was in the lava tag.
    private static Fluid vanillaLike(Fluid fluid) {
        if (isIn(fluid, FluidTags.WATER)) return Fluids.WATER;
        if (isIn(fluid, FluidTags.LAVA)) return Fluids.LAVA;
        return null;
    }

    private static boolean isIn(Fluid fluid, TagKey<Fluid> tag) {
        try {
            return fluid.builtInRegistryHolder().is(tag);
        } catch (IllegalStateException unbound) {
            // Before tags load, 26.3's tag checks found nothing either.
            return false;
        }
    }
}
