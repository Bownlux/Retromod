/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.fabricmc.fabric.api.object.builder.v1.block.FabricBlockSettings;
import net.fabricmc.fabric.api.object.builder.v1.block.type.BlockSetTypeBuilder;
import net.fabricmc.fabric.api.object.builder.v1.block.type.BlockSetTypeRegistry;
import net.fabricmc.fabric.api.object.builder.v1.block.type.WoodTypeBuilder;
import net.minecraft.block.BlockSetType;
import net.minecraft.block.WoodType;
import net.minecraft.block.piston.PistonBehavior;
import net.minecraft.sound.BlockSoundGroup;
import net.minecraft.util.Identifier;

/** Old FabricBlockSettings setters and the wood and block set type builders, as a 1.20.1 mod calls them at startup. */
public final class Test142OldBlockSettingsAndWoodTypes implements Test {

    @Override
    public String description() {
        return "old block settings setters and wood and block set type registration";
    }

    @Override
    public TestResult run() {
        // 26.x has no FabricBlockSettings; each setter must reach block properties or Retromod's setter helper.
        FabricBlockSettings settings = FabricBlockSettings.create().luminance(7)
                .solidBlock((state, world, pos) -> false).pistonBehavior(PistonBehavior.DESTROY).burnable();
        if (settings == null) return TestResult.fail("the old setters returned no settings");

        // 26.4 names block sounds by sound set key and keeps no wood or block set registry.
        BlockSetType setType = BlockSetTypeBuilder.copyOf(BlockSetType.OAK).soundGroup(BlockSoundGroup.CHERRY_WOOD)
                .register(new Identifier("retromod_test_mod", "test142_set"));
        BlockSetType wood = BlockSetTypeRegistry.registerWood(new Identifier("retromod_test_mod", "test142_wood_set"));
        WoodType woodType = new WoodTypeBuilder().soundGroup(BlockSoundGroup.CHERRY_WOOD)
                .hangingSignSoundGroup(BlockSoundGroup.CHERRY_WOOD_HANGING_SIGN)
                .register(new Identifier("retromod_test_mod", "test142_wood"), setType);
        if (setType == null || wood == null || woodType == null) {
            return TestResult.fail("a type came back null: " + setType + ", " + wood + ", " + woodType);
        }
        if (!"retromod_test_mod:test142_wood".equals(woodType.name())) {
            return TestResult.fail("the wood type is named " + woodType.name() + ", not its id");
        }
        return TestResult.success();
    }
}
