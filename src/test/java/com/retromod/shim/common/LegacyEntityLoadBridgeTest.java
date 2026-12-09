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
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Envelope's background couriers come back through the 1.21.1 loadEntityRecursive, which later hosts reshaped twice. */
class LegacyEntityLoadBridgeTest {

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("Each host shape gets the helper whose call links there")
    void helperFollowsTheHostShape() {
        assertEquals(LegacyEntityLoadBridge.REQUEST_LOADS, LegacyEntityLoadBridge.helperFor(entityType(LegacyEntityLoadBridge.REQUEST)));
        assertEquals(LegacyEntityLoadBridge.REASON_LOADS, LegacyEntityLoadBridge.helperFor(entityType(LegacyEntityLoadBridge.REASON)));
        assertNull(LegacyEntityLoadBridge.helperFor(entityType(LegacyEntityLoadBridge.OLD)), "a host that still has the old load");
        assertNull(LegacyEntityLoadBridge.helperFor(new ClassNode()), "a host with neither shape");
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        assertEquals(LegacyEntityLoadBridge.REQUEST_LOADS, LegacyEntityLoadBridge.helperFor(null));
        RetromodVersion.TARGET_MC_VERSION = "26.1";
        assertEquals(LegacyEntityLoadBridge.REASON_LOADS, LegacyEntityLoadBridge.helperFor(null));
        RetromodVersion.TARGET_MC_VERSION = "1.21.1";
        assertNull(LegacyEntityLoadBridge.helperFor(null));
    }

    @Test
    @DisplayName("On 26.3 the old load reads saved data as a load request and runs the mod's function")
    void oldLoadRunsOnTheRequestShape(@TempDir Path dir) throws Throwable {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), newWorld());
        Map<String, byte[]> mod = BridgeHarness.only(BridgeHarness.compile(dir.resolve("old"), oldWorld()), "mod/");
        Map<String, byte[]> out = BridgeHarness.transform("26.3", t -> LegacyEntityLoadBridge.register(t, name -> {
            byte[] bytes = host.get(name);
            if (bytes == null) return null;
            ClassNode node = new ClassNode();
            new ClassReader(bytes).accept(node, ClassReader.SKIP_CODE);
            return node;
        }), mod, host);

        BridgeHarness.Run run = new BridgeHarness.Run(host, out);
        assertEquals("courier LOAD checked:true", run.call("mod/Spawner", "spawn"));
        assertEquals("pig,none", run.call("mod/Spawner", "lookups"), "a saved tag's id still finds the type");
    }

    private static ClassNode entityType(String desc) {
        ClassNode node = new ClassNode();
        node.methods.add(new MethodNode(0, "loadEntityRecursive", desc, null, null));
        return node;
    }

    private static Map<String, String> common() {
        Map<String, String> s = new HashMap<>();
        s.put("net/minecraft/nbt/CompoundTag.java", """
                package net.minecraft.nbt;
                public class CompoundTag {
                    private final String id;
                    public CompoundTag() { this(""); }
                    public CompoundTag(String id) { this.id = id; }
                    public String getStringOr(String key, String fallback) { return key.equals("id") ? id : fallback; }
                }""");
        s.put("net/minecraft/world/level/Level.java", "package net.minecraft.world.level; public class Level {}");
        s.put("net/minecraft/world/entity/Entity.java", """
                package net.minecraft.world.entity;
                public class Entity { public String note = ""; public String toString() { return note; } }""");
        return s;
    }

    private static Map<String, String> oldWorld() {
        Map<String, String> s = common();
        s.put("net/minecraft/world/entity/EntityType.java", """
                package net.minecraft.world.entity;
                public class EntityType<T extends Entity> {
                    public static Entity loadEntityRecursive(net.minecraft.nbt.CompoundTag tag, net.minecraft.world.level.Level level,
                            java.util.function.Function<Entity, Entity> function) { return null; }
                    public static java.util.Optional<EntityType<?>> by(net.minecraft.nbt.CompoundTag tag) { return null; }
                }""");
        s.put("mod/Spawner.java", """
                package mod;
                import net.minecraft.world.entity.*;
                public class Spawner {
                    public static String spawn() {
                        Entity courier = EntityType.loadEntityRecursive(new net.minecraft.nbt.CompoundTag(), new net.minecraft.world.level.Level(),
                                entity -> { entity.note += " checked:true"; return entity; });
                        return String.valueOf(courier);
                    }
                    public static String lookups() {
                        return EntityType.by(new net.minecraft.nbt.CompoundTag("minecraft:pig")).map(String::valueOf).orElse("none") + ","
                                + EntityType.by(new net.minecraft.nbt.CompoundTag("minecraft:dragon")).map(String::valueOf).orElse("none");
                    }
                }""");
        return s;
    }

    // 26.2 and 26.3: a load takes a spawn request and an entity processor.
    private static Map<String, String> newWorld() {
        Map<String, String> s = common();
        s.put("net/minecraft/world/entity/EntitySpawnReason.java", "package net.minecraft.world.entity; public enum EntitySpawnReason { LOAD, COMMAND }");
        s.put("net/minecraft/world/entity/EntitySpawnRequest.java", """
                package net.minecraft.world.entity;
                public record EntitySpawnRequest(EntitySpawnReason reason, boolean ignoreChecks) {}""");
        s.put("net/minecraft/resources/Identifier.java", """
                package net.minecraft.resources;
                public record Identifier(String id) { public static Identifier tryParse(String id) { return id.contains(":") ? new Identifier(id) : null; } }""");
        s.put("net/minecraft/core/Registry.java", """
                package net.minecraft.core;
                public interface Registry<T> {
                    T lookup(net.minecraft.resources.Identifier id);
                    default java.util.Optional<T> getOptional(net.minecraft.resources.Identifier id) { return java.util.Optional.ofNullable(lookup(id)); }
                }""");
        s.put("net/minecraft/core/DefaultedRegistry.java", """
                package net.minecraft.core;
                public interface DefaultedRegistry<T> extends Registry<T> {}""");
        s.put("net/minecraft/core/registries/BuiltInRegistries.java", """
                package net.minecraft.core.registries;
                import net.minecraft.world.entity.EntityType;
                public class BuiltInRegistries {
                    public static final net.minecraft.core.DefaultedRegistry<EntityType<?>> ENTITY_TYPE =
                            id -> id.id().equals("minecraft:pig") ? EntityType.PIG : null;
                }""");
        s.put("net/minecraft/world/entity/EntityProcessor.java", """
                package net.minecraft.world.entity;
                public interface EntityProcessor { Entity process(Entity entity); }""");
        s.put("net/minecraft/world/entity/EntityType.java", """
                package net.minecraft.world.entity;
                public class EntityType<T extends Entity> {
                    public static final EntityType<Entity> PIG = new EntityType<>();
                    public String toString() { return "pig"; }
                    public static Entity loadEntityRecursive(net.minecraft.nbt.CompoundTag tag, net.minecraft.world.level.Level level,
                            EntitySpawnRequest request, EntityProcessor processor) {
                        Entity courier = new Entity();
                        courier.note = "courier " + request.reason() + (request.ignoreChecks() ? " unchecked" : "");
                        return processor.process(courier);
                    }
                }""");
        return s;
    }
}
