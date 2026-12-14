/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Old command suggestions on NeoForge 26.4 client and server commands, run on the real 26.4 client and NeoForge jars. */
class NeoForgeClientCommandSuggestions264Test {

    private static final Path HOST_264 = Path.of(System.getProperty("user.home"),
            "Development/Minecraft/RetroMod/.retromod-work/issuetest/v264/h264neo");
    private static final String HANDLER = "net.neoforged.neoforge.client.ClientCommandHandler";
    private static final String MERGE = "fixture.neo264.ClientCommandMerge";
    private static final String NODES = "com.retromod.legacyapi.minecraft.commands.LegacyCommandNodes";
    private static final String ENUM_ARGUMENT = "com.retromod.legacyapi.neoforge.server.command.LegacyEnumArgument";

    // NeoForge's handler as the rebuilt classes see it: on the stack while client commands register, and the source it
    // hands out. The real one reads the source from the running client, which a test does not have.
    private static final String HANDLER_SOURCE = """
            package net.neoforged.neoforge.client;

            public final class ClientCommandHandler {
                public static Object source;

                public static Object getSource() { return source; }

                // What a mod's listener of the client command registration event builds.
                public static Object register(java.util.concurrent.Callable<Object> listener) throws Exception {
                    return listener.call();
                }
            }
            """;

    // NeoForge 26.4's merge of client commands into the client's suggestion tree, as far as suggestions go: each node is
    // copied and its suggestion passed through NeoForge's converter. The converter answers a server-asked suggestion with
    // its own provider, which parses the client command dispatcher with the client command source and suggests there.
    private static final String MERGE_SOURCE = """
            package fixture.neo264;

            import com.mojang.brigadier.Command;
            import com.mojang.brigadier.CommandDispatcher;
            import com.mojang.brigadier.builder.ArgumentBuilder;
            import com.mojang.brigadier.builder.LiteralArgumentBuilder;
            import com.mojang.brigadier.builder.RequiredArgumentBuilder;
            import com.mojang.brigadier.suggestion.SuggestionProvider;
            import com.mojang.brigadier.tree.ArgumentCommandNode;
            import com.mojang.brigadier.tree.CommandNode;
            import com.mojang.brigadier.tree.LiteralCommandNode;
            import java.util.function.Function;

            @SuppressWarnings({"rawtypes", "unchecked"})
            public final class ClientCommandMerge {
                public static CommandDispatcher merge(CommandDispatcher client, Object clientSource,
                        Function<SuggestionProvider, SuggestionProvider> converter, Class<?> keptForm) {
                    CommandDispatcher merged = new CommandDispatcher();
                    copy(client.getRoot(), merged.getRoot(), provider -> {
                        SuggestionProvider converted = converter.apply(provider);
                        if (keptForm.isInstance(converted)) return converted;
                        return (context, builder) -> client.getCompletionSuggestions(client.parse(context.getInput(), clientSource));
                    });
                    return merged;
                }

                private static void copy(CommandNode from, CommandNode to, Function<SuggestionProvider, SuggestionProvider> converter) {
                    for (Object child : from.getChildren()) {
                        CommandNode node = (CommandNode) child;
                        ArgumentBuilder builder;
                        if (node instanceof ArgumentCommandNode argument) {
                            RequiredArgumentBuilder required = RequiredArgumentBuilder.argument(argument.getName(), argument.getType());
                            if (argument.getCustomSuggestions() != null) required.suggests(converter.apply(argument.getCustomSuggestions()));
                            builder = required;
                        } else {
                            builder = LiteralArgumentBuilder.literal(((LiteralCommandNode) node).getLiteral());
                        }
                        if (node.getCommand() != null) builder.executes(context -> 0);
                        CommandNode built = builder.build();
                        to.addChild(built);
                        copy(node, built, converter);
                    }
                }
            }
            """;

    @TempDir
    Path dir;

