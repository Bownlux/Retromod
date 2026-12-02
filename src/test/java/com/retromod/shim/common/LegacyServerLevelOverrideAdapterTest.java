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

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BiPredicate;

import static org.junit.jupiter.api.Assertions.*;

/** 1.21.2 gave doHurtTarget and shouldDropLoot a server level, so an old mob's overrides were never called. */
class LegacyServerLevelOverrideAdapterTest {

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("The game reaches an old mob's overrides, their super calls reach the game, and a broken one falls back")
    void overridesRunAgain(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir, newWorld(), 1);
        assertEquals("true:own;", run.call("mod/Checks", "gameHurtsTarget"), "Envelope's charred pigeon attacks through its own override");
        assertEquals("false", run.call("mod/Checks", "gameAsksForLoot"), "the pigeon's own loot rule answers");
        assertEquals("true", run.call("mod/Checks", "brokenOverrideFallsBack"), "an override that does not link leaves the game's attack");
        assertEquals("true:own;", run.call("mod/Checks", "oldCallReachesOverride"), "an old call takes the mob's level and reaches the override");
    }

    @Test
    @DisplayName("On 1.21.2 to 1.21.8, where only doHurtTarget took the level, an old loot rule's super call stays as written")
    void lootRuleWaitsForItsOwnHostChange(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir, middleWorld(), 1);
        assertEquals("true:own;", run.call("mod/Checks", "gameHurtsTarget"));
        assertEquals("true", run.call("mod/Checks", "tamedLoot"), "the old super call still links on that host");
    }

    @Test
    @DisplayName("A second pass over an adapted class changes nothing that runs")
    void secondPassIsHarmless(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir, newWorld(), 2);
        assertEquals("true:own;", run.call("mod/Checks", "gameHurtsTarget"));
        assertEquals("false", run.call("mod/Checks", "gameAsksForLoot"));
    }

    @Test
    @DisplayName("Each change waits for mods built before it, and a mod of unknown version is left as written")
    void newerModsAreLeftAlone() {
        byte[] bytes = {0};
        assertSame(bytes, LegacyServerLevelOverrideAdapter.apply(bytes, "1.21.10", true, true));
        assertSame(bytes, LegacyServerLevelOverrideAdapter.apply(bytes, null, true, true));
        RetromodVersion.TARGET_MC_VERSION = "1.21.4";
        assertTrue(LegacyServerLevelOverrideAdapter.moved(null, LegacyServerLevelOverrideAdapter.HURT_TARGET));
        assertFalse(LegacyServerLevelOverrideAdapter.moved(null, LegacyServerLevelOverrideAdapter.DROP_LOOT), "shouldDropLoot moved in 1.21.9");
    }

    private static BridgeHarness.Run run(Path dir, Map<String, String> hostWorld, int passes) throws Exception {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), hostWorld);
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oldWorld());
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        RetromodTransformer transformer = RetromodTransformer.getInstance();
        transformer.clearRedirectsForTesting();
        java.util.function.Function<String, ClassNode> reader = name -> {
            byte[] bytes = host.get(name);
            if (bytes == null) return null;
            ClassNode node = new ClassNode();
            new ClassReader(bytes).accept(node, ClassReader.SKIP_CODE);
            return node;
        };
        LegacyServerLevelOverrideAdapter.register(transformer, reader);
        java.util.List<LegacyServerLevelOverrideAdapter.Change> active = LegacyServerLevelOverrideAdapter.CHANGES.stream()
                .filter(change -> LegacyServerLevelOverrideAdapter.moved(reader.apply(LegacyServerLevelOverrideAdapter.LIVING), change))
                .toList();
        Map<String, byte[]> all = new HashMap<>(host);
        all.putAll(old);
        BiPredicate<String, String> inheritsFrom = (child, ancestor) -> {
            for (String current = child; current != null; ) {
                if (current.equals(ancestor)) return true;
                byte[] bytes = all.get(current);
                current = bytes == null ? null : new ClassReader(bytes).getSuperName();
            }
            return false;
        };
        Map<String, byte[]> mod = new HashMap<>();
        BridgeHarness.only(old, "mod/").forEach((name, bytes) -> {
            byte[] adapted = bytes;
            for (int pass = 0; pass < passes; pass++) adapted = LegacyServerLevelOverrideAdapter.apply(adapted, active, inheritsFrom);
            mod.put(name, adapted);
        });
        return new BridgeHarness.Run(host, mod);
    }

    private static Map<String, String> common() {
        Map<String, String> s = new HashMap<>();
        s.put("net/minecraft/world/level/Level.java", "package net.minecraft.world.level; public class Level {}");
        s.put("net/minecraft/world/entity/Mob.java", "package net.minecraft.world.entity; public class Mob extends LivingEntity {}");
        return s;
    }

    // 1.21.1: the attack and the loot rule ask the mob alone.
    private static Map<String, String> oldWorld() {
        Map<String, String> s = common();
        s.put("net/minecraft/world/entity/Entity.java", """
                package net.minecraft.world.entity;
                public class Entity { public net.minecraft.world.level.Level level() { return null; } }""");
        s.put("net/minecraft/world/entity/LivingEntity.java", """
                package net.minecraft.world.entity;
                public class LivingEntity extends Entity {
                    public boolean doHurtTarget(Entity target) { return false; }
                    protected boolean shouldDropLoot() { return true; }
                    public static String hurt(LivingEntity mob, Entity target) { return ""; }
                    public static String loot(LivingEntity mob) { return ""; }
                }""");
        s.put("net/minecraft/world/entity/Missing.java", """
                package net.minecraft.world.entity;
                public class Missing { public static void call() {} }""");
        s.put("mod/CharredPigeon.java", """
                package mod;
                import net.minecraft.world.entity.*;
                public class CharredPigeon extends Mob {
                    static String log = "";
                    @Override public boolean doHurtTarget(Entity target) { log += "own;"; return super.doHurtTarget(target); }
                    @Override protected boolean shouldDropLoot() { return false; }
                }""");
        s.put("mod/Tamed.java", """
                package mod;
                import net.minecraft.world.entity.*;
                public class Tamed extends Mob {
                    boolean tame;
                    @Override protected boolean shouldDropLoot() { return !tame && super.shouldDropLoot(); }
                }""");
        s.put("mod/BrokenBat.java", """
                package mod;
                import net.minecraft.world.entity.*;
                public class BrokenBat extends Mob {
                    @Override public boolean doHurtTarget(Entity target) { Missing.call(); return false; }
                }""");
        s.put("mod/Checks.java", """
                package mod;
                import net.minecraft.world.entity.*;
                public class Checks {
                    public static String gameHurtsTarget() {
                        CharredPigeon.log = "";
                        return LivingEntity.hurt(new CharredPigeon(), new Entity()) + ":" + CharredPigeon.log;
                    }
                    public static String gameAsksForLoot() { return LivingEntity.loot(new CharredPigeon()); }
                    public static String brokenOverrideFallsBack() { return LivingEntity.hurt(new BrokenBat(), new Entity()); }
                    public static String tamedLoot() { return LivingEntity.loot(new Tamed()); }
                    public static String oldCallReachesOverride() {
                        CharredPigeon.log = "";
                        Mob mob = new CharredPigeon();
                        return mob.doHurtTarget(new Entity()) + ":" + CharredPigeon.log;
                    }
                }""");
        return s;
    }

    // 1.21.2 to 1.21.8: the attack takes the server level, the loot rule does not yet.
    private static Map<String, String> middleWorld() {
        Map<String, String> s = newWorld();
        s.put("net/minecraft/world/entity/LivingEntity.java", """
                package net.minecraft.world.entity;
                import net.minecraft.server.level.ServerLevel;
                public class LivingEntity extends Entity {
                    public boolean doHurtTarget(ServerLevel level, Entity target) { return true; }
                    protected boolean shouldDropLoot() { return true; }
                    public static String hurt(LivingEntity mob, Entity target) { return String.valueOf(mob.doHurtTarget(new ServerLevel(), target)); }
                    public static String loot(LivingEntity mob) { return String.valueOf(mob.shouldDropLoot()); }
                }""");
        return s;
    }

    // 1.21.9 to 26.3: both take the server level, which the game passes.
    private static Map<String, String> newWorld() {
        Map<String, String> s = common();
        s.put("net/minecraft/server/level/ServerLevel.java", """
                package net.minecraft.server.level;
                public class ServerLevel extends net.minecraft.world.level.Level {}""");
        s.put("net/minecraft/world/entity/Entity.java", """
                package net.minecraft.world.entity;
                public class Entity { public net.minecraft.world.level.Level level() { return new net.minecraft.server.level.ServerLevel(); } }""");
        s.put("net/minecraft/world/entity/LivingEntity.java", """
                package net.minecraft.world.entity;
                import net.minecraft.server.level.ServerLevel;
                public class LivingEntity extends Entity {
                    public boolean doHurtTarget(ServerLevel level, Entity target) { return true; }
                    protected boolean shouldDropLoot(ServerLevel level) { return true; }
                    public static String hurt(LivingEntity mob, Entity target) { return String.valueOf(mob.doHurtTarget(new ServerLevel(), target)); }
                    public static String loot(LivingEntity mob) { return String.valueOf(mob.shouldDropLoot(new ServerLevel())); }
                }""");
        return s;
    }
}
