/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26;

import com.retromod.core.ModVersionDetector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.loaderapi.CliHarness;
import com.retromod.loaderapi.LoaderApiFixtures;
import com.retromod.util.McReflect;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.jar.JarFile;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Old suggestions on 26.4: a stand-in sent as a plain string lists its choices, and client commands suggest on the client. */
class StringStandInSuggestions264Test {

    private static final String NODES = "com.retromod.legacyapi.minecraft.commands.LegacyCommandNodes";
    private static final String STAND_IN = "fixture.standin264.WordStandIn";
    private static final String CLIENT_COMMANDS = "net.neoforged.neoforge.client.ClientCommandHandler";
    private static final String ENUM_MOD = "fixture/enum264/EnumCommands";
    private static final String REBUILT_ENUM = "com/retromod/legacyapi/neoforge/server/command/LegacyEnumArgument";

    // A stand-in shaped like the rebuilt enum argument: clients see the host's word, and its examples are all its choices.
    private static final String STAND_IN_SOURCE = """
            package fixture.standin264;

            import com.mojang.brigadier.StringReader;
            import java.util.Collection;
            import java.util.List;
            import net.minecraft.commands.arguments.SerializableArgument;
            import net.minecraft.commands.arguments.StringArgument;

            public final class WordStandIn implements SerializableArgument.BrigadierWrapper<String> {
                @SuppressWarnings("unchecked")
                @Override public SerializableArgument<String> argument() {
                    return ((SerializableArgument.BrigadierWrapper<String>) StringArgument.word()).argument();
                }
                @Override public String parse(StringReader reader) { return reader.readRemaining(); }
                @Override public Collection<String> getExamples() { return List.of("MONDAY", "TUESDAY"); }
            }
            """;

    // NeoForge's client command handler, only as far as these tests need it: it registers client commands while it is
    // on the stack, hands out the client command source, and suggests on a client command the way NeoForge 26.4 does.
    private static final String NEOFORGE_CLIENT_COMMANDS_SOURCE = """
            package net.neoforged.neoforge.client;

            import com.mojang.brigadier.context.CommandContext;
            import com.mojang.brigadier.suggestion.SuggestionProvider;
            import java.util.function.Supplier;
            import net.minecraft.commands.CommandSourceStack;
            import net.minecraft.commands.suggestions.AskServer;
            import net.minecraft.commands.suggestions.CustomSuggestion;

            public final class ClientCommandHandler {
                public static final CommandSourceStack SOURCE = new CommandSourceStack(null, null);

                public static CommandSourceStack getSource() { return SOURCE; }

                // What a mod's listener of the client command registration event builds.
                public static Object register(Supplier<Object> listener) { return listener.get(); }

                // A server-asked suggestion is run on the client dispatcher with the client command source; any other
                // form is handed to the client's suggestion tree as it is.
                @SuppressWarnings({"rawtypes", "unchecked"})
                public static SuggestionProvider merge(SuggestionProvider provider) {
                    CustomSuggestion suggestion = ((CustomSuggestion.BrigadierWrapper) provider).suggestion();
                    if (suggestion.serializable().type() != AskServer.TYPE) return suggestion.toBrigadier();
                    return (context, builder) -> provider.getSuggestions(new CommandContext<>(getSource()), builder);
                }
            }
            """;

    // NeoForge 26.3's enum argument, only as far as the fixture mod calls it.
    private static final String NEOFORGE_263_ENUM = """
            package net.neoforged.neoforge.server.command;

            import com.mojang.brigadier.StringReader;
            import com.mojang.brigadier.arguments.ArgumentType;

            public class EnumArgument<T extends Enum<T>> implements ArgumentType<T> {
                public static <R extends Enum<R>> EnumArgument<R> enumArgument(Class<R> enumClass) { return null; }
                @Override public T parse(StringReader reader) { return null; }
            }
            """;