    @Test
    @DisplayName("A client command with NeoForge's old enum argument lists its constants on the client")
    void anEnumArgumentOnAClientCommandListsItsConstants() throws Throwable {
        try (Host host = Host.start(dir)) {
            Object argument = host.type(ENUM_ARGUMENT).getMethod("enumArgument", Class.class).invoke(null, java.time.DayOfWeek.class);
            // Falling Leaves builds its client command this way in its client command listener.
            Object node = host.registerClientCommand(() -> host.nodes("brigadierArgument", "day", argument));

            Object merged = host.mergeAsClientCommand("leaves", node);
            assertEquals(List.of("FRIDAY", "MONDAY", "SATURDAY", "SUNDAY", "THURSDAY", "TUESDAY", "WEDNESDAY"),
                    host.suggest(merged, "leaves "));
            assertEquals(List.of("THURSDAY", "TUESDAY"), host.suggest(merged, "leaves t"));
        }
    }

    @Test
    @DisplayName("A plain suggestion on a client command runs on the client with NeoForge's client command source")
    void aPlainSuggestionOnAClientCommandRunsWithTheClientCommandSource() throws Throwable {
        try (Host host = Host.start(dir)) {
            List<Object> sources = new ArrayList<>();
            Object provider = host.recordingProvider(sources);
            Object node = host.registerClientCommand(() -> host.suggests(host.nodes("brigadierArgument", "name", host.word()), provider));

            assertEquals(List.of("alpha"), host.suggest(host.mergeAsClientCommand("old", node), "old "));
            assertEquals(1, sources.size());
            assertSame(host.clientCommandSource, sources.get(0), "the old provider gets the source NeoForge 26.3 gave it");

            // Round 3 gave every node the server-asked form, which NeoForge runs with a source Minecraft's wrapper refuses.
            Object serverAsked = host.suggests(host.nodes("brigadierArgument", "name", host.word()), provider);
            Object mergedServerAsked = host.mergeAsClientCommand("old", serverAsked);
            Throwable failure = assertThrows(Throwable.class, () -> host.suggest(mergedServerAsked, "old "));
            assertEquals("java.lang.UnsupportedOperationException", failure.getClass().getName(), failure.toString());
        }
    }

    @Test
    @DisplayName("On server commands the enum argument sends its constants and a plain suggestion still asks the server")
    void serverCommandsKeepTheirNetworkForms() throws Throwable {
        try (Host host = Host.start(dir)) {
            Object argument = host.type(ENUM_ARGUMENT).getMethod("enumArgument", Class.class).invoke(null, java.time.DayOfWeek.class);
            Object enumSuggestion = host.customSuggestion(host.nodes("argument", "day", argument));
            assertTrue(host.type("net.minecraft.commands.suggestions.SuggestLiteralString").isInstance(enumSuggestion),
                    "every client, vanilla ones included, reads Minecraft's literal suggestion: " + enumSuggestion);

            List<Object> sources = new ArrayList<>();
            Object node = host.suggests(host.nodes("argument", "name", host.word()), host.recordingProvider(sources));
            assertTrue(host.asksServer(host.customSuggestion(node)), "a server command's client asks the server");
            // A Fabric client command keeps this form and suggests on the client's context, which has no server.
            Object clientContext = host.suggestionContext();
            assertEquals(List.of("alpha"), host.suggest(host.dispatcher("old", node), "old ", clientContext));
            assertEquals(List.of(clientContext), sources);
        }
    }

    /** What a mod's client command listener does. */
    private interface Listener {
        Object build() throws Throwable;
    }

    /** The real 26.4 jars, with Retromod's rebuilt classes and the two fixtures defined over them. */
    private static final class Host implements AutoCloseable {
        private final URLClassLoader jars;
        private final ClassLoader loader;
        final Object clientCommandSource;

        private Host(URLClassLoader jars, ClassLoader loader) throws Exception {
            this.jars = jars;
            this.loader = loader;
            this.clientCommandSource = commandSourceStack();
            type(HANDLER).getField("source").set(null, clientCommandSource);
        }

