/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.fabricmc.fabric.api.biome.v1.BiomeModifications;
import net.fabricmc.fabric.api.biome.v1.BiomeSelectors;
import net.fabricmc.fabric.api.biome.v1.ModificationPhase;
import net.fabricmc.fabric.api.tag.convention.v1.ConventionalItemTags;
import net.minecraft.item.Item;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.util.Identifier;
import net.minecraft.world.biome.BiomeKeys;

import java.util.List;

/** An old biome modification that sets grass and foliage colors, and old convention tags that 26.x renamed or dropped. */
public final class Test137OldBiomeEffectsAndTags implements Test {

    /** Set by the modification when the host applies it to plains, before the server starts. */
    private static volatile String applied;

    @Override
    public String description() {
        return "old biome color setters register, and old tool convention tags read their successors";
    }

    @Override
    public TestResult run() {
        // 26.1 renamed the color setters to their override names; the host applies this when the server loads its biomes.
        BiomeModifications.create(new Identifier("retromod_test_mod", "old_biome_colors"))
                .add(ModificationPhase.POST_PROCESSING, BiomeSelectors.includeByKey(BiomeKeys.PLAINS), context -> {
                    context.getEffects().setGrassColor(0x55AA55);
                    context.getEffects().setFoliageColor(0x44AA44);
                    applied = "plains";
                });

        // The c: tool tags became vanilla tags, so the old fields read those.
        for (TagKey<Item> tag : List.of(ConventionalItemTags.PICKAXES, ConventionalItemTags.AXES,
                ConventionalItemTags.SWORDS)) {
            if (tag == null) return TestResult.fail("an old tool convention tag read null");
            String path = tag.id().getPath();
            if (!path.equals("pickaxes") && !path.equals("axes") && !path.equals("swords")) {
                return TestResult.fail("an old tool convention tag read " + tag.id());
            }
        }
        return TestResult.success();
    }

    /** At server start: the host ran the old modification on plains. */
    public static Test checkOnServer() {
        return new Test() {
            @Override
            public String description() {
                return "the old biome modification ran on the host";
            }

            @Override
            public TestResult run() {
                return "plains".equals(applied) ? TestResult.success()
                        : TestResult.fail("the old biome modification never ran on plains");
            }
        };
    }
}
