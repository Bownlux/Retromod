/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.commands;

import com.mojang.brigadier.StringReader;
import net.minecraft.core.HolderGetter;
import net.minecraft.util.parsing.packrat.commands.CommandArgumentParser;

/** The parser state for old code that parsed from a bare reader; it reads the running registries only when a parser asks. */
final class LegacyRegistryAwareState264 implements CommandArgumentParser.RegistryAwareState {

    private final StringReader reader;

    LegacyRegistryAwareState264(StringReader reader) {
        this.reader = reader;
    }

    @Override
    public StringReader reader() {
        return reader;
    }

    // 26.4's codec parsers cast their state to this type and ask; most parsers never do, so they parse with no world loaded.
    @Override
    public HolderGetter.Provider registries() {
        return LegacyRegistryLookup264.registries("CommandArgumentParser.parseForCommands");
    }
}