        static Host start(Path work) throws Exception {
            assumeTrue(Files.isRegularFile(HOST_264.resolve("client-26.4.jar"))
                    && Files.isRegularFile(HOST_264.resolve("neoforge-26.4.0.0-beta-universal.jar")), "no NeoForge 26.4 host jars");
            List<URL> urls = new ArrayList<>();
            try (Stream<Path> files = Files.list(HOST_264)) {
                for (Path jar : files.filter(path -> path.toString().endsWith(".jar")).sorted().toList()) urls.add(jar.toUri().toURL());
            }
            URLClassLoader jars = new URLClassLoader(urls.toArray(URL[]::new), ClassLoader.getPlatformClassLoader());
            Map<String, byte[]> fixtures = compile(work, HOST_264.resolve("brigadier-1.3.11.jar"));
            return new Host(jars, new RebuiltFirst(fixtures, jars));
        }

        Class<?> type(String name) throws ClassNotFoundException {
            // Only loaded: initializing a game class here would run code that needs a bootstrapped game.
            return Class.forName(name, false, loader);
        }

        Object nodes(String factory, String name, Object argumentType) throws Throwable {
            return invoke(type(NODES).getMethod(factory, String.class, type("com.mojang.brigadier.arguments.ArgumentType")),
                    null, name, argumentType);
        }

        Object suggests(Object builder, Object provider) throws Throwable {
            return invoke(type(NODES).getMethod("suggests", type("com.mojang.brigadier.builder.RequiredArgumentBuilder"),
                    type("com.mojang.brigadier.suggestion.SuggestionProvider")), null, builder, provider);
        }

        Object word() throws Exception {
            return type("com.mojang.brigadier.arguments.StringArgumentType").getMethod("word").invoke(null);
        }

        // Builds a node while NeoForge's handler is on the stack, as its client command registration event runs.
        Object registerClientCommand(Listener listener) throws Throwable {
            Callable<Object> call = () -> {
                try {
                    return listener.build();
                } catch (Exception | Error e) {
                    throw e;
                } catch (Throwable t) {
                    throw new IllegalStateException(t);
                }
            };
            return invoke(type(HANDLER).getMethod("register", Callable.class), null, call);
        }

