/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.core.SyntheticEmbedder;
import com.retromod.core.VersionShim;
import com.retromod.shim.ShimRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Old NeoForge command listeners read the command's source on 26.4 and change the command as they did on 26.3. */
class LegacyCommandEventSource264Test {

    private static final Path WORK = Path.of(System.getProperty("user.home"), "Development/Minecraft/RetroMod/.retromod-work");
    private static final Path HOST = WORK.resolve("issuetest/v264/h264neo");
    private static final Path BALM = WORK.resolve("survey/dl-neoforge263x/balm-neoforge-26.3-26.3.0.4.jar");
    private static final Path ARCHITECTURY = WORK.resolve("survey/dl-neoforge263x/architectury-neoforge-22.1.7.jar");
    private static final String BALM_MAPPINGS = "net/blay09/mods/balm/neoforge/platform/event/internal/NeoForgeBalmEventMappings";
    private static final String ARCHITECTURY_HANDLER = "dev/architectury/event/neoforge/EventHandlerImplCommon";

    @TempDir Path dir;

    @Test
    @DisplayName("Balm's real NeoForge mapping hands Hardcore Revival's check results whose source is the command's, at every level")
    void realBalmListenerReadsTheSource() throws Exception {
        try (Game game = translate(BALM, BALM_MAPPINGS)) {
            Object source = game.source();
            Object result = game.result("run say hi there");
            Object event = game.perform(source, result);
            Class<?> before = game.type("net.blay09.mods.balm.platform.event.callback.CommandCallback$Before");
            AtomicReference<Object> seen = new AtomicReference<>();
            // Hardcore Revival's knockout check refuses the command for a knocked-out player; this one refuses every command.
            Object callback = Proxy.newProxyInstance(game.loader, new Class<?>[] {before}, (proxy, method, args) -> {
                if (!method.getName().equals("allowCommand")) return objectMethod(proxy, method, args);
                seen.set(args[0]);
                return false;
            });
            Method lambda = game.staticMethod(BALM_MAPPINGS, game.eventType(), before);

            assertEquals(Boolean.TRUE, lambda.invoke(null, event, callback), "a refused command cancels the event");
            Object top = get(seen.get(), "getContext");
            assertSame(source, get(top, "getSource"), "26.3 parsed with the command source, which listeners read");
            assertSame(source, get(get(top, "getChild"), "getSource"), "execute's run level has it too");
            assertSame(source, get(get(top, "getLastChild"), "getSource"));
            assertEquals("run say hi there", get(get(seen.get(), "getReader"), "getString"));
            assertSame(result, get(event, "getParseResults"), "reading the results leaves 26.4's parse in place");
        }
    }