    // A NeoForge mod built for 26.3 with a server command that takes a day of the week.
    private static final String ENUM_MOD_SOURCE = """
            package fixture.enum264;

            import net.minecraft.commands.Commands;
            import net.neoforged.neoforge.server.command.EnumArgument;

            public final class EnumCommands {
                public static Object day() {
                    return Commands.argument("day", EnumArgument.enumArgument(java.time.DayOfWeek.class));
                }
            }
            """;

    private String savedHost;

    @TempDir
    Path dir;

    @AfterEach
    void tearDown() {
        RetromodTransformer.getInstance().clearRedirectsForTesting();
        if (savedHost != null) RetromodVersion.TARGET_MC_VERSION = savedHost;
        McReflect.setForceNeoForge(false);
        ModVersionDetector.setDefaultPreferredLoader(null);
    }

    @Test
    @DisplayName("The node of a stand-in sent as a string lists its choices, which every client suggests itself")
    void aStandInSentAsAStringListsItsChoices() throws Throwable {
        try (Host264RowsTest.Host264 host = Host264RowsTest.Host264.start()) {
            ClassLoader fixture = host.defineMod(compile("standin", STAND_IN, STAND_IN_SOURCE));
            Object standIn = Class.forName(STAND_IN, true, fixture).getConstructor().newInstance();
            for (String factory : List.of("argument", "brigadierArgument")) {
                Object builder = nodes(host, factory, "day", standIn);
                assertSame(standIn, builder.getClass().getMethod("getType").invoke(builder), "the stand-in is already 26.4's form");
                Object provider = builder.getClass().getMethod("getSuggestionsProvider").invoke(builder);
                Object suggestion = suggestionOf(host, provider, factory);
                Class<?> literal = host.type("net.minecraft.commands.suggestions.SuggestLiteralString");
                assertTrue(literal.isInstance(suggestion), factory + " gives the node Minecraft's literal suggestion: " + suggestion);
                assertEquals(List.of("MONDAY", "TUESDAY"), literal.getMethod("values").invoke(suggestion));
                assertFalse(asksServer(host, suggestion), "no client has to ask a server for the choices");
            }
        }
    }

    @Test
    @DisplayName("A NeoForge client command with a stand-in suggests its choices on the client, never through the server form")
    void aNeoForgeClientCommandStandInSuggestsOnTheClient() throws Throwable {
        try (Host264RowsTest.Host264 host = Host264RowsTest.Host264.start()) {
            Map<String, byte[]> classes = new LinkedHashMap<>(compile("standin", STAND_IN, STAND_IN_SOURCE));
            classes.putAll(compile("neoclient", CLIENT_COMMANDS, NEOFORGE_CLIENT_COMMANDS_SOURCE));
            ClassLoader fixture = host.defineMod(classes);
            Object standIn = Class.forName(STAND_IN, true, fixture).getConstructor().newInstance();
            Object builder = registerClientCommand(fixture, () -> nodes(host, "brigadierArgument", "day", standIn));
            Object merged = mergeClientSuggestion(fixture, builder.getClass().getMethod("getSuggestionsProvider").invoke(builder));
            // Round 3's server-asked form reached the client dispatcher here, whose source Minecraft's wrapper refuses.
            assertNotNull(suggest(host, merged, clientSuggestionContext(host)), "the client lists the choices itself");
        }
    }

    @Test
    @DisplayName("A plain suggestion on a NeoForge client command runs on the client with NeoForge's client command source")
    void aNeoForgeClientCommandSuggestionRunsOnTheClient() throws Throwable {
        try (Host264RowsTest.Host264 host = Host264RowsTest.Host264.start()) {
            ClassLoader fixture = host.defineMod(compile("neoclient", CLIENT_COMMANDS, NEOFORGE_CLIENT_COMMANDS_SOURCE));
            List<Object> sources = new ArrayList<>();
            Object provider = recordingProvider(host, sources);
            Object word = host.type("com.mojang.brigadier.arguments.StringArgumentType").getMethod("word").invoke(null);
            Object builder = registerClientCommand(fixture, () -> suggests(host, nodes(host, "brigadierArgument", "x", word), provider));
            Object wrapped = builder.getClass().getMethod("getSuggestionsProvider").invoke(builder);
            assertFalse(asksServer(host, suggestionOf(host, wrapped, "a client command")),
                    "NeoForge runs a server-asked suggestion with a source Minecraft's suggestion wrapper refuses");

            Object merged = mergeClientSuggestion(fixture, wrapped);
            suggest(host, merged, clientSuggestionContext(host));
            assertEquals(List.of(Class.forName(CLIENT_COMMANDS, true, fixture).getField("SOURCE").get(null)), sources,
                    "the old provider gets the client command source NeoForge 26.3 gave it");
        }
    }