        // A client command dispatcher with the node under a literal, merged as NeoForge 26.4 merges client commands.
        Object mergeAsClientCommand(String literal, Object node) throws Throwable {
            Method converter = neoForgeConverter();
            Function<Object, Object> convert = provider -> {
                try {
                    return converter.invoke(null, provider);
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            };
            Class<?> dispatcher = type("com.mojang.brigadier.CommandDispatcher");
            return invoke(type(MERGE).getMethod("merge", dispatcher, Object.class, Function.class, Class.class), null,
                    dispatcher(literal, node), clientCommandSource, convert,
                    type("net.minecraft.commands.suggestions.CustomSuggestion$BrigadierWrapper"));
        }

        // NeoForge's converter of a client command's suggestion, the one private static lambda of that shape.
        private Method neoForgeConverter() throws Exception {
            Class<?> provider = Class.forName("com.mojang.brigadier.suggestion.SuggestionProvider", false, jars);
            for (Method method : Class.forName(HANDLER, false, jars).getDeclaredMethods()) {
                if (method.isSynthetic() && Modifier.isStatic(method.getModifiers()) && method.getReturnType() == provider
                        && method.getParameterCount() == 1 && method.getParameterTypes()[0] == provider) {
                    method.setAccessible(true);
                    return method;
                }
            }
            throw new IllegalStateException("NeoForge 26.4's client command handler has no suggestion converter");
        }

        Object dispatcher(String literal, Object node) throws Exception {
            Class<?> dispatcher = type("com.mojang.brigadier.CommandDispatcher");
            Class<?> literalBuilder = type("com.mojang.brigadier.builder.LiteralArgumentBuilder");
            Class<?> argumentBuilder = type("com.mojang.brigadier.builder.ArgumentBuilder");
            Class<?> command = type("com.mojang.brigadier.Command");
            argumentBuilder.getMethod("executes", command).invoke(node,
                    Proxy.newProxyInstance(loader, new Class<?>[] {command}, (proxy, method, args) -> 1));
            Object root = literalBuilder.getMethod("literal", String.class).invoke(null, literal);
            argumentBuilder.getMethod("then", argumentBuilder).invoke(root, node);
            Object result = dispatcher.getConstructor().newInstance();
            dispatcher.getMethod("register", literalBuilder).invoke(result, root);
            return result;
        }

        // What the client lists while the player types, on the client's own suggestion context.
        List<String> suggest(Object dispatcher, String input) throws Throwable {
            return suggest(dispatcher, input, suggestionContext());
        }

        List<String> suggest(Object dispatcher, String input, Object source) throws Throwable {
            Class<?> type = type("com.mojang.brigadier.CommandDispatcher");
            Object parse = type.getMethod("parse", String.class, Object.class).invoke(dispatcher, input, source);
            Object future = invoke(type.getMethod("getCompletionSuggestions", type("com.mojang.brigadier.ParseResults")),
                    dispatcher, parse);
            Object suggestions = ((CompletableFuture<?>) future).get();
            List<String> texts = new ArrayList<>();
            for (Object suggestion : (List<?>) suggestions.getClass().getMethod("getList").invoke(suggestions)) {
                texts.add((String) suggestion.getClass().getMethod("getText").invoke(suggestion));
            }
            return texts;
        }

        Object customSuggestion(Object builder) throws Exception {
            Object provider = builder.getClass().getMethod("getSuggestionsProvider").invoke(builder);
            return type("net.minecraft.commands.suggestions.CustomSuggestion")
                    .getMethod("unwrapOrThrow", type("com.mojang.brigadier.suggestion.SuggestionProvider")).invoke(null, provider);
        }

        boolean asksServer(Object customSuggestion) throws Exception {
            Object serializable = type("net.minecraft.commands.suggestions.CustomSuggestion").getMethod("serializable")
                    .invoke(customSuggestion);
            Object networkType = type("net.minecraft.commands.suggestions.SerializableCustomSuggestion").getMethod("type")
                    .invoke(serializable);
            return networkType == type("net.minecraft.commands.suggestions.AskServer").getField("TYPE").get(null);
        }

        // An old mod's plain provider: it suggests one word and records the source it was asked with.
        Object recordingProvider(List<Object> sources) throws Exception {
            Class<?> provider = type("com.mojang.brigadier.suggestion.SuggestionProvider");
            return Proxy.newProxyInstance(loader, new Class<?>[] {provider}, (proxy, method, args) -> {
                if (!method.getName().equals("getSuggestions")) return method.getName().equals("toString") ? "old provider" : null;
                sources.add(args[0].getClass().getMethod("getSource").invoke(args[0]));
                Object builder = args[1];
                builder.getClass().getMethod("suggest", String.class).invoke(builder, "alpha");
                return builder.getClass().getMethod("buildFuture").invoke(builder);
            });
        }

        // The client's suggestion context: it suggests for the player and has no server.
        Object suggestionContext() throws Exception {
            Class<?> context = type("net.minecraft.commands.suggestions.SuggestionContext");
            assertFalse(context.isInstance(clientCommandSource), "NeoForge's client command source is no suggestion context");
            return Proxy.newProxyInstance(loader, new Class<?>[] {context}, (proxy, method, args) -> switch (method.getName()) {
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                case "toString" -> "client suggestion context";
                default -> null;
            });
        }

        // A command source like NeoForge's client command source, which extends Minecraft's command source.
        private Object commandSourceStack() throws Exception {
            Class<?> vec3 = type("net.minecraft.world.phys.Vec3");
            Class<?> vec2 = type("net.minecraft.world.phys.Vec2");
            Class<?> permissions = type("net.minecraft.server.permissions.PermissionSet");
            Class<?> component = type("net.minecraft.network.chat.Component");
            Class<?> commandSource = type("net.minecraft.commands.CommandSource");
            return type("net.minecraft.commands.CommandSourceStack").getConstructor(commandSource, vec3, vec2,
                    type("net.minecraft.server.level.ServerLevel"), permissions, component, type("net.minecraft.server.MinecraftServer"))
                    .newInstance(commandSource.getField("NULL").get(null), vec3.getField("ZERO").get(null),
                            vec2.getField("ZERO").get(null), null, permissions.getField("ALL_PERMISSIONS").get(null),
                            component.getMethod("literal", String.class).invoke(null, "client"), null);
        }

        private static Object invoke(Method method, Object target, Object... args) throws Throwable {
            try {
                return method.invoke(target, args);
            } catch (InvocationTargetException e) {
                Throwable cause = e.getCause();
                while (cause instanceof InvocationTargetException || cause instanceof java.lang.reflect.UndeclaredThrowableException
                        || (cause instanceof IllegalStateException && cause.getCause() instanceof InvocationTargetException)) {
                    cause = cause.getCause();
                }
                throw cause;
            }
        }

        @Override
        public void close() throws Exception {
            jars.close();
        }
    }

