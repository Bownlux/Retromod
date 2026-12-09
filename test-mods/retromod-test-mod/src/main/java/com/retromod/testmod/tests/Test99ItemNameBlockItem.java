/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.minecraft.block.Blocks;
import net.minecraft.item.AliasedBlockItem;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;

/** An old ItemNameBlockItem, which 1.21.2 removed, as Farmer's Delight's rice and Cobblemon's berries build and register it. */
public final class Test99ItemNameBlockItem implements Test {

    @Override
    public String description() {
        return "An old ItemNameBlockItem builds and registers as a block item named after itself";
    }

    @Override
    public TestResult run() {
        // Registered like any mod item, because 26.x refuses to start with a built item that never registers.
        AliasedBlockItem item = Registry.register(Registries.ITEM, new Identifier("retromod_test_mod", "item_name_block_item"),
                new AliasedBlockItem(Blocks.WHEAT, new Item.Settings()));
        if (!(((Object) item) instanceof BlockItem)) {
            return TestResult.fail("the stand-in is no block item: " + item.getClass().getName());
        }
        if (item.getBlock() != Blocks.WHEAT) return TestResult.fail("the item places " + item.getBlock());
        // The old class named the item after itself, not after the block it places.
        return item.getTranslationKey().equals("item.retromod_test_mod.item_name_block_item")
                ? TestResult.success()
                : TestResult.fail("the item is named " + item.getTranslationKey());
    }
}
