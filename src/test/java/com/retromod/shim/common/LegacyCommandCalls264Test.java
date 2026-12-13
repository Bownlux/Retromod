/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A mod built for 26.3 builds its commands and game rules on 26.4 with the arguments and tree 26.4 has. */
class LegacyCommandCalls264Test {

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("Factories that took a build context hand Commands.argument 26.4's own wrappers, uncast")
    void contextFactoriesGiveWrappers(@TempDir Path dir) throws Throwable {
        Built built = build(dir);
        BridgeHarness.Run run = built.run();
        assertEquals("wrapped item", run.call("mod/Calls", "item", (Object) null).toString());
        assertEquals("wrapped resource of minecraft:item", run.call("mod/Calls", "resource", null, "minecraft:item").toString());
        assertEquals("wrapped unbounded time", run.call("mod/Calls", "time").toString(), "26.3's time() is unboundedTime()");
        List<String> calls = BridgeHarness.calls(built.mod().get("mod/Calls"), "item");
        assertTrue(calls.contains(LegacyCommandCalls264.HELPER + ".item(Lnet/minecraft/commands/CommandBuildContext;)"
                + "Lcom/mojang/brigadier/arguments/ArgumentType;"), String.valueOf(calls));
    }

    @Test
    @DisplayName("Commands.getDispatcher() answers a view of the parse box's tree that parses with a command source")
    void dispatcherIsTheParseTree(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = build(dir).run();
        Object commands = run.loadClass("net.minecraft.commands.Commands").getConstructor().newInstance();
        Object box = commands.getClass().getMethod("parseBox").invoke(commands);
        java.lang.reflect.Field field = run.loadClass("net.minecraft.commands.CommandBox").getDeclaredField("dispatcher");
        field.setAccessible(true);
        Object dispatcher = run.call("mod/Calls", "dispatcher", commands);
        java.lang.reflect.Method root = run.loadClass("com.mojang.brigadier.CommandDispatcher").getMethod("getRoot");
        assertSame(root.invoke(field.get(box)), root.invoke(dispatcher), "the old dispatcher is a view of the parse box's tree");
        assertEquals("LegacyCommandDispatcherView264", dispatcher.getClass().getSimpleName());
        assertFalse(run.loadClass("net.minecraft.commands.ParseContext").isAssignableFrom(run.loadClass("net.minecraft.commands.CommandSourceStack")),
                "the tree's source type is the parse context, which the view makes from a command source");
    }