    // The fixtures' class files by binary name, compiled against the 26.4 host's brigadier.
    private static Map<String, byte[]> compile(Path work, Path brigadier) throws Exception {
        Path out = work.resolve("classes");
        List<String> args = new ArrayList<>(List.of("-d", out.toString(), "--release", "17", "-nowarn", "-cp", brigadier.toString()));
        for (Map.Entry<String, String> source : Map.of(HANDLER, HANDLER_SOURCE, MERGE, MERGE_SOURCE).entrySet()) {
            Path file = work.resolve("src").resolve(source.getKey().replace('.', '/') + ".java");
            Files.createDirectories(file.getParent());
            Files.writeString(file, source.getValue());
            args.add(file.toString());
        }
        ByteArrayOutputStream errors = new ByteArrayOutputStream();
        int status = ToolProvider.getSystemJavaCompiler().run(null, null, errors, args.toArray(String[]::new));
        if (status != 0) throw new IllegalStateException("The NeoForge 26.4 fixtures did not compile:\n" + errors);
        Map<String, byte[]> classes = new HashMap<>();
        try (Stream<Path> files = Files.walk(out)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".class")).toList()) {
                String name = out.relativize(file).toString().replace(File.separatorChar, '.');
                classes.put(name.substring(0, name.length() - ".class".length()), Files.readAllBytes(file));
            }
        }
        return classes;
    }

    // Defines the fixtures and Retromod's classes itself, so they link against the host jars; the rest comes from them.
    private static final class RebuiltFirst extends ClassLoader {
        private final Map<String, byte[]> fixtures;

        RebuiltFirst(Map<String, byte[]> fixtures, ClassLoader host) {
            super(host);
            this.fixtures = fixtures;
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                Class<?> loaded = findLoadedClass(name);
                if (loaded != null) return loaded;
                byte[] bytes = fixtures.containsKey(name) ? fixtures.get(name) : retromodClass(name);
                if (bytes == null) return super.loadClass(name, resolve);
                return defineClass(name, bytes, 0, bytes.length);
            }
        }

        private static byte[] retromodClass(String name) {
            if (!name.startsWith("com.retromod.")) return null;
            try (InputStream in = NeoForgeClientCommandSuggestions264Test.class.getClassLoader()
                    .getResourceAsStream(name.replace('.', '/') + ".class")) {
                return in == null ? null : in.readAllBytes();
            } catch (java.io.IOException e) {
                throw new IllegalStateException("Could not read " + name, e);
            }
        }
    }
}