    @Test
    @DisplayName("Architectury's real NeoForge handler keeps, cancels, replaces and fails a command as on 26.3")
    void realArchitecturyListenerChangesTheCommand() throws Exception {
        try (Game game = translate(ARCHITECTURY, ARCHITECTURY_HANDLER)) {
            Class<?> performEvent = game.type("dev.architectury.event.events.common.CommandPerformEvent");
            Class<?> eventResult = game.type("dev.architectury.event.EventResult");
            Class<?> actor = game.type("dev.architectury.event.EventActor");
            AtomicReference<String> mode = new AtomicReference<>("pass");
            AtomicReference<Object> seen = new AtomicReference<>();
            Throwable failure = new IllegalStateException("listener failure");
            Object replacement = game.parse("say replaced", "parse-context");
            Object listener = Proxy.newProxyInstance(game.loader, new Class<?>[] {actor}, (proxy, method, args) -> {
                if (!method.getName().equals("act")) return objectMethod(proxy, method, args);
                Object perform = args[0];
                seen.set(perform.getClass().getMethod("getResults").invoke(perform));
                switch (mode.get()) {
                    case "replace" -> perform.getClass().getMethod("setResults", game.type("com.mojang.brigadier.ParseResults"))
                            .invoke(perform, replacement);
                    case "fail" -> perform.getClass().getMethod("setThrowable", Throwable.class).invoke(perform, failure);
                    default -> { }
                }
                return eventResult.getMethod(mode.get().equals("cancel") ? "interruptFalse" : "pass").invoke(null);
            });
            Object bus = performEvent.getField("EVENT").get(null);
            game.type("dev.architectury.event.Event").getMethod("register", Object.class).invoke(bus, listener);
            Method handler = game.type(ARCHITECTURY_HANDLER.replace('/', '.')).getMethod("event", game.eventType());

            // A listener that only reads gets the source and leaves the command alone.
            Object source = game.source();
            Object result = game.result("say hi");
            Object event = game.perform(source, result);
            handler.invoke(null, event);
            assertSame(source, get(get(seen.get(), "getContext"), "getSource"));
            assertSame(result, get(event, "getParseResults"), "results handed back unchanged keep 26.4's parse");
            assertFalse((Boolean) get(event, "isCanceled"));
            assertNull(get(event, "getException"));

            // An interrupt cancels the command.
            mode.set("cancel");
            event = game.perform(source, game.result("say hi"));
            handler.invoke(null, event);
            assertTrue((Boolean) get(event, "isCanceled"));

            // New results run in place of the command's, under the text the player typed, as 26.3's finishParsing built them.
            mode.set("replace");
            result = game.result("say hi");
            event = game.perform(source, result);
            handler.invoke(null, event);
            Object replaced = get(event, "getParseResults");
            assertNotSame(result, replaced);
            assertEquals("say hi", get(replaced, "commandString"));
            assertSame(replacement, game.parseOf(replaced));

            // A failure the listener sets is the event's exception, which 26.4's performCommand reports as 26.3's did.
            mode.set("fail");
            event = game.perform(source, game.result("say hi"));
            handler.invoke(null, event);
            assertSame(failure, get(event, "getException"));
        }
    }

    @Test
    @DisplayName("Without a recorded source, a listener still reads the parse, with no source, as before")
    void unrecordedCommandHasNoSource() throws Exception {
        try (Game game = translate(BALM, BALM_MAPPINGS)) {
            Object result = game.result("say hi");
            Object event = game.eventType().getConstructor(game.type("net.minecraft.commands.ParseBox$Result")).newInstance(result);
            Object results = game.view().getMethod("getParseResults", game.eventType()).invoke(null, event);
            assertNull(get(get(results, "getContext"), "getSource"));
            assertEquals(2, ((List<?>) get(get(results, "getContext"), "getNodes")).size(), "the say node and its argument");
        }
    }

    @Test
    @DisplayName("Results another mod's copy of the view set keep their source for this mod's listeners")
    void resultsAnotherCopySetKeepTheirSource() throws Exception {
        try (Game game = translate(BALM, BALM_MAPPINGS)) {
            Object source = game.source();
            Object event = game.perform(source, game.result("say hi"));
            // Another copy sets results parsed with the source, under a parse result this copy never recorded.
            Class<?> parseResult = game.type("net.minecraft.commands.ParseBox$Result");
            Object replaced = parseResult.getConstructor(String.class, game.type("com.mojang.brigadier.ParseResults"))
                    .newInstance("say hi", game.parse("say replaced", source));
            game.eventType().getMethod("setParseResults", parseResult).invoke(event, replaced);

            Object results = game.view().getMethod("getParseResults", game.eventType()).invoke(null, event);
            assertSame(source, get(get(results, "getContext"), "getSource"), "26.3 showed the replacement with its source");
            assertEquals("say replaced", get(get(results, "getReader"), "getString"));
        }
    }

    // ---- the real path a 26.3 NeoForge mod takes on 26.4: the one step, its classes, the embed into the jar ----

