/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.forge;

import com.retromod.core.RetromodTransformer;
import com.retromod.shim.common.RebuiltApiClasses;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** The old compound tag serializer listens on the constructing mod's bus group on Forge 26.3 and on Forge 26.4, which dropped ModLoadingContext.get(). */
class CompoundTagSerializerForge264Test {

    private static final String SERIALIZER = RebuiltApiClasses.ROOT + "minecraft/network/syncher/CompoundTagSerializer";
    private static final List<String> HELPERS = List.of(
            "com/retromod/shim/common/embedded/LegacyLog", "com/retromod/shim/common/embedded/LegacyPublicMethods");

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();

    @TempDir
    Path dir;

    @BeforeEach
    void rebuiltSerializer() {
        transformer.clearRedirectsForTesting();
        RebuiltApiClasses.registerTree(transformer, SERIALIZER);
    }

    @AfterEach
    void clear() {
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("on Forge 26.4 the serializer finds the constructing mod through ActiveModContainer")
    void forge264ListensOnTheActiveMod() throws Exception {
        ClassLoader game = host("""
                package net.minecraftforge.fml;
                public class ModLoadingContext {
                    public ModLoadingContext(ModContainer container) {}
                }
                """, true).loader(Files.createDirectories(dir.resolve("forge67")), transformer, helpers());
        Object mod = game.loadClass("net.minecraftforge.fml.TestContainer").getConstructor().newInstance();
        game.loadClass("net.minecraftforge.fml.ActiveModContainer")
                .getMethod("set", game.loadClass("net.minecraftforge.fml.ModContainer")).invoke(null, mod);

        assertEquals(1, listenersAfterWatch(game, mod), "one serializer registration listener on the mod's bus group");
    }

    @Test
    @DisplayName("on Forge 26.3 the serializer still asks ModLoadingContext.get() for the constructing mod")
    void forge263ListensThroughTheContext() throws Exception {
        ClassLoader game = host("""
                package net.minecraftforge.fml;
                public class ModLoadingContext {
                    public static ModContainer active;
                    private static final ModLoadingContext CONTEXT = new ModLoadingContext();
                    public static ModLoadingContext get() { return CONTEXT; }
                    public ModContainer getContainer() { return active; }
                }
                """, false).loader(Files.createDirectories(dir.resolve("forge66")), transformer, helpers());
        Object mod = game.loadClass("net.minecraftforge.fml.TestContainer").getConstructor().newInstance();
        game.loadClass("net.minecraftforge.fml.ModLoadingContext").getField("active").set(null, mod);

        assertEquals(1, listenersAfterWatch(game, mod), "one serializer registration listener on the mod's bus group");
    }

    // Calls watch() as a mod constructor does and counts the listeners the mod's bus group then holds.
    private static int listenersAfterWatch(ClassLoader game, Object mod) throws Exception {
        game.loadClass(SERIALIZER.replace('/', '.')).getMethod("watch").invoke(null);
        Object group = mod.getClass().getMethod("getModBusGroup").invoke(mod);
        Map<?, ?> listeners = (Map<?, ?>) game.loadClass("net.minecraftforge.registries.RegisterEvent")
                .getField("LISTENERS").get(null);
        List<?> added = (List<?>) listeners.get(group);
        return added == null ? 0 : added.size();
    }

    /** Stand-ins for a Forge 26.x host with the given loading context, with ActiveModContainer when {@code forge67}. */
    private static ForgeHostStandIns host(String loadingContext, boolean forge67) {
        ForgeHostStandIns host = new ForgeHostStandIns()
                .add("net/minecraft/network/syncher/EntityDataSerializer.java",
                        "package net.minecraft.network.syncher; public interface EntityDataSerializer<T> {}")
                .add("net/minecraft/nbt/CompoundTag.java",
                        "package net.minecraft.nbt; public class CompoundTag { public CompoundTag copy() { return this; } }")
                .add("net/minecraft/network/codec/StreamCodec.java",
                        "package net.minecraft.network.codec; public interface StreamCodec<B, V> {}")
                .add("net/minecraft/network/codec/ByteBufCodecs.java", """
                        package net.minecraft.network.codec;
                        public class ByteBufCodecs { public static final StreamCodec<Object, Object> COMPOUND_TAG = null; }
                        """)
                .add("net/minecraftforge/eventbus/api/bus/BusGroup.java",
                        "package net.minecraftforge.eventbus.api.bus; public interface BusGroup {}")
                .add("net/minecraftforge/eventbus/api/bus/EventBus.java", """
                        package net.minecraftforge.eventbus.api.bus;
                        public interface EventBus<T> { Object addListener(java.util.function.Consumer<T> listener); }
                        """)
                .add("net/minecraftforge/fml/ModContainer.java", """
                        package net.minecraftforge.fml;
                        public abstract class ModContainer {
                            private final net.minecraftforge.eventbus.api.bus.BusGroup group =
                                    new net.minecraftforge.eventbus.api.bus.BusGroup() {};
                            public net.minecraftforge.eventbus.api.bus.BusGroup getModBusGroup() { return group; }
                        }
                        """)
                .add("net/minecraftforge/fml/TestContainer.java",
                        "package net.minecraftforge.fml; public class TestContainer extends ModContainer {}")
                .add("net/minecraftforge/fml/ModLoadingContext.java", loadingContext)
                .add("net/minecraftforge/registries/RegisterEvent.java", """
                        package net.minecraftforge.registries;
                        public class RegisterEvent {
                            public static final java.util.Map<Object, java.util.List<Object>> LISTENERS = new java.util.HashMap<>();
                            public static net.minecraftforge.eventbus.api.bus.EventBus<RegisterEvent> getBus(
                                    net.minecraftforge.eventbus.api.bus.BusGroup group) {
                                return listener -> {
                                    LISTENERS.computeIfAbsent(group, key -> new java.util.ArrayList<>()).add(listener);
                                    return listener;
                                };
                            }
                        }
                        """)
                .add("net/minecraftforge/registries/ForgeRegistries.java", """
                        package net.minecraftforge.registries;
                        public final class ForgeRegistries {
                            public static final class Keys { public static final Object ENTITY_DATA_SERIALIZERS = "serializers"; }
                        }
                        """);
        if (forge67) {
            host.add("net/minecraftforge/fml/ActiveModContainer.java", """
                    package net.minecraftforge.fml;
                    public final class ActiveModContainer {
                        private static ModContainer active;
                        public static void set(ModContainer container) { active = container; }
                        public static ModContainer get() { return active; }
                    }
                    """);
        }
        return host;
    }

    // The embedded log and method helpers every jar's copy of the serializer carries.
    private static Map<String, byte[]> helpers() throws Exception {
        Map<String, byte[]> classes = new HashMap<>();
        for (String name : HELPERS) {
            try (InputStream in = CompoundTagSerializerForge264Test.class.getClassLoader().getResourceAsStream(name + ".class")) {
                assertNotNull(in, name + " is on the test classpath");
                classes.put(name, in.readAllBytes());
            }
        }
        return classes;
    }
}