    @Test
    @DisplayName("Boolean and integer game rules hold 26.4's arguments with the same bounds; any other type names itself")
    void gameRuleArguments(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = build(dir).run();
        Object bool = run.call("mod/Calls", "boolRule");
        assertSame(run.loadClass("net.minecraft.commands.arguments.BooleanArgument").getField("INSTANCE").get(null), argument(bool));
        assertEquals("ints 1..5", argument(run.call("mod/Calls", "intRule")).toString());
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> run.call("mod/Calls", "stringRule"));
        assertTrue(error.getMessage().contains("com.mojang.brigadier.arguments.StringArgumentType"), error.getMessage());
        assertFalse(error.getMessage().contains("\u2014"));
    }

    @Test
    @DisplayName("Old suggestion fields read 26.4's built-in suggestions, register and cast hand the provider back, and a context keeps its features")
    void suggestionsAndContexts(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = build(dir).run();
        assertEquals("sounds", run.call("mod/Calls", "sounds").toString());
        assertEquals("ask server", run.call("mod/Calls", "askServer").toString());
        assertEquals("mine", run.call("mod/Calls", "registered").toString());
        assertEquals("context of features", run.call("mod/Calls", "context").toString());
    }

    @Test
    @DisplayName("Retromod's own rebuilt rules, which no mod transform reaches, also build 26.4 rules from brigadier types")
    void rebuiltRules(@TempDir Path dir) throws Throwable {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), host264());
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oldMod());
        BridgeHarness.transform("26.4", LegacyCommandCalls264::register, Map.of(), host);
        byte[] rebuilt = LegacyCommandCalls264.contextFreeRules(old.get("mod/Calls"));
        BridgeHarness.Run run = new BridgeHarness.Run(host, Map.of("mod/Calls", rebuilt));
        assertSame(run.loadClass("net.minecraft.commands.arguments.BooleanArgument").getField("INSTANCE").get(null),
                argument(run.call("mod/Calls", "boolRule")));
        assertEquals("ints 1..5", argument(run.call("mod/Calls", "intRule")).toString());
        assertSame(old.get("mod/Ids"), LegacyCommandCalls264.contextFreeRules(old.get("mod/Ids")));
    }

    @Test
    @DisplayName("Old score holder lookups pass the wildcard they meant, and a command source still lists online players")
    void scoreHoldersAndPlayers(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = build(dir).run();
        assertEquals("[]", run.call("mod/Calls", "names").toString());
        assertEquals("[tracked]", run.call("mod/Calls", "trackedNames").toString());
        assertEquals("who without wildcard", run.call("mod/Calls", "name").toString());
        assertEquals("[Alex, Steve]", run.call("mod/Calls", "players").toString());
    }

    private static Object argument(Object rule) throws ReflectiveOperationException {
        return rule.getClass().getField("argument").get(rule);
    }

    private record Built(Map<String, byte[]> host, Map<String, byte[]> mod) {
        BridgeHarness.Run run() {
            return new BridgeHarness.Run(host, mod);
        }
    }

    private static Built build(Path dir) throws Exception {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), host264());
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oldMod());
        return new Built(host, BridgeHarness.transform("26.4", LegacyCommandCalls264::register, BridgeHarness.only(old, "mod/"), host));
    }

    // Brigadier's types, the same on both hosts.
    private static Map<String, String> brigadier() {
        Map<String, String> sources = new HashMap<>();
        sources.put("com/mojang/brigadier/arguments/ArgumentType.java", "package com.mojang.brigadier.arguments; public interface ArgumentType<T> {}");
        sources.put("com/mojang/brigadier/arguments/BoolArgumentType.java", """
                package com.mojang.brigadier.arguments;
                public class BoolArgumentType implements ArgumentType<Boolean> { public static BoolArgumentType bool() { return new BoolArgumentType(); } }
                """);
        sources.put("com/mojang/brigadier/arguments/IntegerArgumentType.java", """
                package com.mojang.brigadier.arguments;
                public class IntegerArgumentType implements ArgumentType<Integer> {
                    private final int min, max;
                    private IntegerArgumentType(int min, int max) { this.min = min; this.max = max; }
                    public static IntegerArgumentType integer(int min, int max) { return new IntegerArgumentType(min, max); }
                    public int getMinimum() { return min; }
                    public int getMaximum() { return max; }
                }
                """);
        sources.put("com/mojang/brigadier/arguments/StringArgumentType.java", """
                package com.mojang.brigadier.arguments;
                public class StringArgumentType implements ArgumentType<String> { public static StringArgumentType word() { return new StringArgumentType(); } }
                """);
        sources.put("com/mojang/brigadier/CommandDispatcher.java", """
                package com.mojang.brigadier;
                public class CommandDispatcher<S> {
                    private final com.mojang.brigadier.tree.RootCommandNode<S> root;
                    public CommandDispatcher() { this(new com.mojang.brigadier.tree.RootCommandNode<>()); }
                    public CommandDispatcher(com.mojang.brigadier.tree.RootCommandNode<S> root) { this.root = root; }
                    public com.mojang.brigadier.tree.RootCommandNode<S> getRoot() { return root; }
                }
                """);
        sources.put("com/mojang/brigadier/tree/RootCommandNode.java", "package com.mojang.brigadier.tree; public class RootCommandNode<S> {}");
        sources.put("com/mojang/brigadier/context/CommandContext.java", "package com.mojang.brigadier.context; public class CommandContext<S> {}");
        sources.put("net/minecraft/world/scores/ScoreHolder.java", """
                package net.minecraft.world.scores;
                public record ScoreHolder(String name) { public String toString() { return name; } }
                """);
        sources.put("net/minecraft/server/MinecraftServer.java", """
                package net.minecraft.server;
                public class MinecraftServer { public String[] getPlayerNames() { return new String[] {"Alex", "Steve"}; } }
                """);
        sources.put("com/mojang/brigadier/suggestion/SuggestionProvider.java", "package com.mojang.brigadier.suggestion; public interface SuggestionProvider<S> {}");
        sources.put("net/minecraft/resources/Identifier.java", "package net.minecraft.resources; public class Identifier {}");
        sources.put("net/minecraft/core/HolderLookup.java", "package net.minecraft.core; public interface HolderLookup { interface Provider {} }");
        sources.put("net/minecraft/commands/Named.java", """
                package net.minecraft.commands;
                public record Named(String name) implements com.mojang.brigadier.suggestion.SuggestionProvider<Object> { public String toString() { return name; } }
                """);

        sources.put("net/minecraft/resources/ResourceKey.java", """
                package net.minecraft.resources;
                public class ResourceKey { private final String id; public ResourceKey(String id) { this.id = id; } public String toString() { return id; } }
                """);
        sources.put("net/minecraft/world/level/gamerules/GameRuleCategory.java", "package net.minecraft.world.level.gamerules; public class GameRuleCategory {}");
        sources.put("net/minecraft/world/level/gamerules/GameRuleType.java", "package net.minecraft.world.level.gamerules; public class GameRuleType {}");
        sources.put("net/minecraft/world/level/gamerules/GameRules.java",
                "package net.minecraft.world.level.gamerules; public class GameRules { public interface VisitorCaller<T> {} }");
        sources.put("com/mojang/serialization/Codec.java", "package com.mojang.serialization; public interface Codec<T> {}");
        sources.put("net/minecraft/world/flag/FeatureFlagSet.java", "package net.minecraft.world.flag; public class FeatureFlagSet {}");
        return sources;
    }

    // 26.3: factories return their own ArgumentType classes, some taking a build context, and Commands holds its dispatcher.
    private static Map<String, String> oldMod() {
        Map<String, String> sources = brigadier();
        sources.put("mod/Ids.java", "package mod; public class Ids { public static int one() { return 1; } }");
        sources.put("net/minecraft/commands/arguments/ScoreHolderArgument.java", """
                package net.minecraft.commands.arguments;
                import com.mojang.brigadier.context.CommandContext;
                import net.minecraft.world.scores.ScoreHolder;
                public class ScoreHolderArgument {
                    public static java.util.Collection<ScoreHolder> getNames(CommandContext<Object> context, String name) { return null; }
                    public static java.util.Collection<ScoreHolder> getNamesWithDefaultWildcard(CommandContext<Object> context, String name) { return null; }
                    public static ScoreHolder getName(CommandContext<Object> context, String name) { return null; }
                }
                """);
        sources.put("net/minecraft/commands/CommandSourceStack.java", """
                package net.minecraft.commands;
                public class CommandSourceStack {
                    public CommandSourceStack(net.minecraft.server.MinecraftServer server) {}
                    public java.util.Collection<String> getOnlinePlayerNames() { return null; }
                }
                """);
        sources.put("net/minecraft/commands/CommandBuildContext.java", """
                package net.minecraft.commands;
                public interface CommandBuildContext {
                    static CommandBuildContext simple(net.minecraft.core.HolderLookup.Provider registries, net.minecraft.world.flag.FeatureFlagSet features) { return null; }
                }
                """);
        sources.put("net/minecraft/commands/synchronization/SuggestionProviders.java", """
                package net.minecraft.commands.synchronization;
                import com.mojang.brigadier.suggestion.SuggestionProvider;
                public class SuggestionProviders {
                    public static final SuggestionProvider<Object> AVAILABLE_SOUNDS = null, ASK_SERVER = null;
                    public static SuggestionProvider<Object> register(net.minecraft.resources.Identifier id, SuggestionProvider<Object> provider) { return null; }
                    public static SuggestionProvider<Object> cast(SuggestionProvider<Object> provider) { return null; }
                }
                """);
        sources.put("net/minecraft/commands/Commands.java", """
                package net.minecraft.commands;
                public class Commands {
                    public static Object argument(String name, com.mojang.brigadier.arguments.ArgumentType<?> type) { return type; }
                    public com.mojang.brigadier.CommandDispatcher<Object> getDispatcher() { return null; }
                }
                """);
        sources.put("net/minecraft/commands/arguments/item/ItemArgument.java", """
                package net.minecraft.commands.arguments.item;
                public class ItemArgument implements com.mojang.brigadier.arguments.ArgumentType<Object> {
                    public static ItemArgument item(net.minecraft.commands.CommandBuildContext context) { return new ItemArgument(); }
                }
                """);
        sources.put("net/minecraft/commands/arguments/ResourceArgument.java", """
                package net.minecraft.commands.arguments;
                public class ResourceArgument implements com.mojang.brigadier.arguments.ArgumentType<Object> {
                    public static ResourceArgument resource(net.minecraft.commands.CommandBuildContext context, net.minecraft.resources.ResourceKey key) { return new ResourceArgument(); }
                }
                """);
        sources.put("net/minecraft/commands/arguments/TimeArgument.java", """
                package net.minecraft.commands.arguments;
                public class TimeArgument implements com.mojang.brigadier.arguments.ArgumentType<Integer> {
                    public static TimeArgument time() { return new TimeArgument(); }
                }
                """);
        sources.put("net/minecraft/world/level/gamerules/GameRule.java", """
                package net.minecraft.world.level.gamerules;
                public final class GameRule<T> {
                    public GameRule(GameRuleCategory category, GameRuleType type, com.mojang.brigadier.arguments.ArgumentType<T> argument,
                            GameRules.VisitorCaller<T> visitor, com.mojang.serialization.Codec<T> codec, java.util.function.ToIntFunction<T> result,
                            T defaultValue, net.minecraft.world.flag.FeatureFlagSet features) {}
                }
                """);
        sources.put("mod/Calls.java", """
                package mod;
                import com.mojang.brigadier.arguments.*;
                import net.minecraft.commands.CommandBuildContext;
                import net.minecraft.commands.Commands;
                import net.minecraft.commands.arguments.ResourceArgument;
                import net.minecraft.commands.arguments.TimeArgument;
                import net.minecraft.commands.arguments.item.ItemArgument;
                import net.minecraft.resources.ResourceKey;
                import net.minecraft.world.level.gamerules.*;
                public class Calls {
                    public static Object item(CommandBuildContext context) { return Commands.argument("item", ItemArgument.item(context)); }
                    public static Object resource(CommandBuildContext context, String id) {
                        return Commands.argument("id", ResourceArgument.resource(context, new ResourceKey(id)));
                    }
                    public static Object time() { return Commands.argument("time", TimeArgument.time()); }
                    public static Object dispatcher(Commands commands) { return commands.getDispatcher(); }
                    public static Object sounds() { return net.minecraft.commands.synchronization.SuggestionProviders.AVAILABLE_SOUNDS; }
                    public static Object askServer() { return net.minecraft.commands.synchronization.SuggestionProviders.ASK_SERVER; }
                    public static Object registered() {
                        return net.minecraft.commands.synchronization.SuggestionProviders.cast(net.minecraft.commands.synchronization.SuggestionProviders.register(
                                new net.minecraft.resources.Identifier(), new net.minecraft.commands.Named("mine")));
                    }
                    public static Object context() {
                        return CommandBuildContext.simple(null, new net.minecraft.world.flag.FeatureFlagSet());
                    }
                    public static Object names() { return net.minecraft.commands.arguments.ScoreHolderArgument.getNames(new com.mojang.brigadier.context.CommandContext<>(), "who"); }
                    public static Object trackedNames() {
                        return net.minecraft.commands.arguments.ScoreHolderArgument.getNamesWithDefaultWildcard(new com.mojang.brigadier.context.CommandContext<>(), "who");
                    }
                    public static Object name() { return net.minecraft.commands.arguments.ScoreHolderArgument.getName(new com.mojang.brigadier.context.CommandContext<>(), "who"); }
                    public static Object players() {
                        return new net.minecraft.commands.CommandSourceStack(new net.minecraft.server.MinecraftServer()).getOnlinePlayerNames();
                    }
                    public static Object boolRule() { return rule(BoolArgumentType.bool(), Boolean.TRUE); }
                    public static Object intRule() { return rule(IntegerArgumentType.integer(1, 5), 3); }
                    public static Object stringRule() { return rule(StringArgumentType.word(), "x"); }
                    private static <T> Object rule(ArgumentType<T> argument, T value) {
                        return new GameRule<T>(new GameRuleCategory(), new GameRuleType(), argument, null, null, null, value, null);
                    }
                }
                """);
        return sources;
    }

    // 26.4: factories return brigadier wrappers, Commands keeps its tree in a parse box, and rules hold context-free arguments.
    private static Map<String, String> host264() {
        Map<String, String> sources = brigadier();
        sources.put("net/minecraft/commands/arguments/ScoreHolderArgument.java", """
                package net.minecraft.commands.arguments;
                import com.mojang.brigadier.context.CommandContext;
                import net.minecraft.world.scores.ScoreHolder;
                public class ScoreHolderArgument {
                    public interface WildcardSupplier { java.util.Collection<ScoreHolder> get(net.minecraft.server.MinecraftServer server); }
                    public static final WildcardSupplier EMPTY_WILDCARD = server -> java.util.List.of();
                    public static final WildcardSupplier TRACKED_PLAYERS_WILDCARD = server -> java.util.List.of(new ScoreHolder("tracked"));
                    public static java.util.Collection<? extends ScoreHolder> getNames(CommandContext<Object> context, String name, WildcardSupplier wildcard) {
                        return wildcard.get(null);
                    }
                    public static ScoreHolder getName(CommandContext<Object> context, String name, WildcardSupplier wildcard) {
                        return new ScoreHolder(name + (wildcard == EMPTY_WILDCARD ? " without wildcard" : " with tracked players"));
                    }
                }
                """);
        sources.put("net/minecraft/commands/CommandSourceStack.java", """
                package net.minecraft.commands;
                public class CommandSourceStack {
                    private final net.minecraft.server.MinecraftServer server;
                    public CommandSourceStack(net.minecraft.server.MinecraftServer server) { this.server = server; }
                    public net.minecraft.server.MinecraftServer getServer() { return server; }
                }
                """);
        sources.put("net/minecraft/commands/CommandBuildContext.java", """
                package net.minecraft.commands;
                public interface CommandBuildContext {
                    static CommandBuildContext simple(net.minecraft.world.flag.FeatureFlagSet features) { return new CommandBuildContext() { public String toString() { return "context of features"; } }; }
                }
                """);
        sources.put("net/minecraft/commands/suggestions/CustomSuggestion.java", """
                package net.minecraft.commands.suggestions;
                public interface CustomSuggestion { default <T> com.mojang.brigadier.suggestion.SuggestionProvider<T> toBrigadier() { return null; } }
                """);
        sources.put("net/minecraft/commands/suggestions/AskServer.java", """
                package net.minecraft.commands.suggestions;
                public class AskServer implements CustomSuggestion {
                    public static final AskServer INSTANCE = new AskServer();
                    @SuppressWarnings("unchecked")
                    public <T> com.mojang.brigadier.suggestion.SuggestionProvider<T> toBrigadier() {
                        return (com.mojang.brigadier.suggestion.SuggestionProvider<T>) (Object) new net.minecraft.commands.Named("ask server");
                    }
                }
                """);
        sources.put("net/minecraft/commands/suggestions/SuggestAvailableSounds.java", """
                package net.minecraft.commands.suggestions;
                public class SuggestAvailableSounds {
                    public static com.mojang.brigadier.suggestion.SuggestionProvider<Object> suggestAvailableSounds() { return new net.minecraft.commands.Named("sounds"); }
                }
                """);
        sources.put("net/minecraft/commands/Wrapped.java", """
                package net.minecraft.commands;
                public record Wrapped(String what) implements com.mojang.brigadier.arguments.ArgumentType<Object> {
                    public String toString() { return "wrapped " + what; }
                }
                """);
        sources.put("net/minecraft/commands/Commands.java", """
                package net.minecraft.commands;
                public class Commands {
                    private final ParseBox parseBox = ParseBox.fromFullTree(new com.mojang.brigadier.CommandDispatcher<>());
                    public static Object argument(String name, com.mojang.brigadier.arguments.ArgumentType<?> type) { return type; }
                    public ParseBox parseBox() { return parseBox; }
                }
                """);
        // The box keeps a tree typed for 26.4's parse context, which the command source does not implement.
        sources.put("net/minecraft/commands/ParseContext.java", "package net.minecraft.commands; public interface ParseContext {}");
        sources.put("net/minecraft/commands/CommandBox.java", """
                package net.minecraft.commands;
                public class CommandBox<C extends ParseContext> {
                    protected final com.mojang.brigadier.CommandDispatcher<C> dispatcher;
                    protected CommandBox(com.mojang.brigadier.CommandDispatcher<C> dispatcher) { this.dispatcher = dispatcher; }
                }
                """);
        sources.put("net/minecraft/commands/ParseBox.java", """
                package net.minecraft.commands;
                public class ParseBox extends CommandBox<ParseContext> {
                    private ParseBox(com.mojang.brigadier.CommandDispatcher<ParseContext> dispatcher) { super(dispatcher); }
                    public static ParseBox fromFullTree(com.mojang.brigadier.CommandDispatcher<CommandSourceStack> full) {
                        return new ParseBox(new com.mojang.brigadier.CommandDispatcher<>());
                    }
                }
                """);
        sources.put("net/minecraft/commands/arguments/item/ItemArgument.java", """
                package net.minecraft.commands.arguments.item;
                public class ItemArgument {
                    public static com.mojang.brigadier.arguments.ArgumentType<Object> item() { return new net.minecraft.commands.Wrapped("item"); }
                }
                """);
        sources.put("net/minecraft/commands/arguments/ResourceArgument.java", """
                package net.minecraft.commands.arguments;
                public class ResourceArgument {
                    public static com.mojang.brigadier.arguments.ArgumentType<Object> resource(net.minecraft.resources.ResourceKey key) {
                        return new net.minecraft.commands.Wrapped("resource of " + key);
                    }
                }
                """);
        sources.put("net/minecraft/commands/arguments/TimeArgument.java", """
                package net.minecraft.commands.arguments;
                public class TimeArgument {
                    public static com.mojang.brigadier.arguments.ArgumentType<Object> unboundedTime() { return new net.minecraft.commands.Wrapped("unbounded time"); }
                }
                """);
        sources.put("net/minecraft/commands/arguments/SerializableArgument.java", """
                package net.minecraft.commands.arguments;
                public interface SerializableArgument<T> {
                    interface ContextFree<T> extends SerializableArgument<T> {}
                    interface BrigadierWrapper<T> extends com.mojang.brigadier.arguments.ArgumentType<T> { SerializableArgument<T> argument(); }
                }
                """);
        sources.put("net/minecraft/commands/arguments/BooleanArgument.java", """
                package net.minecraft.commands.arguments;
                public class BooleanArgument implements SerializableArgument.ContextFree<Boolean> {
                    public static final BooleanArgument INSTANCE = new BooleanArgument();
                }
                """);
        sources.put("net/minecraft/commands/arguments/IntegerArgument.java", """
                package net.minecraft.commands.arguments;
                public class IntegerArgument implements SerializableArgument.ContextFree<Integer> {
                    private final net.minecraft.advancements.predicates.MinMaxBounds.Bounds<Integer> bounds;
                    public IntegerArgument(net.minecraft.advancements.predicates.MinMaxBounds.Bounds<Integer> bounds) { this.bounds = bounds; }
                    public String toString() { return "ints " + bounds; }
                }
                """);
        sources.put("net/minecraft/advancements/predicates/MinMaxBounds.java", """
                package net.minecraft.advancements.predicates;
                public interface MinMaxBounds {
                    record Bounds<T extends Comparable<T>>(T min, T max) {
                        public static <T extends Comparable<T>> Bounds<T> between(T min, T max) { return new Bounds<>(min, max); }
                        public String toString() { return min + ".." + max; }
                    }
                }
                """);
        sources.put("net/minecraft/world/level/gamerules/GameRule.java", """
                package net.minecraft.world.level.gamerules;
                public final class GameRule<T> {
                    public final Object argument;
                    public GameRule(GameRuleCategory category, GameRuleType type, net.minecraft.commands.arguments.SerializableArgument.ContextFree<T> argument,
                            GameRules.VisitorCaller<T> visitor, com.mojang.serialization.Codec<T> codec, java.util.function.ToIntFunction<T> result,
                            T defaultValue, net.minecraft.world.flag.FeatureFlagSet features) { this.argument = argument; }
                }
                """);
        return sources;
    }
}
