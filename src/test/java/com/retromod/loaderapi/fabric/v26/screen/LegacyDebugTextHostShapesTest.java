/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.screen;

import com.retromod.loaderapi.fabric.v26.HostLink;
import com.retromod.loaderapi.fabric.v26.screen.shared.LegacyGatherDebugTextLeft;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Old debug text reaches one debug screen entry on the 26.1 to 26.3 shape and through the 26.4 client registry. */
class LegacyDebugTextHostShapesTest {

    private static final String ENTRY = "retromod:" + LegacyDebugText.ENTRY_PATH;
    private static final String DEBUG = "net.minecraft.client.gui.components.debug.";

    @TempDir
    Path dir;

    @Test
    @DisplayName("On 26.4 the entry goes into the client registry and each old column fills a group on its side")
    void registersIntoTheClientRegistryOn264() throws Throwable {
        try (URLClassLoader host = host("h264", HOST_264)) {
            addOldLines(host);
            Object entry = registered(host);
            assertNotNull(entry, "the old debug text events registered one entry in the client registry");

            Map<Object, Object> frame = display(host, entry);
            Map<Object, Object> next = display(host, entry);
            assertEquals(frame.keySet(), next.keySet(),
                    "the same two group objects every frame, as the debug screen tracks groups by object");
            Map<String, Object> bySide = new LinkedHashMap<>();
            for (Map.Entry<Object, Object> group : frame.entrySet()) {
                assertEquals("", invoke(group.getKey(), "title"), "the old columns had no title");
                Optional<?> side = (Optional<?>) invoke(group.getKey(), "preferredColumn");
                bySide.put(String.valueOf(side.orElse(null)), group.getValue());
            }
            assertEquals(Map.of("LEFT", List.of("old left"), "RIGHT", List.of("old right")), bySide);
        }
    }

    @Test
    @DisplayName("On 26.4 a client registry that is already frozen leaves the events working without an entry")
    void frozenRegistryKeepsTheEvents() throws Throwable {
        try (URLClassLoader host = host("h264frozen", HOST_264)) {
            Object registry = host.loadClass("net.minecraft.client.core.registries.BuiltInClientRegistries")
                    .getField("DEBUG_SCREEN_ENTRY").get(null);
            registry.getClass().getField("frozen").setBoolean(registry, true);
            addOldLines(host);
            assertNull(registered(host), "a frozen registry takes no new entries");
            assertEquals(List.of("old left"), lines(host, "leftLines"), "the mod still registers and fires its events");
        }
    }

    @Test
    @DisplayName("A host that still has DebugScreenEntries.register takes the 26.1 to 26.3 path")
    void keepsTheOldPathWhileRegisterExists() throws Throwable {
        try (URLClassLoader host = host("h263", HOST_263_WITH_REGISTRY)) {
            addOldLines(host);
            Object entry = host.loadClass(DEBUG + "DebugScreenEntries")
                    .getMethod("getEntry", host.loadClass("net.minecraft.resources.Identifier"))
                    .invoke(null, id(host, ENTRY));
            assertNotNull(entry, "the entry went through DebugScreenEntries.register");
            assertNull(registered(host), "the client registry stays untouched while the old method exists");

            Map<String, Object> groups = new LinkedHashMap<>();
            display(host, entry).forEach((group, lines) -> groups.put(String.valueOf(group), lines));
            assertEquals(Map.of(ENTRY + "_left", List.of("old left"), ENTRY + "_right", List.of("old right")), groups);
        }
    }

    // ---- Driving the runtime in the fake host --------------------------------------------------

    /** Registers one old listener per column, which loads LegacyDebugText and adds its entry. */
    private static void addOldLines(ClassLoader host) throws Exception {
        Class<?> debugText = Class.forName(LegacyDebugText.class.getName(), true, host);
        listen(host, debugText, "LEFT", "LegacyGatherDebugTextLeft", "old left");
        listen(host, debugText, "RIGHT", "LegacyGatherDebugTextRight", "old right");
    }