    private Game translate(Path modJar, String listener) throws Exception {
        Path client = HOST.resolve("client-26.4.jar");
        assumeTrue(Files.isRegularFile(modJar) && Files.isRegularFile(client), modJar + " and the 26.4 host are local test material");
        Map<String, byte[]> entries = new java.util.LinkedHashMap<>();
        Map<String, byte[]> classes = new HashMap<>();
        try (ZipFile zip = new ZipFile(modJar.toFile())) {
            for (ZipEntry entry : Collections.list(zip.entries())) {
                if (entry.isDirectory()) continue;
                byte[] data = zip.getInputStream(entry).readAllBytes();
                entries.put(entry.getName(), data);
                if (entry.getName().endsWith(".class")) classes.put(entry.getName().substring(0, entry.getName().length() - 6), data);
            }
        }
        String target = RetromodVersion.TARGET_MC_VERSION;
        java.lang.reflect.Constructor<RetromodTransformer> constructor = RetromodTransformer.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        RetromodTransformer t = constructor.newInstance();
        t.initFuzzyResolver(client);
        byte[] embedded;
        try {
            RetromodVersion.TARGET_MC_VERSION = "26.4";
            ShimRegistry registry = new ShimRegistry();
            ServiceLoader.load(VersionShim.class).forEach(registry::register);
            List<VersionShim> chain = registry.findShimChain("neoforge", "26.3", "26.4");
            assertEquals(1, chain.size(), "a 26.3 mod takes only the 26.3 to 26.4 step");
            for (VersionShim shim : chain) shim.registerRedirects(t);
            t.setModSourceVersion("26.3");
            try (var scope = t.pushJarClassBytesProvider(classes::get)) {
                entries.put(listener + ".class", t.transformClass(classes.get(listener), listener + ".class"));
            }
            ByteArrayOutputStream jar = new ByteArrayOutputStream();
            try (ZipOutputStream out = new ZipOutputStream(jar)) {
                for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                    out.putNextEntry(new ZipEntry(entry.getKey()));
                    out.write(entry.getValue());
                    out.closeEntry();
                }
            }
            SyntheticEmbedder.ByteEmbeddingResult result = SyntheticEmbedder.embedIntoJarBytes(jar.toByteArray(), modJar.getFileName().toString(), t);
            assertTrue(result.succeeded() && result.embeddedCount() > 0, "the view is embedded");
            embedded = result.jarBytes();
        } finally {
            RetromodVersion.TARGET_MC_VERSION = target;
        }
        Path out = dir.resolve(modJar.getFileName());
        Files.write(out, embedded);
        List<URL> urls = new ArrayList<>(List.of(out.toUri().toURL()));
        try (var files = Files.list(HOST)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".jar")).sorted().toList()) urls.add(file.toUri().toURL());
        }
        urls.add(org.spongepowered.asm.mixin.injection.callback.CallbackInfo.class.getProtectionDomain().getCodeSource().getLocation());
        return new Game(new URLClassLoader(urls.toArray(URL[]::new), ClassLoader.getPlatformClassLoader()),
                SyntheticEmbedder.embeddedBase(modJar.getFileName().toString()));
    }

    /** The translated mod over the 26.4 NeoForge host, and what performCommand does before the event reaches it. */
    private static final class Game implements AutoCloseable {
        final URLClassLoader loader;
        final String base;

        Game(URLClassLoader loader, String base) {
            this.loader = loader;
            this.base = base;
        }

        Class<?> type(String name) throws ClassNotFoundException {
            return Class.forName(name, false, loader);
        }

        Class<?> eventType() throws ClassNotFoundException {
            return type("net.neoforged.neoforge.event.CommandEvent");
        }

        Class<?> view() throws ClassNotFoundException {
            return type((base + LegacyNeoForge264Bridge.COMMAND_RESULTS).replace('/', '.'));
        }

        /** A command source: the listener only passes it on, so its fields stay unset. */
        Object source() throws Exception {
            Field unsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe");
            unsafe.setAccessible(true);
            Object instance = unsafe.get(null);
            return instance.getClass().getMethod("allocateInstance", Class.class)
                    .invoke(instance, type("net.minecraft.commands.CommandSourceStack"));
        }

        /** performCommand on NeoForge 26.4: Retromod's hook at its head records the source, then the event is posted. */
        Object perform(Object source, Object result) throws Exception {
            Class<?> hook = type((base + "mixins/CommandSource264").replace('/', '.'));
            Method handler = null;
            for (Method method : hook.getDeclaredMethods()) if (method.getName().startsWith("retromod$")) handler = method;
            assertNotNull(handler);
            assertTrue(Modifier.isPrivate(handler.getModifiers()) && Modifier.isStatic(handler.getModifiers()));
            handler.setAccessible(true);
            handler.invoke(null, source, result, get(result, "commandString"), null);
            return eventType().getConstructor(type("net.minecraft.commands.ParseBox$Result")).newInstance(result);
        }

        Object result(String command) throws Exception {
            return type("net.minecraft.commands.ParseBox$Result").getConstructor(String.class, type("com.mojang.brigadier.ParseResults"))
                    .newInstance(command, parse(command, "parse-context"));
        }

        /** The brigadier parse inside a parse result; the vanilla 26.4 class the test loads has no getter for it. */
        Object parseOf(Object result) throws Exception {
            Field field = result.getClass().getDeclaredField("parseResults");
            field.setAccessible(true);
            return field.get(result);
        }

        /** Brigadier's parse of {@code command} over a say command and an execute-style run redirect, as 26.4 parses with a context. */
        Object parse(String command, Object source) throws Exception {
            Class<?> dispatcherType = type("com.mojang.brigadier.CommandDispatcher");
            Object dispatcher = dispatcherType.getConstructor().newInstance();
            Class<?> literal = type("com.mojang.brigadier.builder.LiteralArgumentBuilder");
            Class<?> builder = type("com.mojang.brigadier.builder.ArgumentBuilder");
            Class<?> required = type("com.mojang.brigadier.builder.RequiredArgumentBuilder");
            Class<?> commandType = type("com.mojang.brigadier.Command");
            Object greedy = type("com.mojang.brigadier.arguments.StringArgumentType").getMethod("greedyString").invoke(null);
            Object body = Proxy.newProxyInstance(loader, new Class<?>[] {commandType}, (proxy, method, args) ->
                    method.getName().equals("equals") ? proxy == args[0] : method.getName().equals("toString") ? "say" : 1);
            Object message = required.getMethod("argument", String.class, type("com.mojang.brigadier.arguments.ArgumentType"))
                    .invoke(null, "message", greedy);
            builder.getMethod("executes", commandType).invoke(message, body);
            Object say = literal.getMethod("literal", String.class).invoke(null, "say");
            builder.getMethod("then", builder).invoke(say, message);
            dispatcherType.getMethod("register", literal).invoke(dispatcher, say);
            Object run = literal.getMethod("literal", String.class).invoke(null, "run");
            builder.getMethod("redirect", type("com.mojang.brigadier.tree.CommandNode")).invoke(run, dispatcherType.getMethod("getRoot").invoke(dispatcher));
            dispatcherType.getMethod("register", literal).invoke(dispatcher, run);
            return dispatcherType.getMethod("parse", String.class, Object.class).invoke(dispatcher, command, source);
        }

        /** The one static method of {@code owner} that takes exactly these parameters, such as a listener's lambda. */
        Method staticMethod(String owner, Class<?>... parameters) throws Exception {
            for (Method method : type(owner.replace('/', '.')).getDeclaredMethods()) {
                if (Modifier.isStatic(method.getModifiers()) && java.util.Arrays.equals(method.getParameterTypes(), parameters)) {
                    method.setAccessible(true);
                    return method;
                }
            }
            throw new AssertionError("no static method of " + owner + " takes " + java.util.Arrays.toString(parameters));
        }

        @Override
        public void close() throws IOException {
            loader.close();
        }
    }

    // equals, hashCode and toString of a listener proxy.
    private static Object objectMethod(Object proxy, Method method, Object[] args) {
        return switch (method.getName()) {
            case "equals" -> proxy == args[0];
            case "hashCode" -> System.identityHashCode(proxy);
            default -> "listener";
        };
    }

    private static Object get(Object target, String getter) throws Exception {
        Method method = target.getClass().getMethod(getter);
        method.setAccessible(true);
        return method.invoke(target);
    }
}
