/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.TypeInsnNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.retromod.shim.common.BridgeHarness.*;
import static org.junit.jupiter.api.Assertions.*;

/** Collective's schematic entity load, Veinminer's render buffer size and YUNG's feature type lookup on 26.2 and newer. */
class LegacyLoadsAndFeatureTypesTest {

    private static final Path COMPILED = Path.of("target", "legacyapi-classes");

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
    }

    private static final Map<String, String> ENTITY_HOST = Map.of(
            "net/minecraft/world/entity/Entity.java", "package net.minecraft.world.entity; public class Entity {}",
            "net/minecraft/world/entity/EntitySpawnReason.java", "package net.minecraft.world.entity; public enum EntitySpawnReason { LOAD }",
            "net/minecraft/world/entity/EntityProcessor.java",
            "package net.minecraft.world.entity; public interface EntityProcessor { Entity process(Entity entity); }",
            "net/minecraft/world/flag/FeatureFlagSet.java", "package net.minecraft.world.flag; public class FeatureFlagSet {}",
            "net/minecraft/world/level/Level.java", """
                    package net.minecraft.world.level;
                    public class Level { public net.minecraft.world.flag.FeatureFlagSet enabledFeatures() { return null; } }""",
            "net/minecraft/nbt/CompoundTag.java", """
                    package net.minecraft.nbt;
                    public class CompoundTag {
                        public final java.util.Map<String, String> values = new java.util.HashMap<>();
                        public java.util.Optional<String> getString(String key) { return java.util.Optional.ofNullable(values.get(key)); }
                    }""");

    @Test
    @DisplayName("a 26.1 entity load by reason skips the peaceful check 26.2 added, but still refuses a type the level turned off")
    void entityLoadByReasonKeepsTheOldChecks(@TempDir Path dir) throws Throwable {
        Map<String, byte[]> mod = only(compile(dir.resolve("old"), with(ENTITY_HOST,
                "net/minecraft/world/entity/EntityType.java", """
                        package net.minecraft.world.entity;
                        public class EntityType<T extends Entity> {
                            public static Entity loadEntityRecursive(net.minecraft.nbt.CompoundTag tag, net.minecraft.world.level.Level level,
                                    EntitySpawnReason reason, EntityProcessor processor) { return null; }
                        }""",
                "mod/Schematic.java", """
                        package mod;
                        import net.minecraft.world.entity.*;
                        public class Schematic {
                            public static Entity place(net.minecraft.nbt.CompoundTag tag, net.minecraft.world.level.Level level) {
                                return EntityType.loadEntityRecursive(tag, level, EntitySpawnReason.LOAD, entity -> entity);
                            }
                        }""")), "mod/");
        Map<String, byte[]> host = compile(dir.resolve("new"), with(ENTITY_HOST,
                "net/minecraft/world/entity/EntitySpawnRequest.java", """
                        package net.minecraft.world.entity;
                        public record EntitySpawnRequest(EntitySpawnReason reason, boolean ignoreChecks) {}""",
                "net/minecraft/world/entity/EntityType.java", """
                        package net.minecraft.world.entity;
                        public class EntityType<T extends Entity> implements net.minecraft.world.flag.FeatureElement {
                            public static EntitySpawnRequest lastRequest;
                            public final boolean enabled;
                            public EntityType(boolean enabled) { this.enabled = enabled; }
                            public boolean isEnabled(net.minecraft.world.flag.FeatureFlagSet flags) { return enabled; }
                            public static Entity loadEntityRecursive(net.minecraft.nbt.CompoundTag tag, net.minecraft.world.level.Level level,
                                    EntitySpawnRequest request, EntityProcessor processor) { lastRequest = request; return new Entity(); }
                        }""",
                "net/minecraft/world/flag/FeatureElement.java", """
                        package net.minecraft.world.flag;
                        public interface FeatureElement { boolean isEnabled(FeatureFlagSet flags); }""",
                "net/minecraft/resources/Identifier.java", """
                        package net.minecraft.resources;
                        public record Identifier(String id) { public static Identifier tryParse(String id) { return new Identifier(id); } }""",
                "net/minecraft/core/Registry.java", """
                        package net.minecraft.core;
                        public interface Registry<T> { java.util.Optional<T> getOptional(net.minecraft.resources.Identifier id); }""",
                "net/minecraft/core/DefaultedRegistry.java", """
                        package net.minecraft.core;
                        public interface DefaultedRegistry<T> extends Registry<T> {}""",
                "net/minecraft/core/MappedRegistry.java", """
                        package net.minecraft.core;
                        public class MappedRegistry<T> implements DefaultedRegistry<T> {
                            public final java.util.Map<String, T> entries = new java.util.HashMap<>();
                            public java.util.Optional<T> getOptional(net.minecraft.resources.Identifier id) { return java.util.Optional.ofNullable(entries.get(id.id())); }
                        }""",
                "net/minecraft/core/registries/BuiltInRegistries.java", """
                        package net.minecraft.core.registries;
                        public class BuiltInRegistries {
                            public static final net.minecraft.core.DefaultedRegistry<net.minecraft.world.entity.EntityType<?>> ENTITY_TYPE =
                                    new net.minecraft.core.MappedRegistry<>();
                        }"""));

        Map<String, byte[]> moved = transform("26.4.1", Legacy262MemberBridge::registerLoadByReason, mod);
        assertTrue(calls(moved.get("mod/Schematic"), "place").contains(Legacy262MemberBridge.SPAWN_REASONS + ".loadEntityRecursive"
                + Legacy262MemberBridge.LOAD_BY_REASON));

        Run run = new Run(host, withRebuilt(moved, Legacy262MemberBridge.SPAWN_REASONS));
        Class<?> types = run.loadClass("net.minecraft.world.entity.EntityType");
        Object registry = run.loadClass("net.minecraft.core.registries.BuiltInRegistries").getField("ENTITY_TYPE").get(null);
        @SuppressWarnings("unchecked")
        Map<String, Object> entries = (Map<String, Object>) registry.getClass().getField("entries").get(registry);
        entries.put("mod:zombie", types.getConstructor(boolean.class).newInstance(true));
        entries.put("mod:experimental", types.getConstructor(boolean.class).newInstance(false));
        Object level = run.loadClass("net.minecraft.world.level.Level").getConstructor().newInstance();

        assertTrue(ignoresChecks(run, level, "mod:zombie"), "an enabled type loads even in peaceful, as on 26.1");
        assertFalse(ignoresChecks(run, level, "mod:experimental"), "a type the level turned off keeps the host's checks");
        assertFalse(ignoresChecks(run, level, "mod:unknown"), "an unknown type keeps the host's checks, which refuse it");
    }

    private static boolean ignoresChecks(Run run, Object level, String id) throws Throwable {
        Object tag = run.loadClass("net.minecraft.nbt.CompoundTag").getConstructor().newInstance();
        @SuppressWarnings("unchecked")
        Map<String, String> values = (Map<String, String>) tag.getClass().getField("values").get(tag);
        values.put("id", id);
        assertNotNull(run.call("mod/Schematic", "place", tag, level));
        Object request = run.loadClass("net.minecraft.world.entity.EntityType").getField("lastRequest").get(null);
        return (boolean) request.getClass().getMethod("ignoreChecks").invoke(request);
    }

    @Test
    @DisplayName("an old render type's buffer size call returns the same builder, which 26.2 sizes by itself")
    void bufferSizeKeepsTheBuilder(@TempDir Path dir) throws Throwable {
        String setup = "net/minecraft/client/renderer/rendertype/RenderSetup.java";
        Map<String, byte[]> mod = only(compile(dir.resolve("old"), Map.of(setup, """
                        package net.minecraft.client.renderer.rendertype;
                        public class RenderSetup {
                            public static class RenderSetupBuilder { public RenderSetupBuilder bufferSize(int size) { return this; } }
                        }""",
                "mod/Highlight.java", """
                        package mod;
                        import net.minecraft.client.renderer.rendertype.RenderSetup;
                        public class Highlight {
                            public static Object setup(RenderSetup.RenderSetupBuilder builder) { return builder.bufferSize(1536); }
                        }""")), "mod/");
        Map<String, byte[]> host = compile(dir.resolve("new"), Map.of(setup, """
                package net.minecraft.client.renderer.rendertype;
                public class RenderSetup { public static class RenderSetupBuilder {} }"""));

        Map<String, byte[]> moved = transform("26.4.1", Legacy262MemberBridge::registerBufferSize, mod);
        Run run = new Run(host, withRebuilt(moved, Legacy262MemberBridge.SETUPS));
        Object builder = run.loadClass("net.minecraft.client.renderer.rendertype.RenderSetup$RenderSetupBuilder")
                .getConstructor().newInstance();

        assertSame(builder, run.call("mod/Highlight", "setup", builder), "the chain goes on with the same builder");
    }

    @Test
    @DisplayName("an old configured feature's type is its 26.3 codec, handed on without a cast back to Feature")
    void featureTypeIsTheCodec(@TempDir Path dir) throws Throwable {
        Map<String, byte[]> mod = only(compile(dir.resolve("old"), Map.of(
                "net/minecraft/world/level/levelgen/feature/Feature.java",
                "package net.minecraft.world.level.levelgen.feature; public abstract class Feature {}",
                "net/minecraft/world/level/levelgen/feature/ConfiguredFeature.java", """
                        package net.minecraft.world.level.levelgen.feature;
                        public record ConfiguredFeature(Feature feature) {}""",
                "mod/Names.java", """
                        package mod;
                        import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
                        public class Names {
                            public static Object type(ConfiguredFeature configured) { return java.util.Objects.requireNonNull(configured.feature()); }
                        }""")), "mod/");
        Map<String, byte[]> host = compile(dir.resolve("new"), Map.of(
                "com/mojang/serialization/MapCodec.java", "package com.mojang.serialization; public class MapCodec<A> {}",
                "net/minecraft/world/level/levelgen/feature/Feature.java", """
                        package net.minecraft.world.level.levelgen.feature;
                        public interface Feature { com.mojang.serialization.MapCodec<? extends Feature> codec(); }""",
                "mod/Ore.java", """
                        package mod;
                        public record Ore() implements net.minecraft.world.level.levelgen.feature.Feature {
                            public static final com.mojang.serialization.MapCodec<Ore> CODEC = new com.mojang.serialization.MapCodec<>();
                            public com.mojang.serialization.MapCodec<Ore> codec() { return CODEC; }
                        }"""));

        Map<String, byte[]> moved = transform("26.4.1", t -> LegacyWorldgenMembersBridge.register263(t, false, false, true), mod);
        List<String> calls = calls(moved.get("mod/Names"), "type");
        assertTrue(calls.contains(LegacyFeatureBridge.HELPERS + ".featureType(L" + LegacyWorldgenMembersBridge.FEATURE
                + ";)Lcom/mojang/serialization/MapCodec;"), calls.toString());
        for (AbstractInsnNode insn : BridgeHarness.method(moved.get("mod/Names"), "type").instructions) {
            assertFalse(insn instanceof TypeInsnNode cast && cast.getOpcode() == Opcodes.CHECKCAST
                    && cast.desc.equals(LegacyWorldgenMembersBridge.FEATURE), "a cast back to Feature would throw ClassCastException");
        }

        Run run = new Run(host, withRebuilt(moved, LegacyFeatureBridge.HELPERS));
        Object ore = run.loadClass("mod.Ore").getConstructor().newInstance();
        assertSame(run.loadClass("mod.Ore").getField("CODEC").get(null), run.call("mod/Names", "type", ore),
                "the type is the codec FEATURE_TYPE registers the feature under");
    }

    private static Map<String, String> with(Map<String, String> base, String... more) {
        Map<String, String> sources = new HashMap<>(base);
        for (int i = 0; i < more.length; i += 2) sources.put(more[i], more[i + 1]);
        return sources;
    }

    /** The mod's classes with the rebuilt class and its nested classes, as Retromod copies them into a mod. */
    private static Map<String, byte[]> withRebuilt(Map<String, byte[]> mod, String rebuilt) throws Exception {
        Map<String, byte[]> classes = new HashMap<>(mod);
        Path folder = COMPILED.resolve(rebuilt).getParent();
        String simple = rebuilt.substring(rebuilt.lastIndexOf('/') + 1);
        try (var files = Files.list(folder)) {
            for (Path file : files.toList()) {
                String name = file.getFileName().toString();
                if (name.equals(simple + ".class") || name.startsWith(simple + "$")) {
                    classes.put(rebuilt.substring(0, rebuilt.lastIndexOf('/') + 1) + name.replace(".class", ""), Files.readAllBytes(file));
                }
            }
        }
        return classes;
    }
}
