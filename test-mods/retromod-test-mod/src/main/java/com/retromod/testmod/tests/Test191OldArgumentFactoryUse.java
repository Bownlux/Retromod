/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.minecraft.command.argument.BlockPosArgumentType;
import net.minecraft.command.argument.NbtPathArgumentType;

import java.util.Collection;

/** Old code that uses a command argument factory's result as the argument class itself, as Carpet's scripts do. */
public final class Test191OldArgumentFactoryUse implements Test {

    @Override
    public String description() {
        return "an old argument factory's result parses and lists its examples as the argument class";
    }

    @Override
    public TestResult run() {
        // 26.4's factories return a brigadier wrapper; this class fails verification unless Retromod hands the class back.
        NbtPathArgumentType.NbtPath path;
        try {
            path = NbtPathArgumentType.nbtPath().parse(new StringReader("a.b[0]"));
        } catch (CommandSyntaxException e) {
            return TestResult.fail("the path did not parse: " + e.getMessage());
        }
        if (!"a.b[0]".equals(path.toString())) return TestResult.fail("the path parsed as " + path);
        Collection<String> examples = BlockPosArgumentType.blockPos().getExamples();
        return examples.isEmpty() ? TestResult.fail("the block position argument has no examples") : TestResult.success();
    }
}
