/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** The old parse results a rebuilt command hook reads on 26.4 carry the command source and the whole parse, as on 26.3. */
class LegacyCommandParseResults264Test {

    private static final Path HOST = Path.of(System.getProperty("user.home"),
            "Development/Minecraft/RetroMod/.retromod-work/issuetest/v264/h264fab");
    private static final String HELPER = "com.retromod.legacyapi.minecraft.commands.LegacyCommandParseResults264";

    @Test
    @DisplayName("Every level of an execute-style redirect gets the command source; nodes, arguments, ranges and text are 26.4's")
    void everyLevelCarriesTheSource() throws Exception {
        try (Host host = host()) {
            Object parsed = host.parse("run say hello there", "parse-context");
            Object rebuilt = host.call("withSource", new Class<?>[] {host.type("com.mojang.brigadier.ParseResults"), Object.class},
                    parsed, "player");

            Object top = get(rebuilt, "getContext");
            Object child = get(top, "getChild");
            assertNotNull(child, "the redirect parsed the rest into a child level");
            assertEquals("player", get(top, "getSource"));
            assertEquals("player", get(child, "getSource"), "26.3's parse gave the child the same source");
            assertEquals("player", get(get(top, "getLastChild"), "getSource"), "CraterLib reads the last child's source");
            Object original = get(parsed, "getContext");
            assertEquals(names(original), names(top));
            assertEquals(names(get(original, "getChild")), names(child));
            assertEquals(get(original, "getRange"), get(top, "getRange"));
            assertEquals(get(get(original, "getChild"), "getRange"), get(child, "getRange"));
            assertEquals(((Map<?, ?>) get(get(original, "getChild"), "getArguments")).keySet(), ((Map<?, ?>) get(child, "getArguments")).keySet());
            assertSame(get(get(original, "getChild"), "getCommand"), get(child, "getCommand"));
            assertSame(get(parsed, "getReader"), get(rebuilt, "getReader"));
            assertEquals("run say hello there", get(get(rebuilt, "getReader"), "getString"));
            // The argument a listener reads by name, as CraterLib's target and message readers do.
            Object context = top.getClass().getMethod("build", String.class).invoke(top, "run say hello there");
            Object built = get(context, "getChild");
            assertEquals("hello there", built.getClass().getMethod("getArgument", String.class, Class.class).invoke(built, "message", String.class));
            assertEquals("player", get(context, "getSource"));
            // 26.4's own parse keeps its parse context: the rebuild is a copy.
            assertEquals("parse-context", get(original, "getSource"));
        }
    }

    @Test
    @DisplayName("of reads 26.4's parse result and answers null for a cancelled one; the command text follows the same rule")
    void ofReadsTheParseResult() throws Exception {
        try (Host host = host()) {
            Object parsed = host.parse("say hi", "parse-context");
            Object result = host.result("say hi", parsed);
            Class<?> source = host.type("net.minecraft.commands.CommandSourceStack");
            Class<?> resultType = host.type("net.minecraft.commands.ParseBox$Result");
            Object rebuilt = host.call("of", new Class<?>[] {source, resultType}, null, result);
            assertEquals(names(get(parsed, "getContext")), names(get(rebuilt, "getContext")));
            assertNull(host.call("of", new Class<?>[] {source, resultType}, null, null));
            assertEquals("say hi", host.call("commandString", new Class<?>[] {resultType}, result));
            assertNull(host.call("commandString", new Class<?>[] {resultType}, (Object) null));
        }
    }

    @Test
    @DisplayName("What a hook hands back becomes 26.4's parse result: the original when kept, null when dropped, else its own parse")
    void resultForMapsTheHooksAnswer() throws Exception {
        try (Host host = host()) {
            Object parsed = host.parse("say hi", "parse-context");
            Object result = host.result("say hi", parsed);
            Class<?> results = host.type("com.mojang.brigadier.ParseResults");
            Class<?>[] types = {results, results, host.type("net.minecraft.commands.ParseBox$Result")};
            Object given = host.call("withSource", new Class<?>[] {results, Object.class}, parsed, "player");
            assertSame(result, host.call("resultFor", types, given, given, result));
            assertNull(host.call("resultFor", types, null, given, result));
            Object replaced = host.parse("say bye", "player");
            Object own = host.call("resultFor", types, replaced, given, result);
            assertNotSame(result, own);
            assertEquals("say hi", get(own, "commandString"), "the command text stays the one the player typed");
        }
    }

    // ---- a loader over brigadier and the 26.4 client with Retromod's legacy API classes defined beside them ----

