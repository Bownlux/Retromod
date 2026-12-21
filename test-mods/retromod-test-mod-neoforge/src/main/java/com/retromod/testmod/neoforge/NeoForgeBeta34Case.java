/*
 * Retromod Test Mod (NeoForge)
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.neoforge;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;

/** NeoForge members that NeoForge 26.4.0.34 and later builds renamed or moved: tag views, holder keys, menus, builders and buckets. */
final class NeoForgeBeta34Case {

    private NeoForgeBeta34Case() {}

    /** Tags.Items.CHESTS and Tags.Blocks.CHESTS are the c:chests item and block tags, which later builds keep as one pair. */
    static boolean tagViews() {
        return Tags.Items.CHESTS.location().toString().equals("c:chests")
                && Tags.Items.CHESTS.registry().equals(Registries.ITEM)
                && Tags.Blocks.CHESTS.location().toString().equals("c:chests")
                && Tags.Blocks.CHESTS.registry().equals(Registries.BLOCK);
    }

    /** A holder's getKey() answers its registry key, which later builds dropped from the holder extension. */
    static boolean holderKey() {
        ResourceKey<?> key = Items.STONE.builtInRegistryHolder().getKey();
        return key != null && key.location().toString().equals("minecraft:stone");
    }

    /** IMenuTypeExtension.create takes a container factory lambda, which later builds call an extended menu supplier. */
    static boolean menuFactory() {
        MenuType<?> type = IMenuTypeExtension.create((containerId, inventory, buffer) -> null);
        return type != null;
    }

    /** The entity type builder's NeoForge setters, which later builds dropped for vanilla's own, each answer the same builder. */
    static boolean builderSetters() {
        EntityType.Builder<Entity> builder = EntityType.Builder.<Entity>of((type, level) -> null, MobCategory.MISC);
        return builder.setTrackingRange(64).setUpdateInterval(1).setShouldReceiveVelocityUpdates(false) == builder;
    }

    /** A bucket's fluid, which later builds made protected again, reads from outside the bucket class. */
    static boolean bucketContent() {
        return ((BucketItem) Items.WATER_BUCKET).content == Fluids.WATER;
    }
}