    @Test
    @DisplayName("A plain suggestion built outside NeoForge's client commands still asks the server, and runs without one")
    void aPlainSuggestionElsewhereAsksTheServerAndRunsOnAFabricClient() throws Throwable {
        try (Host264RowsTest.Host264 host = Host264RowsTest.Host264.start()) {
            List<Object> sources = new ArrayList<>();
            Object word = host.type("com.mojang.brigadier.arguments.StringArgumentType").getMethod("word").invoke(null);
            Object builder = suggests(host, nodes(host, "argument", "x", word), recordingProvider(host, sources));
            Object wrapped = builder.getClass().getMethod("getSuggestionsProvider").invoke(builder);
            assertTrue(asksServer(host, suggestionOf(host, wrapped, "a server command")), "server commands still ask the server");

            // A Fabric client command keeps the node as it is and suggests on the client's context, which has no server.
            Object clientContext = clientSuggestionContext(host);
            suggest(host, wrapped, clientContext);
            assertEquals(List.of(clientContext), sources, "the old provider runs on the client without a server");
        }
    }

    @Test
    @DisplayName("Minecraft's own string arguments keep no suggestion of their own, as before")
    void hostStringArgumentsKeepNoSuggestion() throws Throwable {
        try (Host264RowsTest.Host264 host = Host264RowsTest.Host264.start()) {
            Object word = host.type("com.mojang.brigadier.arguments.StringArgumentType").getMethod("word").invoke(null);
            Object builder = nodes(host, "argument", "name", word);
            assertEquals("word", String.valueOf(builder.getClass().getMethod("getType").invoke(builder)));
            assertNull(builder.getClass().getMethod("getSuggestionsProvider").invoke(builder),
                    "a host string's suggestions stay what the mod sets");
        }
    }

