/*
 * Retromod Test Mod (NeoForge)
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.neoforge;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.core.Direction;
import net.neoforged.neoforge.server.command.EnumArgument;

/** NeoForge's enum command argument, which 26.4 removed and Retromod rebuilds; Falling Leaves uses it for a client command. */
final class LegacyEnumArgumentCase {

    private LegacyEnumArgumentCase() {}

    /** Parses a constant by its exact name, rejects another spelling, and lists every constant as an example. */
    static boolean parsesConstants() throws CommandSyntaxException {
        EnumArgument<Direction> argument = EnumArgument.enumArgument(Direction.class);
        if (argument.parse(new StringReader("NORTH")) != Direction.NORTH) return false;
        try {
            argument.parse(new StringReader("sideways"));
            return false;
        } catch (CommandSyntaxException expected) {
            // An unknown name is a syntax error, as it was on 26.3.
        }
        return argument.getExamples().size() == Direction.values().length;
    }
}
