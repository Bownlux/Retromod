/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level.levelgen.structure.templatesystem;

import com.mojang.serialization.MapCodec;
import com.retromod.legacyapi.minecraft.world.level.levelgen.LegacyTypeCodec;
import java.util.function.Supplier;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.levelgen.structure.templatesystem.RuleTest;

/** Calls on the rule test type 26.4 removed; it links only on 26.4 and newer. */
public final class LegacyRuleTestTypes {

    private LegacyRuleTestTypes() {
    }

    /** The type a mod's lambda {@code () -> CODEC} made: a codec that reads and writes with the mod's codec. */
    public static LegacyRuleTestType<RuleTest> wrap(Supplier<?> source) {
        return new LegacyRuleTestType<>(source);
    }

    /** {@code type.codec()}: the type is its own codec now. */
    public static MapCodec<?> codec(Object type) {
        return LegacyTypeCodec.codecOf(type);
    }

    /** {@code RuleTestType.register(name, codec)}: the type is registered as 26.4's rule test codec under the same id. */
    public static LegacyRuleTestType<RuleTest> register(String name, MapCodec<?> codec) {
        LegacyRuleTestType<RuleTest> type = wrap(() -> codec);
        // 26.3 parsed the name, so "modid:test" keeps its namespace and a bare name is in minecraft's.
        return Registry.register(BuiltInRegistries.RULE_TEST_TYPE, Identifier.parse(name), type);
    }
}
