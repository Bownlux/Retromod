/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level.levelgen.structure.templatesystem;

import com.mojang.serialization.MapCodec;
import com.retromod.legacyapi.minecraft.world.level.levelgen.LegacyTypeCodec;
import java.util.function.Supplier;
import net.minecraft.world.level.levelgen.structure.templatesystem.AllOfRuleTest;
import net.minecraft.world.level.levelgen.structure.templatesystem.AlwaysTrueTest;
import net.minecraft.world.level.levelgen.structure.templatesystem.AnyOfRuleTest;
import net.minecraft.world.level.levelgen.structure.templatesystem.BlockMatchTest;
import net.minecraft.world.level.levelgen.structure.templatesystem.BlockStateMatchTest;
import net.minecraft.world.level.levelgen.structure.templatesystem.HeightMatchTest;
import net.minecraft.world.level.levelgen.structure.templatesystem.NotRuleTest;
import net.minecraft.world.level.levelgen.structure.templatesystem.RandomBlockMatchTest;
import net.minecraft.world.level.levelgen.structure.templatesystem.RandomBlockStateMatchTest;
import net.minecraft.world.level.levelgen.structure.templatesystem.RuleTest;
import net.minecraft.world.level.levelgen.structure.templatesystem.TagMatchTest;

/** The rule test type 26.4 removed, rebuilt as the codec 26.4 registers for the rule test. */
public final class LegacyRuleTestType<P extends RuleTest> extends LegacyTypeCodec<P> {

    // 26.3's vanilla types, each over the codec 26.4 registers for that test. Each codec is read on first use.
    public static final LegacyRuleTestType<RuleTest> ALL_OF_TEST = vanilla(() -> AllOfRuleTest.CODEC);
    public static final LegacyRuleTestType<RuleTest> ALWAYS_TRUE_TEST = vanilla(() -> AlwaysTrueTest.CODEC);
    public static final LegacyRuleTestType<RuleTest> ANY_OF_TEST = vanilla(() -> AnyOfRuleTest.CODEC);
    public static final LegacyRuleTestType<RuleTest> BLOCK_TEST = vanilla(() -> BlockMatchTest.CODEC);
    public static final LegacyRuleTestType<RuleTest> BLOCKSTATE_TEST = vanilla(() -> BlockStateMatchTest.CODEC);
    public static final LegacyRuleTestType<RuleTest> NOT_TEST = vanilla(() -> NotRuleTest.CODEC);
    public static final LegacyRuleTestType<RuleTest> TAG_TEST = vanilla(() -> TagMatchTest.CODEC);
    public static final LegacyRuleTestType<RuleTest> HEIGHT_TEST = vanilla(() -> HeightMatchTest.CODEC);
    public static final LegacyRuleTestType<RuleTest> RANDOM_BLOCK_TEST = vanilla(() -> RandomBlockMatchTest.CODEC);
    public static final LegacyRuleTestType<RuleTest> RANDOM_BLOCKSTATE_TEST = vanilla(() -> RandomBlockStateMatchTest.CODEC);

    private final Supplier<? extends MapCodec<?>> vanillaCodec;

    public LegacyRuleTestType(Supplier<?> source) {
        this(source, null);
    }

    private LegacyRuleTestType(Supplier<?> source, Supplier<? extends MapCodec<?>> vanillaCodec) {
        super(source);
        this.vanillaCodec = vanillaCodec;
    }

    private static LegacyRuleTestType<RuleTest> vanilla(Supplier<? extends MapCodec<?>> codec) {
        return new LegacyRuleTestType<>(codec, codec);
    }

    /** The codec 26.4's rule test registry holds for this type: vanilla's own for a vanilla type, else this type. */
    public MapCodec<?> registered() {
        return vanillaCodec != null ? vanillaCodec.get() : this;
    }
}