    @Test
    @DisplayName("A NeoForge 26.3 enum command translated for 26.4 builds its node through the rebuilt argument")
    void aNeoForgeEnumCommandUsesTheRebuiltArgument() throws Exception {
        savedHost = RetromodVersion.TARGET_MC_VERSION;
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("META-INF/neoforge.mods.toml", ("modLoader=\"javafml\"\nloaderVersion=\"[1,)\"\nlicense=\"MIT\"\n"
                + "[[mods]]\nmodId=\"enum264\"\nversion=\"1.0\"\n[[dependencies.enum264]]\nmodId=\"minecraft\"\n"
                + "type=\"required\"\nversionRange=\"[26.3,26.4)\"\n").getBytes(StandardCharsets.UTF_8));
        Path api = dir.resolve("api");
        writeAndCompile(api, "net/neoforged/neoforge/server/command/EnumArgument.java", NEOFORGE_263_ENUM,
                Host264RowsTest.Host264.compiledHost().toString());
        Path mod = dir.resolve("mod");
        writeAndCompile(mod, "fixture/enum264/EnumCommands.java", ENUM_MOD_SOURCE,
                Host264RowsTest.Host264.compiledHost() + File.pathSeparator + api);
        entries.put(ENUM_MOD + ".class", Files.readAllBytes(mod.resolve(ENUM_MOD + ".class")));
        Path input = dir.resolve("enum264.jar");
        Files.write(input, LoaderApiFixtures.jar(entries));
        Path output = dir.resolve("enum264-26.4.jar");
        // What --target-loader sets before the command runs.
        ModVersionDetector.setDefaultPreferredLoader("neoforge");
        McReflect.setForceNeoForge(true);
        CliHarness.transform(input, output, "26.4");

        Map<String, byte[]> out = new HashMap<>();
        try (JarFile jar = new JarFile(output.toFile())) {
            for (var it = jar.entries(); it.hasMoreElements(); ) {
                var entry = it.nextElement();
                if (entry.getName().endsWith(".class")) out.put(entry.getName(), jar.getInputStream(entry).readAllBytes());
            }
        }
        List<String> calls = staticCalls(out.get(ENUM_MOD + ".class"));
        assertTrue(calls.stream().anyMatch(call -> call.endsWith(REBUILT_ENUM + ".enumArgument")), calls.toString());
        assertTrue(calls.stream().anyMatch(call -> call.endsWith("minecraft/commands/LegacyCommandNodes.argument")),
                "the node is built through the helper that adds the constants as suggestions: " + calls);

        // The embedded copy is a 26.4 argument wrapper whose network form is the host's word argument.
        String embedded = out.keySet().stream().filter(name -> name.endsWith(REBUILT_ENUM + ".class")).findFirst().orElse(null);
        assertNotNull(embedded, "the rebuilt argument travels with the mod: " + out.keySet());
        ClassNode rebuilt = node(out.get(embedded));
        assertTrue(rebuilt.interfaces.contains("net/minecraft/commands/arguments/SerializableArgument$BrigadierWrapper"),
                rebuilt.interfaces.toString());
        assertTrue(staticCalls(out.get(embedded)).contains("net/minecraft/commands/arguments/StringArgument.word"),
                "argument() hands clients the host's word argument");
    }

    // ---- helpers ----

