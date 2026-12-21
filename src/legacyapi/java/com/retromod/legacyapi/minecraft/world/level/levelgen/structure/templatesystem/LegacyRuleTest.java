/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level.levelgen.structure.templatesystem;

import com.mojang.serialization.MapCodec;
import net.minecraft.world.level.levelgen.structure.templatesystem.RuleTest;

/** The rule test base class mods extended before 26.4 made it an interface. */
public abstract class LegacyRuleTest implements RuleTest {

    public LegacyRuleTest() {
    }

    /** The mod's registered type. Old types are rebuilt as the codecs 26.4 registers, so this is one or stands for one. */
    protected abstract LegacyRuleTestType<?> getType();

    // A test that answers with one of vanilla's types is known to 26.4 by vanilla's codec, not by the old type.
    @Override
    @SuppressWarnings("unchecked")
    public MapCodec<? extends RuleTest> codec() {
        return (MapCodec<? extends RuleTest>) getType().registered();
    }
}
