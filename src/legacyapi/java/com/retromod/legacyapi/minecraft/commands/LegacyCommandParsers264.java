/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.commands;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DynamicOps;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.RegistryOps;
import net.minecraft.util.parsing.packrat.commands.CommandArgumentParser;

/** 26.3 calls that parse command text with registries, which 26.4 reshaped; it links only on 26.4 and newer. */
public final class LegacyCommandParsers264 {

    private LegacyCommandParsers264() {}

    /** {@code parser.parseForCommands(reader)}: 26.4's parsers read a state, and this one finds registries if the parser asks. */
    public static Object parseForCommands(CommandArgumentParser<?> parser, StringReader reader) throws CommandSyntaxException {
        return parser.parseForCommands(new LegacyRegistryAwareState264(reader));
    }

    /** {@code parser.withCodec(ops, valueParser, codec, error)}: 26.4's static form, which decodes over the state's registries. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static CommandArgumentParser<?> withCodec(Object parser, DynamicOps<?> ops, CommandArgumentParser<?> valueParser,
            Codec<?> codec, DynamicCommandExceptionType error) {
        // 26.3 asked the parser the call was made on only for suggestions; 26.4 asks the value parser.
        return CommandArgumentParser.withCodec((DynamicOps) ops, (CommandArgumentParser) valueParser, (Codec) codec, error);
    }

    /** {@code provider.createSerializationContext(ops)}, where a 26.3 mod may hold a command build context as its registries. */
    public static RegistryOps<?> createSerializationContext(Object provider, DynamicOps<?> ops) {
        if (provider instanceof HolderLookup.Provider registries) return registries.createSerializationContext(ops);
        // 26.4's build context carries only its features, so the registries running now stand in for it.
        if (provider instanceof CommandBuildContext) {
            return LegacyRegistryLookup264.registries("HolderLookup.Provider.createSerializationContext").createSerializationContext(ops);
        }
        // Anything else fails as the old call did.
        return ((HolderLookup.Provider) provider).createSerializationContext(ops);
    }
}