    private static Object nodes(Host264RowsTest.Host264 host, String factory, String name, Object type) throws Throwable {
        Class<?> argumentType = host.type("com.mojang.brigadier.arguments.ArgumentType");
        try {
            return host.type(NODES).getMethod(factory, String.class, argumentType).invoke(null, name, type);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private static Object suggests(Host264RowsTest.Host264 host, Object builder, Object provider) throws Throwable {
        Class<?> required = host.type("com.mojang.brigadier.builder.RequiredArgumentBuilder");
        Class<?> providerType = host.type("com.mojang.brigadier.suggestion.SuggestionProvider");
        try {
            return host.type(NODES).getMethod("suggests", required, providerType).invoke(null, builder, provider);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    // The custom suggestion inside a node's provider, which 26.4 requires to be its own wrapper.
    private static Object suggestionOf(Host264RowsTest.Host264 host, Object provider, String what) throws Exception {
        Class<?> wrapper = host.type("net.minecraft.commands.suggestions.CustomSuggestion$BrigadierWrapper");
        assertTrue(wrapper.isInstance(provider), what + " gives the node a custom suggestion: " + provider);
        return wrapper.getMethod("suggestion").invoke(provider);
    }

    private static boolean asksServer(Host264RowsTest.Host264 host, Object suggestion) throws Exception {
        Object serializable = host.type("net.minecraft.commands.suggestions.CustomSuggestion").getMethod("serializable")
                .invoke(suggestion);
        Object type = host.type("net.minecraft.commands.suggestions.SerializableCustomSuggestion").getMethod("type")
                .invoke(serializable);
        return type == host.type("net.minecraft.commands.suggestions.AskServer").getField("TYPE").get(null);
    }

    // An old mod's plain provider that records the source it was asked with.
    private static Object recordingProvider(Host264RowsTest.Host264 host, List<Object> sources) throws Exception {
        Class<?> type = host.type("com.mojang.brigadier.suggestion.SuggestionProvider");
        Object empty = host.type("com.mojang.brigadier.suggestion.Suggestions").getMethod("empty").invoke(null);
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (proxy, method, args) -> {
            if (!method.getName().equals("getSuggestions")) return method.getName().equals("toString") ? "old provider" : null;
            sources.add(args[0].getClass().getMethod("getSource").invoke(args[0]));
            return empty;
        });
    }

    private interface Build {
        Object get() throws Throwable;
    }

    // Builds a node the way a mod's client command listener does, while NeoForge's handler is on the stack.
    private static Object registerClientCommand(ClassLoader fixture, Build build) throws Throwable {
        Supplier<Object> listener = () -> {
            try {
                return build.get();
            } catch (Throwable t) {
                throw new IllegalStateException(t);
            }
        };
        try {
            return Class.forName(CLIENT_COMMANDS, true, fixture).getMethod("register", Supplier.class).invoke(null, listener);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private static Object mergeClientSuggestion(ClassLoader fixture, Object provider) throws Throwable {
        Class<?> handler = Class.forName(CLIENT_COMMANDS, true, fixture);
        try {
            return handler.getMethod("merge", handler.getClassLoader().loadClass(
                    "com.mojang.brigadier.suggestion.SuggestionProvider")).invoke(null, provider);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private static Object suggest(Host264RowsTest.Host264 host, Object provider, Object source) throws Throwable {
        Object context = host.type("com.mojang.brigadier.context.CommandContext").getConstructor(Object.class).newInstance(source);
        Object builder = host.type("com.mojang.brigadier.suggestion.SuggestionsBuilder").getConstructor().newInstance();
        try {
            return provider.getClass().getMethod("getSuggestions", context.getClass(), builder.getClass())
                    .invoke(provider, context, builder);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    // A client command's suggestion context: a suggestion context that has no server.
    private static Object clientSuggestionContext(Host264RowsTest.Host264 host) throws Exception {
        Class<?> type = host.type("net.minecraft.commands.suggestions.SuggestionContext");
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (proxy, method, args) ->
                switch (method.getName()) {
                    case "toString" -> "client suggestion context";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> null;
                });
    }

    /** The fixture's class files, compiled against the fake 26.4 host. */
    private Map<String, byte[]> compile(String folder, String className, String source) throws Exception {
        Path out = dir.resolve(folder);
        writeAndCompile(out, className.replace('.', '/') + ".java", source, Host264RowsTest.Host264.compiledHost().toString());
        Map<String, byte[]> classes = new LinkedHashMap<>();
        try (Stream<Path> files = Files.walk(out)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".class")).toList()) {
                String name = out.relativize(file).toString().replace(File.separatorChar, '/');
                classes.put(name.substring(0, name.length() - ".class".length()), Files.readAllBytes(file));
            }
        }
        return classes;
    }

    private static void writeAndCompile(Path out, String relative, String source, String classPath) throws Exception {
        Path file = out.resolve("src").resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, source);
        ByteArrayOutputStream errors = new ByteArrayOutputStream();
        int status = ToolProvider.getSystemJavaCompiler().run(null, null, errors, "-d", out.toString(), "--release", "17",
                "-nowarn", "-cp", classPath, file.toString());
        if (status != 0) throw new IllegalStateException("The fixture did not compile:\n" + errors);
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static List<String> staticCalls(byte[] bytes) {
        List<String> calls = new ArrayList<>();
        for (MethodNode method : node(bytes).methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name);
            }
        }
        return calls;
    }

    // A player's suggestion context on the server, as the fake host builds it.
    private static Object playerSuggestionContext(Host264RowsTest.Host264 host) throws Exception {
        Class<?> levels = host.type("net.minecraft.server.permissions.PermissionLevel");
        Object permissions = host.type("net.minecraft.server.permissions.LevelBasedPermissionSet").getConstructor(levels)
                .newInstance(levels.getField("ALL").get(null));
        Class<?> set = host.type("net.minecraft.server.permissions.PermissionSet");
        Class<?> player = host.type("net.minecraft.server.level.ServerPlayer");
        return host.type("net.minecraft.commands.ServerPlayerSuggestionContext").getConstructor(player, set)
                .newInstance(player.getConstructor(set).newInstance(permissions), permissions);
    }
}
