/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.sound.BlockSoundGroup;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Identifier;

/** An old block sound group, which 26.4 replaced with data-driven sound sets named by key. */
public final class Test109OldBlockSoundGroup implements Test {

    @Override
    public String description() {
        return "a block built with an old sound group keeps it, and the group's getters answer";
    }

    @Override
    public TestResult run() {
        // Registered like any mod block, so it runs before the registries freeze.
        Block block = Registry.register(Registries.BLOCK, new Identifier("retromod_test_mod", "wooden_sound_block"),
                new Block(AbstractBlock.Settings.create().strength(1.0F).sounds(BlockSoundGroup.WOOD)));
        // Mods compare the state's group with the constants, so the same object has to come back.
        BlockSoundGroup group = block.getDefaultState().getSoundGroup();
        if (group != BlockSoundGroup.WOOD) return TestResult.fail("the block's sound group is " + group);
        SoundEvent place = BlockSoundGroup.WOOD.getPlaceSound();
        if (place == null) return TestResult.fail("WOOD has no place sound");
        if (!place.getId().getPath().equals("block.wood.place")) {
            return TestResult.fail("WOOD places with " + place.getId());
        }
        if (BlockSoundGroup.WOOD.getVolume() != 1.0F || BlockSoundGroup.WOOD.getPitch() != 1.0F) {
            return TestResult.fail("WOOD plays at volume " + BlockSoundGroup.WOOD.getVolume() + ", pitch "
                    + BlockSoundGroup.WOOD.getPitch());
        }
        // The single block sound events are read too, as mods do to play them or to build their own group.
        if (!SoundEvents.BLOCK_WOOD_BREAK.equals(BlockSoundGroup.WOOD.getBreakSound())) {
            return TestResult.fail("BLOCK_WOOD_BREAK is " + SoundEvents.BLOCK_WOOD_BREAK.getId());
        }
        // A mod's own group made of vanilla's stone events still sounds like stone.
        BlockSoundGroup own = new BlockSoundGroup(1.0F, 1.0F, SoundEvents.BLOCK_STONE_BREAK, SoundEvents.BLOCK_STONE_STEP,
                SoundEvents.BLOCK_STONE_PLACE, SoundEvents.BLOCK_STONE_HIT, SoundEvents.BLOCK_STONE_FALL);
        Block stone = Registry.register(Registries.BLOCK, new Identifier("retromod_test_mod", "own_stone_sound_block"),
                new Block(AbstractBlock.Settings.create().sounds(own)));
        SoundEvent stonePlace = stone.getDefaultState().getSoundGroup().getPlaceSound();
        return SoundEvents.BLOCK_STONE_PLACE.equals(stonePlace)
                ? TestResult.success()
                : TestResult.fail("the own stone group places with " + stonePlace.getId());
    }
}
