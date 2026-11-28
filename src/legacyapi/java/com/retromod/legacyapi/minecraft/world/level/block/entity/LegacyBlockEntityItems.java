/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level.block.entity;

import net.minecraft.core.HolderLookup;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.TagValueOutput;

/** {@code BlockEntity.saveToItem}, rebuilt on the ValueOutput saves that replaced it in 1.21.6. */
public final class LegacyBlockEntityItems {

    private LegacyBlockEntityItems() {}

    /** {@code blockEntity.saveToItem(stack, registries)}: the block entity's own data and its components go onto the stack. */
    public static void saveToItem(BlockEntity blockEntity, ItemStack stack, HolderLookup.Provider registries) {
        write(blockEntity, stack, TagValueOutput.createWithContext(ProblemReporter.DISCARDING, registries));
    }

    /** 1.20.1's {@code blockEntity.saveToItem(stack)}, which took the registries from the block entity's level. */
    public static void saveToItem(BlockEntity blockEntity, ItemStack stack) {
        Level level = blockEntity.getLevel();
        // A block entity not yet in a level saves without registries, as the old one did.
        TagValueOutput output = level == null ? TagValueOutput.createWithoutContext(ProblemReporter.DISCARDING)
                : TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        write(blockEntity, stack, output);
    }

    // The same steps the host takes when a creative player copies a block with its data.
    private static void write(BlockEntity blockEntity, ItemStack stack, TagValueOutput output) {
        blockEntity.saveCustomOnly(output);
        blockEntity.removeComponentsFromTag(output);
        BlockItem.setBlockEntityData(stack, blockEntity.getType(), output);
        stack.applyComponents(blockEntity.collectComponents());
    }
}
