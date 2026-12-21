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

/** A 26.3 mod's packrat parse with a codec, made on the registries its build context stood for, runs on 26.4's parsers. */
class LegacyCommandParsers264Test {

    private static final String PARSERS = LegacyWorldCommands264.PARSERS;
    private static final String PARSER = "net/minecraft/util/parsing/packrat/commands/CommandArgumentParser";
    private static final String WITH_CODEC = "(Lcom/mojang/serialization/DynamicOps;L" + PARSER + ";Lcom/mojang/serialization/Codec;"
            + "Lcom/mojang/brigadier/exceptions/DynamicCommandExceptionType;)L" + PARSER + ";";
    private static final String CONTEXT = RebuiltApiClasses.ROOT + "minecraft/core/LegacyRegistryContext";

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("The old withCodec, parseForCommands and createSerializationContext calls go to the rebuilt parser helpers")
    void callsReachTheHelpers(@TempDir Path dir) throws Exception {
        Map<String, byte[]> mod = transformed(dir);
        String text = "net/minecraft/util/parsing/packrat/commands/Grammar.text()Lnet/minecraft/util/parsing/packrat/commands/Grammar;";
        assertEquals(List.of(text, "mod/Ops.<init>()V",
                PARSERS + ".createSerializationContext(Ljava/lang/Object;Lcom/mojang/serialization/DynamicOps;)Lnet/minecraft/resources/RegistryOps;",
                text, PARSERS + ".withCodec(Ljava/lang/Object;" + WITH_CODEC.substring(1),
                "com/mojang/brigadier/StringReader.<init>(Ljava/lang/String;)V",
                PARSERS + ".parseForCommands(L" + PARSER + ";Lcom/mojang/brigadier/StringReader;)Ljava/lang/Object;"),
                BridgeHarness.calls(mod.get("mod/Components"), "parse"));
    }

    @Test
    @DisplayName("A codec parse on a build context reads the client world's registries off the server thread, through 26.4's static withCodec")
    void codecParseReadsTheClientWorld(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        run.call("fixture/World", "setUp", "client", "server", false);
        assertEquals("hello via ops(client)", run.call("fixture/World", "parse", "hello"));
    }

    @Test
    @DisplayName("On the single-player server's own thread, a codec parse reads the server's registries, not the client world's copy")
    void codecParseOnTheServerThreadReadsTheServer(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        run.call("fixture/World", "setUp", "client", "server", true);
        assertEquals("hello via ops(server)", run.call("fixture/World", "parse", "hello"));
    }

    @Test
    @DisplayName("The registries of a save running on this thread come before any server or world")
    void currentSaveComesFirst(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        run.call("fixture/World", "setUp", "client", "server", true);
        Object previous = run.call(CONTEXT, "enter", run.call("fixture/World", "registries", "save"));
        try {
            assertEquals("hello via ops(save)", run.call("fixture/World", "parse", "hello"));
        } finally {
            run.call(CONTEXT, "exit", previous);
        }
    }

    @Test
    @DisplayName("A parser that never asks for registries still parses from a bare reader with no world loaded")
    void plainParseNeedsNoRegistries(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        run.call("fixture/World", "setUp", null, null, false);
        assertEquals("plain", run.call("mod/Components", "plain", "plain"));
    }