    private static Host host() throws Exception {
        Path brigadier = HOST.resolve("brigadier-1.3.11.jar");
        Path client = HOST.resolve("client-26.4.jar");
        assumeTrue(Files.isRegularFile(brigadier) && Files.isRegularFile(client), "the 26.4 host jars are local test material");
        return new Host(new URLClassLoader(new URL[] {brigadier.toUri().toURL(), client.toUri().toURL()}, ClassLoader.getPlatformClassLoader()));
    }

    private static final class Host implements AutoCloseable {
        private final URLClassLoader jars;
        private final ClassLoader loader;

        Host(URLClassLoader jars) {
            this.jars = jars;
            // Retromod's legacy API classes come from the build, child first, so they link against the host jars.
            this.loader = new ClassLoader(jars) {
                @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                    if (!name.startsWith("com.retromod.legacyapi.")) return super.loadClass(name, resolve);
                    synchronized (getClassLoadingLock(name)) {
                        Class<?> loaded = findLoadedClass(name);
                        if (loaded != null) return loaded;
                        try (InputStream in = LegacyCommandParseResults264Test.class.getClassLoader()
                                .getResourceAsStream(name.replace('.', '/') + ".class")) {
                            if (in == null) throw new ClassNotFoundException(name);
                            byte[] bytes = in.readAllBytes();
                            return defineClass(name, bytes, 0, bytes.length);
                        } catch (java.io.IOException e) {
                            throw new ClassNotFoundException(name, e);
                        }
                    }
                }
            };
        }

        Class<?> type(String name) throws ClassNotFoundException {
            return Class.forName(name, false, loader);
        }

        Object call(String name, Class<?>[] types, Object... args) throws Exception {
            Method method = type(HELPER).getDeclaredMethod(name, types);
            method.setAccessible(true);
            return method.invoke(null, args);
        }

        /** Brigadier's parse of {@code command} with {@code source}, over a tree with a say command and an execute-style run redirect. */
        @SuppressWarnings("unchecked")
        Object parse(String command, Object source) throws Exception {
            Class<?> dispatcherType = type("com.mojang.brigadier.CommandDispatcher");
            Object dispatcher = dispatcherType.getConstructor().newInstance();
            Class<?> literal = type("com.mojang.brigadier.builder.LiteralArgumentBuilder");
            Class<?> argumentBuilder = type("com.mojang.brigadier.builder.ArgumentBuilder");
            Class<?> required = type("com.mojang.brigadier.builder.RequiredArgumentBuilder");
            Class<?> commandType = type("com.mojang.brigadier.Command");
            Class<?> argumentType = type("com.mojang.brigadier.arguments.ArgumentType");
            Object greedy = type("com.mojang.brigadier.arguments.StringArgumentType").getMethod("greedyString").invoke(null);
            // The say command's body: run answers 1, and the proxy is equal only to itself.
            Object command1 = java.lang.reflect.Proxy.newProxyInstance(loader, new Class<?>[] {commandType}, (proxy, method, args) ->
                    switch (method.getName()) {
                        case "run", "hashCode" -> 1;
                        case "equals" -> proxy == args[0];
                        default -> "say";
                    });
            Object message = required.getMethod("argument", String.class, argumentType).invoke(null, "message", greedy);
            argumentBuilder.getMethod("executes", commandType).invoke(message, command1);
            Object say = literal.getMethod("literal", String.class).invoke(null, "say");
            argumentBuilder.getMethod("then", argumentBuilder).invoke(say, message);
            Class<?> literalBuilder = literal;
            dispatcherType.getMethod("register", literalBuilder).invoke(dispatcher, say);
            Object root = dispatcherType.getMethod("getRoot").invoke(dispatcher);
            Object run = literal.getMethod("literal", String.class).invoke(null, "run");
            argumentBuilder.getMethod("redirect", type("com.mojang.brigadier.tree.CommandNode")).invoke(run, root);
            dispatcherType.getMethod("register", literalBuilder).invoke(dispatcher, run);
            return dispatcherType.getMethod("parse", String.class, Object.class).invoke(dispatcher, command, source);
        }

        Object result(String command, Object parsed) throws Exception {
            return type("net.minecraft.commands.ParseBox$Result").getConstructor(String.class, type("com.mojang.brigadier.ParseResults"))
                    .newInstance(command, parsed);
        }

        @Override
        public void close() throws java.io.IOException {
            jars.close();
        }
    }

    private static Object get(Object target, String getter) throws Exception {
        Method method = target.getClass().getMethod(getter);
        method.setAccessible(true);
        return method.invoke(target);
    }

    private static List<String> names(Object context) throws Exception {
        List<String> names = new java.util.ArrayList<>();
        for (Object node : (List<?>) get(context, "getNodes")) names.add((String) get(get(node, "getNode"), "getName"));
        return names;
    }
}
