/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.commands;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.context.CommandContextBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.retromod.legacyapi.minecraft.core.LegacyRegistryContext;
import java.util.function.UnaryOperator;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.ParseBox;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.commands.arguments.ParticleArgument;
import net.minecraft.commands.arguments.ResourceArgument;
import net.minecraft.commands.arguments.SerializableArgument;
import net.minecraft.commands.arguments.selector.EntitySelector;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;

/** 26.3 command calls 26.4 removed: registry reads on the build context, the dispatcher, parse results and parsing without a source; it links only on 26.4 and newer. */
public final class LegacyCommandMembers264 {

    private LegacyCommandMembers264() {}

    /** {@code context.lookupOrThrow(key)}: 26.4's build context has no registries, so the lookup finds the running ones when used. */
    public static <T> HolderLookup.RegistryLookup<T> lookupOrThrow(Object context, ResourceKey<? extends Registry<? extends T>> key) {
        // Commands are built before the server that runs them exists, so nothing is read here.
        return new LegacyRegistryLookup264<>(key);
    }

    /** {@code context.getOrThrow(key)}: the holder in the registries running now. */
    public static <T> Holder.Reference<T> getOrThrow(Object context, ResourceKey<T> key) {
        return LegacyRegistryLookup264.registries("CommandBuildContext.getOrThrow").lookupOrThrow(key.registryKey()).getOrThrow(key);
    }

    /** {@code source.registryAccess()} on a suggestion source: its own registries, else its level's or server's. */
    public static RegistryAccess registryAccess(Object source) {
        // 26.3's command source was a suggestion source too; 26.4's is not, and its server holds the registries.
        if (source instanceof CommandSourceStack stack) return stack.getServer().registryAccess();
        SuggestionContext context = (SuggestionContext) source;
        if (context.holderLookups() instanceof RegistryAccess access) return access;
        Level level = context.level();
        if (level != null) return level.registryAccess();
        MinecraftServer server = context.server();
        if (server != null) return server.registryAccess();
        throw new IllegalStateException("A mod built for 26.3 asked a command source for its registries, "
                + "and the source has no level or server to answer from.");
    }

    /** {@code source.dispatcher()}: the server's command tree, through a view that parses and runs as the old one did. */
    public static CommandDispatcher<?> dispatcher(CommandSourceStack source) {
        return LegacyCommandDispatcher264.getDispatcher(source.getServer().getCommands());
    }

    /** {@code Commands.mapSource(results, mapper)}: the same parse, run as the source {@code mapper} gives. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static ParseResults<?> mapSource(ParseResults<?> results, UnaryOperator<Object> mapper) {
        CommandContextBuilder<?> context = results.getContext();
        Object source = context.getSource();
        // A parse made through the old dispatcher keeps its source in Retromod's context, which is what changes here.
        Object mapped = source instanceof LegacyParseContext264 legacy && legacy.source() != null
                ? LegacyParseContext264.of((CommandSourceStack) mapper.apply(legacy.source()))
                : mapper.apply(source);
        return new ParseResults(((CommandContextBuilder) context).withSource(mapped), results.getReader(), results.getExceptions());
    }

    /** {@code commands.performCommand(results, command)}: runs the parse as its source through 26.4's command runner. */
    public static void performCommand(Object commands, ParseResults<?> results, String command) {
        Object source = results.getContext().getSource();
        if (source instanceof LegacyParseContext264 legacy && legacy.source() != null) {
            perform(legacy.source(), results, command);
        } else if (source instanceof CommandSourceStack stack) {
            // A parse made some other way cannot run on 26.4, so the command is parsed again for the source.
            ((Commands) commands).performPrefixedCommand(stack, command);
        } else {
            throw new IllegalStateException("A mod built for 26.3 ran a parsed command whose source is " + source
                    + ", which 26.4 cannot run. Parse it through the command dispatcher with a command source.");
        }
    }

    static void perform(CommandSourceStack source, ParseResults<?> results, String command) {
        Commands.performCommand(source, result(results, command), command);
    }

    /** 26.4's parse result for brigadier's {@code results} of {@code command}. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static ParseBox.Result result(ParseResults<?> results, String command) {
        return new ParseBox.Result(command, (ParseResults) results);
    }

    /** {@code argument.parse(reader)}: an entity selector parsed with every permission, as 26.3 parsed it without a source. */
    public static EntitySelector parseEntity(Object argument, StringReader reader) throws CommandSyntaxException {
        return ((EntityArgument) unwrapped(argument)).parse(reader, LegacyParseContext264.withRegistries(LegacyRegistryContext.available()));
    }

    /** {@code argument.parse(reader)} on a resource argument: the holder, parsed over the registries running now. */
    public static Object parseResource(Object argument, StringReader reader) throws CommandSyntaxException {
        return ((ResourceArgument<?>) unwrapped(argument)).parse(reader, LegacyParseContext264.withRegistries(LegacyRegistryContext.available()));
    }

    /** {@code argument.parse(reader)} on a game profile argument, with selectors allowed as 26.3 parsed it without a source. */
    public static Object parseProfiles(Object argument, StringReader reader) throws CommandSyntaxException {
        return ((GameProfileArgument) unwrapped(argument)).parse(reader, LegacyParseContext264.withRegistries(LegacyRegistryContext.available()));
    }

    // An old factory hands out 26.4's brigadier wrapper unless the mod used its result as the argument class itself.
    private static Object unwrapped(Object argument) {
        return argument instanceof SerializableArgument.BrigadierWrapper<?> wrapper ? wrapper.argument() : argument;
    }

    /** {@code ParticleArgument.readParticle(reader, registries)}: 26.4's particle argument parsed over those registries. */
    public static ParticleOptions readParticle(StringReader reader, HolderLookup.Provider registries) throws CommandSyntaxException {
        return ParticleArgument.INSTANCE.parse(reader, LegacyParseContext264.withRegistries(registries));
    }
}