    @SuppressWarnings("unchecked")
    private static void listen(ClassLoader host, Class<?> debugText, String field, String type, String line)
            throws Exception {
        Class<?> listenerType = host.loadClass(LegacyGatherDebugTextLeft.class.getPackageName() + "." + type);
        Object listener = Proxy.newProxyInstance(host, new Class<?>[]{listenerType}, (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class) return objectMethod(proxy, method, args);
            ((List<String>) args[0]).add(line);
            return null;
        });
        Object event = debugText.getField(field).get(null);
        event.getClass().getMethod("register", Object.class).invoke(event, listener);
    }

    /** The entry the client registry holds under the old debug text id, or null. */
    private static Object registered(ClassLoader host) throws Exception {
        Class<?> registries = host.loadClass("net.minecraft.client.core.registries.BuiltInClientRegistries");
        Object registry = registries.getField("DEBUG_SCREEN_ENTRY").get(null);
        return host.loadClass("net.minecraft.core.Registry")
                .getMethod("getValue", host.loadClass("net.minecraft.resources.Identifier"))
                .invoke(registry, id(host, ENTRY));
    }

    /** Draws one frame of {@code entry} and returns the lines it added, by group. */
    private static Map<Object, Object> display(ClassLoader host, Object entry) throws Throwable {
        Map<Object, Object> groups = new LinkedHashMap<>();
        Class<?> displayer = host.loadClass(DEBUG + "DebugScreenDisplayer");
        Object recording = Proxy.newProxyInstance(host, new Class<?>[]{displayer}, (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class) return objectMethod(proxy, method, args);
            if (method.getName().equals("addToGroup") && args[1] instanceof Collection<?> lines) {
                groups.put(args[0], List.copyOf(lines));
            }
            return null;
        });
        Class<?> chunk = host.loadClass("net.minecraft.world.level.chunk.LevelChunk");
        Method display = host.loadClass(DEBUG + "DebugScreenEntry").getMethod("display", displayer,
                host.loadClass("net.minecraft.world.level.Level"), chunk, chunk);
        try {
            display.invoke(entry, recording, null, null, null);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
        return groups;
    }

    /** Answers the Object methods of a test proxy by identity. */
    private static Object objectMethod(Object proxy, Method method, Object[] args) {
        return switch (method.getName()) {
            case "equals" -> proxy == args[0];
            case "hashCode" -> System.identityHashCode(proxy);
            default -> "test proxy";
        };
    }

    @SuppressWarnings("unchecked")
    private static List<String> lines(ClassLoader host, String method) throws Exception {
        Method read = Class.forName(LegacyDebugText.class.getName(), true, host).getDeclaredMethod(method);
        read.setAccessible(true);
        return (List<String>) read.invoke(null);
    }

    private static Object invoke(Object target, String method) throws Exception {
        return target.getClass().getMethod(method).invoke(target);
    }

    private static Object id(ClassLoader host, String text) throws Exception {
        String[] parts = text.split(":", 2);
        return host.loadClass("net.minecraft.resources.Identifier")
                .getMethod("fromNamespaceAndPath", String.class, String.class).invoke(null, parts[0], parts[1]);
    }

    // ---- The fake hosts -------------------------------------------------------------------------

    /**
     * Compiles {@code sources} into a new class loader that also loads Retromod's own classes, so
     * their host lookups find these fakes; each host starts with empty statics.
     */
    private URLClassLoader host(String name, Map<String, String> sources) throws Exception {
        Path src = dir.resolve(name + "-src");
        Path out = dir.resolve(name);
        List<String> args = new ArrayList<>(List.of("-d", out.toString(), "--release", "17", "-nowarn",
                "-Xlint:none", "-proc:none"));
        for (Map<String, String> part : List.of(COMMON, sources)) {
            for (Map.Entry<String, String> source : part.entrySet()) {
                Path file = src.resolve(source.getKey().replace('.', '/') + ".java");
                Files.createDirectories(file.getParent());
                Files.writeString(file, source.getValue());
                args.add(file.toString());
            }
        }
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        ByteArrayOutputStream errors = new ByteArrayOutputStream();
        if (javac.run(null, null, errors, args.toArray(new String[0])) != 0) {
            throw new IllegalStateException("The fake host did not compile:\n" + errors);
        }
        List<URL> urls = new ArrayList<>(List.of(out.toUri().toURL()));
        // Wherever this run loaded Retromod and SLF4J from, so the fake host sees the same build.
        for (Class<?> type : List.of(LegacyDebugText.class, HostGui.class, HostLink.class,
                LegacyGatherDebugTextLeft.class, LoggerFactory.class)) {
            URL location = type.getProtectionDomain().getCodeSource().getLocation();
            if (!urls.contains(location)) urls.add(location);
        }
        return new URLClassLoader(urls.toArray(new URL[0]), ClassLoader.getPlatformClassLoader());
    }

    /** Ids, the debug entry type, and Fabric API's event, alike on every 26.x host. */
    private static final Map<String, String> COMMON = Map.of(
            "net.minecraft.resources.Identifier", """
                    package net.minecraft.resources;
                    public final class Identifier {
                        private final String text;
                        private Identifier(String text) { this.text = text; }
                        public static Identifier fromNamespaceAndPath(String namespace, String path) {
                            return new Identifier(namespace + ":" + path);
                        }
                        @Override public boolean equals(Object other) {
                            return other instanceof Identifier id && id.text.equals(text);
                        }
                        @Override public int hashCode() { return text.hashCode(); }
                        @Override public String toString() { return text; }
                    }
                    """,
            "net.minecraft.world.level.Level", "package net.minecraft.world.level; public class Level {}",
            "net.minecraft.world.level.chunk.LevelChunk",
            "package net.minecraft.world.level.chunk; public class LevelChunk {}",
            DEBUG + "DebugScreenEntry", """
                    package net.minecraft.client.gui.components.debug;
                    import net.minecraft.world.level.Level;
                    import net.minecraft.world.level.chunk.LevelChunk;
                    public interface DebugScreenEntry {
                        void display(DebugScreenDisplayer displayer, Level level, LevelChunk client, LevelChunk server);
                        default boolean isAllowed(boolean reducedDebugInfo) { return !reducedDebugInfo; }
                    }
                    """,
            "net.fabricmc.fabric.api.event.Event", """
                    package net.fabricmc.fabric.api.event;
                    import java.lang.reflect.Array;
                    import java.util.ArrayList;
                    import java.util.List;
                    import java.util.function.Function;
                    public class Event<T> {
                        private final List<T> listeners = new ArrayList<>();
                        private final Class<? super T> type;
                        private final Function<T[], T> invokerFactory;
                        Event(Class<? super T> type, Function<T[], T> invokerFactory) {
                            this.type = type;
                            this.invokerFactory = invokerFactory;
                        }
                        public void register(T listener) { listeners.add(listener); }
                        @SuppressWarnings("unchecked")
                        public T invoker() {
                            return invokerFactory.apply(listeners.toArray((T[]) Array.newInstance(type, 0)));
                        }
                    }
                    """,
            "net.fabricmc.fabric.api.event.EventFactory", """
                    package net.fabricmc.fabric.api.event;
                    import java.util.function.Function;
                    public final class EventFactory {
                        public static <T> Event<T> createArrayBacked(Class<? super T> type, Function<T[], T> factory) {
                            return new Event<>(type, factory);
                        }
                    }
                    """);

    /** The 26.4 client registry, the static {@code Registry.register} and the group builder. */
    private static final Map<String, String> CLIENT_REGISTRY = Map.of(
            "net.minecraft.core.Registry", """
                    package net.minecraft.core;
                    import net.minecraft.resources.Identifier;
                    public interface Registry<T> {
                        T getValue(Identifier id);
                        static <V, T extends V> T register(Registry<V> registry, Identifier id, T value) {
                            return ((MappedRegistry<V>) registry).add(id, value);
                        }
                    }
                    """,
            "net.minecraft.core.MappedRegistry", """
                    package net.minecraft.core;
                    import net.minecraft.resources.Identifier;
                    import java.util.HashMap;
                    import java.util.Map;
                    public class MappedRegistry<T> implements Registry<T> {
                        public boolean frozen;
                        private final Map<Identifier, T> entries = new HashMap<>();
                        public T getValue(Identifier id) { return entries.get(id); }
                        <E extends T> E add(Identifier id, E value) {
                            if (frozen) throw new IllegalStateException("Registry is already frozen");
                            if (entries.putIfAbsent(id, value) != null) {
                                throw new IllegalStateException("Duplicate " + id);
                            }
                            return value;
                        }
                    }
                    """,
            "net.minecraft.client.core.registries.BuiltInClientRegistries", """
                    package net.minecraft.client.core.registries;
                    import net.minecraft.client.gui.components.debug.DebugScreenEntry;
                    import net.minecraft.core.MappedRegistry;
                    import net.minecraft.core.Registry;
                    public class BuiltInClientRegistries {
                        public static final Registry<DebugScreenEntry> DEBUG_SCREEN_ENTRY = new MappedRegistry<>();
                    }
                    """,
            DEBUG + "DebugColumn", """
                    package net.minecraft.client.gui.components.debug;
                    public class DebugColumn {
                        public enum Side { LEFT, RIGHT }
                    }
                    """,
            DEBUG + "DebugGroup", """
                    package net.minecraft.client.gui.components.debug;
                    import java.util.Optional;
                    public class DebugGroup {
                        private final String title;
                        private final Optional<DebugColumn.Side> preferredColumn;
                        protected DebugGroup(String title, Optional<DebugColumn.Side> preferredColumn) {
                            this.title = title;
                            this.preferredColumn = preferredColumn;
                        }
                        public String title() { return title; }
                        public Optional<DebugColumn.Side> preferredColumn() { return preferredColumn; }
                        public static class Builder {
                            private final String title;
                            private Optional<DebugColumn.Side> preferredColumn = Optional.empty();
                            protected Builder(String title) { this.title = title; }
                            public static Builder titleless() { return new Builder(""); }
                            public Builder withPreferredColumn(DebugColumn.Side side) {
                                preferredColumn = Optional.of(side);
                                return this;
                            }
                            public DebugGroup build() { return new DebugGroup(title, preferredColumn); }
                        }
                    }
                    """);

    /** 26.4: no {@code DebugScreenEntries.register}, and lines go to group objects. */
    private static final Map<String, String> HOST_264 = with(CLIENT_REGISTRY, Map.of(
            DEBUG + "DebugScreenEntries", """
                    package net.minecraft.client.gui.components.debug;
                    public class DebugScreenEntries {}
                    """,
            DEBUG + "DebugScreenDisplayer", """
                    package net.minecraft.client.gui.components.debug;
                    import java.util.Collection;
                    public interface DebugScreenDisplayer {
                        void addPriorityLine(String line);
                        void addToGroup(DebugGroup group, Collection<String> lines);
                        void addToGroup(DebugGroup group, String line);
                    }
                    """));

    /** The 26.1 to 26.3 register method and id groups, beside every member the 26.4 path would call. */
    private static final Map<String, String> HOST_263_WITH_REGISTRY = with(CLIENT_REGISTRY, Map.of(
            DEBUG + "DebugScreenEntries", """
                    package net.minecraft.client.gui.components.debug;
                    import net.minecraft.resources.Identifier;
                    import java.util.HashMap;
                    import java.util.Map;
                    public class DebugScreenEntries {
                        private static final Map<Identifier, DebugScreenEntry> ENTRIES = new HashMap<>();
                        public static Identifier register(Identifier id, DebugScreenEntry entry) {
                            ENTRIES.put(id, entry);
                            return id;
                        }
                        public static DebugScreenEntry getEntry(Identifier id) { return ENTRIES.get(id); }
                    }
                    """,
            DEBUG + "DebugScreenDisplayer", """
                    package net.minecraft.client.gui.components.debug;
                    import net.minecraft.resources.Identifier;
                    import java.util.Collection;
                    public interface DebugScreenDisplayer {
                        void addPriorityLine(String line);
                        void addToGroup(Identifier group, Collection<String> lines);
                        void addToGroup(DebugGroup group, Collection<String> lines);
                    }
                    """));

    private static Map<String, String> with(Map<String, String> base, Map<String, String> more) {
        Map<String, String> all = new LinkedHashMap<>(base);
        all.putAll(more);
        return all;
    }
}
