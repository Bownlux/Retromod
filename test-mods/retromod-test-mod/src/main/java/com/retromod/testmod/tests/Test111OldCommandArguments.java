/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.minecraft.command.argument.BlockPosArgumentType;
import net.minecraft.command.argument.EntityArgumentType;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;

/** Old command arguments, whose factories 26.4 changed to return brigadier's own argument type. */
public final class Test111OldCommandArguments implements Test {

    @Override
    public String description() {
        return "old command argument factories build arguments a command can use";
    }

    @Override
    public TestResult run() {
        // Built the way old mods build commands: the factory result goes straight into an argument.
        RequiredArgumentBuilder<ServerCommandSource, ?> player = CommandManager.argument("target", EntityArgumentType.player());
        RequiredArgumentBuilder<ServerCommandSource, ?> pos = CommandManager.argument("pos", BlockPosArgumentType.blockPos());
        if (player.getType() == null || pos.getType() == null) return TestResult.fail("an argument has no type");
        return player.build().getName().equals("target") ? TestResult.success() : TestResult.fail("the argument lost its name");
    }
}