    private static Map<String, byte[]> transformed(Path dir) throws Exception {
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oldMod());
        return BridgeHarness.transform("26.4", LegacyWorldCommands264::register, BridgeHarness.only(old, "mod/"), old);
    }

    private static BridgeHarness.Run run(Path dir) throws Exception {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), host(true));
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oldMod());
        Map<String, byte[]> mod = BridgeHarness.transform("26.4", LegacyWorldCommands264::register, BridgeHarness.only(old, "mod/"), host);
        return new BridgeHarness.Run(host, mod);
    }

    // The shape chattools has: a build context kept as a registry provider, and a codec parser made with the old withCodec.
    private static Map<String, String> oldMod() {
        Map<String, String> sources = host(false);
        put(sources, "mod/Components", """
                public class Components {
                    static final com.mojang.serialization.Codec<String> NAMED = (ops, value) -> value + " via " + ops;
                    private final net.minecraft.core.HolderLookup.Provider registries;
                    public Components(net.minecraft.commands.CommandBuildContext context) { this.registries = context; }
                    @SuppressWarnings({"unchecked", "rawtypes"})
                    public Object parse(String text) throws Exception {
                        net.minecraft.util.parsing.packrat.commands.Grammar<String> grammar = net.minecraft.util.parsing.packrat.commands.Grammar.text();
                        com.mojang.serialization.DynamicOps ops = registries.createSerializationContext(new Ops());
                        return grammar.withCodec(ops, net.minecraft.util.parsing.packrat.commands.Grammar.text(), NAMED, null)
                                .parseForCommands(new com.mojang.brigadier.StringReader(text));
                    }
                    public static Object plain(String text) throws Exception {
                        return net.minecraft.util.parsing.packrat.commands.Grammar.text().parseForCommands(new com.mojang.brigadier.StringReader(text));
                    }
                }
                """);
        put(sources, "mod/Ops", "public class Ops implements com.mojang.serialization.DynamicOps<Object> {}");
        return sources;
    }

    // 26.3 (old shapes) or 26.4 (new ones). 26.4's codec parser casts its state to one with registries, as the real one does.
    private static Map<String, String> host(boolean is264) {
        Map<String, String> sources = new HashMap<>();
        put(sources, "com/mojang/brigadier/StringReader", """
                public class StringReader {
                    private final String string;
                    public StringReader(String string) { this.string = string; }
                    public String getString() { return string; }
                }
                """);
        put(sources, "com/mojang/brigadier/exceptions/CommandSyntaxException", "public class CommandSyntaxException extends Exception {}");
        put(sources, "com/mojang/brigadier/exceptions/DynamicCommandExceptionType", "public class DynamicCommandExceptionType {}");
        put(sources, "com/mojang/serialization/DynamicOps", "public interface DynamicOps<T> {}");
        put(sources, "com/mojang/serialization/Codec", "public interface Codec<A> { A parse(DynamicOps<?> ops, Object value); }");
        put(sources, "net/minecraft/resources/RegistryOps", """
                public class RegistryOps<T> implements com.mojang.serialization.DynamicOps<T> {
                    private final Object registries;
                    public RegistryOps(Object registries) { this.registries = registries; }
                    public String toString() { return "ops(" + registries + ")"; }
                }
                """);
        put(sources, "net/minecraft/core/HolderGetter", """
                public interface HolderGetter<T> {
                    interface Provider {
                        default <V> net.minecraft.resources.RegistryOps<V> createSerializationContext(com.mojang.serialization.DynamicOps<V> ops) {
                            return new net.minecraft.resources.RegistryOps<>(this);
                        }
                    }
                }
                """);
        put(sources, "net/minecraft/core/HolderLookup", """
                public interface HolderLookup<T> extends HolderGetter<T> {
                    interface RegistryLookup<T> extends HolderLookup<T> { interface Delegate<T> extends RegistryLookup<T> {} }
                    interface Provider extends HolderGetter.Provider {}
                }
                """);
        put(sources, "net/minecraft/core/RegistryAccess", "public interface RegistryAccess extends HolderLookup.Provider { interface Frozen extends RegistryAccess {} }");
        put(sources, "net/minecraft/commands/CommandBuildContext", is264 ? "public interface CommandBuildContext {}"
                : "public interface CommandBuildContext extends net.minecraft.core.HolderLookup.Provider {}");
        put(sources, "net/minecraft/util/parsing/packrat/commands/CommandParserState", "public interface CommandParserState { com.mojang.brigadier.StringReader reader(); }");
        put(sources, "net/minecraft/util/parsing/packrat/commands/CommandArgumentParser", is264 ? """
                public interface CommandArgumentParser<S extends CommandParserState, T> {
                    T parseForCommands(S state) throws com.mojang.brigadier.exceptions.CommandSyntaxException;
                    static <S extends RegistryAwareState, T, O> CommandArgumentParser<S, T> withCodec(com.mojang.serialization.DynamicOps<O> ops,
                            CommandArgumentParser<? super S, O> valueParser, com.mojang.serialization.Codec<T> codec,
                            com.mojang.brigadier.exceptions.DynamicCommandExceptionType error) {
                        return state -> codec.parse(state.registries().createSerializationContext(ops), valueParser.parseForCommands(state));
                    }
                    interface RegistryAwareState extends CommandParserState { net.minecraft.core.HolderGetter.Provider registries(); }
                }
                """ : """
                public interface CommandArgumentParser<T> {
                    T parseForCommands(com.mojang.brigadier.StringReader reader) throws com.mojang.brigadier.exceptions.CommandSyntaxException;
                    default <R, O> CommandArgumentParser<R> withCodec(com.mojang.serialization.DynamicOps<O> ops, CommandArgumentParser<O> valueParser,
                            com.mojang.serialization.Codec<R> codec, com.mojang.brigadier.exceptions.DynamicCommandExceptionType error) {
                        return reader -> codec.parse(ops, valueParser.parseForCommands(reader));
                    }
                }
                """);
        put(sources, "net/minecraft/util/parsing/packrat/commands/Grammar", is264 ? """
                public final class Grammar<S extends CommandParserState, T> implements CommandArgumentParser<S, T> {
                    public static <S extends CommandParserState> Grammar<S, String> text() { return new Grammar<>(); }
                    @SuppressWarnings("unchecked")
                    public T parseForCommands(S state) { return (T) state.reader().getString(); }
                }
                """ : """
                public final class Grammar<T> implements CommandArgumentParser<T> {
                    public static Grammar<String> text() { return new Grammar<>(); }
                    @SuppressWarnings("unchecked")
                    public T parseForCommands(com.mojang.brigadier.StringReader reader) { return (T) reader.getString(); }
                }
                """);
        if (is264) worldFixtures(sources);
        return sources;
    }

    // The client, its world and the single-player server, which the registry lookup asks in turn, and a way to set them up.
    private static void worldFixtures(Map<String, String> sources) {
        put(sources, "net/minecraft/server/MinecraftServer", """
                public class MinecraftServer {
                    public net.minecraft.core.RegistryAccess.Frozen registries;
                    public boolean sameThread;
                    public net.minecraft.core.RegistryAccess.Frozen registryAccess() { return registries; }
                    public boolean isSameThread() { return sameThread; }
                }
                """);
        put(sources, "net/minecraft/client/server/IntegratedServer", "public class IntegratedServer extends net.minecraft.server.MinecraftServer {}");
        put(sources, "net/minecraft/client/multiplayer/ClientLevel", """
                public class ClientLevel {
                    public net.minecraft.core.RegistryAccess registries;
                    public net.minecraft.core.RegistryAccess registryAccess() { return registries; }
                }
                """);
        put(sources, "net/minecraft/client/Minecraft", """
                public class Minecraft {
                    public static Minecraft instance;
                    public net.minecraft.client.multiplayer.ClientLevel level;
                    public net.minecraft.client.server.IntegratedServer server;
                    public static Minecraft getInstance() { return instance; }
                    public net.minecraft.client.server.IntegratedServer getSingleplayerServer() { return server; }
                }
                """);
        put(sources, "fixture/World", """
                public class World {
                    public static Object registries(String name) {
                        return new net.minecraft.core.RegistryAccess.Frozen() { public String toString() { return name; } };
                    }
                    public static void setUp(String client, String server, Boolean onServerThread) {
                        if (client == null) { net.minecraft.client.Minecraft.instance = null; return; }
                        net.minecraft.client.Minecraft minecraft = new net.minecraft.client.Minecraft();
                        minecraft.level = new net.minecraft.client.multiplayer.ClientLevel();
                        minecraft.level.registries = (net.minecraft.core.RegistryAccess) registries(client);
                        minecraft.server = new net.minecraft.client.server.IntegratedServer();
                        minecraft.server.registries = (net.minecraft.core.RegistryAccess.Frozen) registries(server);
                        minecraft.server.sameThread = onServerThread;
                        net.minecraft.client.Minecraft.instance = minecraft;
                    }
                    // 26.4's build context, which is no registry provider. The mod is reached by name: it is compiled apart.
                    public static Object parse(String text) throws Exception {
                        net.minecraft.commands.CommandBuildContext context = new net.minecraft.commands.CommandBuildContext() {};
                        Class<?> components = Class.forName("mod.Components", true, World.class.getClassLoader());
                        Object made = components.getConstructor(net.minecraft.commands.CommandBuildContext.class).newInstance(context);
                        return components.getMethod("parse", String.class).invoke(made, text);
                    }
                }
                """);
    }

    private static void put(Map<String, String> sources, String name, String body) {
        String pkg = name.substring(0, name.lastIndexOf('/')).replace('/', '.');
        sources.put(name + ".java", "package " + pkg + ";\n" + body);
    }
}
