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
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A mod built for 26.3 that makes, extends and reads LookControl runs on 26.4, where LookControl is an interface. */
class LegacyLookControl264Test {

    private static final String CONTROL = "net/minecraft/world/entity/ai/control/";

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("A plain control, a mod subclass and a call through the interface keep their wanted position and ticks")
    void oldControlsRunOnTheInterface(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Object mob = run.loadClass("net.minecraft.world.entity.Mob").getConstructor().newInstance();
        assertEquals(6.0, run.call("mod/Calls", "plain", mob), "new LookControl(mob) and its three getters");
        assertEquals(9.0, run.call("mod/Calls", "own", mob), "the subclass's own getter call and its super.tick()");
        assertEquals(7.0, run.call("mod/Calls", "viaInterface", mob), "calls on a value typed as the old class");
    }

    @Test
    @DisplayName("A mod's control now extends StandardLookControl")
    void subclassMovesToTheKeptClass(@TempDir Path dir) throws Throwable {
        Map<String, byte[]> mod = transformed(dir);
        ClassNode node = new ClassNode();
        new ClassReader(mod.get("mod/SlowLook")).accept(node, 0);
        assertEquals(CONTROL + "StandardLookControl", node.superName);
        assertTrue(BridgeHarness.calls(mod.get("mod/SlowLook"), "tick").contains(CONTROL + "StandardLookControl.tick()V"),
                "super.tick() reaches the kept class");
    }

    private static BridgeHarness.Run run(Path dir) throws Exception {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), host264());
        return new BridgeHarness.Run(host, transformed(dir, host));
    }

    private static Map<String, byte[]> transformed(Path dir) throws Exception {
        return transformed(dir, BridgeHarness.compile(dir.resolve("new"), host264()));
    }

    private static Map<String, byte[]> transformed(Path dir, Map<String, byte[]> host) throws Exception {
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oldMod());
        return BridgeHarness.transform("26.4", LegacyLookControl264::register, BridgeHarness.only(old, "mod/"), host);
    }

    // 26.3: LookControl is a class with a wanted x, y and z.
    private static Map<String, String> oldMod() {
        return Map.of(
                "net/minecraft/world/entity/Mob.java", MOB,
                "net/minecraft/world/entity/ai/control/LookControl.java", """
                        package net.minecraft.world.entity.ai.control;
                        public class LookControl {
                            protected final net.minecraft.world.entity.Mob mob;
                            protected double wantedX, wantedY, wantedZ;
                            public LookControl(net.minecraft.world.entity.Mob mob) { this.mob = mob; }
                            public void setLookAt(double x, double y, double z) { wantedX = x; wantedY = y; wantedZ = z; }
                            public void tick() {}
                            public double getWantedX() { return wantedX; }
                            public double getWantedY() { return wantedY; }
                            public double getWantedZ() { return wantedZ; }
                        }
                        """,
                "mod/SlowLook.java", """
                        package mod;
                        import net.minecraft.world.entity.Mob;
                        import net.minecraft.world.entity.ai.control.LookControl;
                        public class SlowLook extends LookControl {
                            public int ticks;
                            public SlowLook(Mob mob) { super(mob); }
                            @Override public void tick() { ticks++; super.tick(); }
                            public double doubled() { return getWantedX() * 2; }
                        }
                        """,
                "mod/Calls.java", """
                        package mod;
                        import net.minecraft.world.entity.Mob;
                        import net.minecraft.world.entity.ai.control.LookControl;
                        public class Calls {
                            public static double plain(Mob mob) {
                                LookControl control = new LookControl(mob);
                                control.setLookAt(1, 2, 3);
                                return control.getWantedX() + control.getWantedY() + control.getWantedZ();
                            }
                            public static double own(Mob mob) {
                                SlowLook look = new SlowLook(mob);
                                look.setLookAt(4, 5, 6);
                                look.tick();
                                return look.doubled() + look.ticks;
                            }
                            public static double viaInterface(Mob mob) {
                                LookControl control = new SlowLook(mob);
                                control.setLookAt(7, 0, 0);
                                control.tick();
                                return control.getWantedX();
                            }
                        }
                        """);
    }

    // 26.4: LookControl is an interface and the class lives on as StandardLookControl.
    private static Map<String, String> host264() {
        return Map.of(
                "net/minecraft/world/entity/Mob.java", MOB,
                "net/minecraft/world/phys/Vec3.java", """
                        package net.minecraft.world.phys;
                        public class Vec3 {
                            public final double x, y, z;
                            public Vec3(double x, double y, double z) { this.x = x; this.y = y; this.z = z; }
                        }
                        """,
                "net/minecraft/world/entity/ai/control/LookControl.java", """
                        package net.minecraft.world.entity.ai.control;
                        public interface LookControl {
                            void setLookAt(double x, double y, double z);
                            void tick();
                            net.minecraft.world.phys.Vec3 getWantedPosition();
                        }
                        """,
                "net/minecraft/world/entity/ai/control/StandardLookControl.java", """
                        package net.minecraft.world.entity.ai.control;
                        public class StandardLookControl implements LookControl {
                            protected final net.minecraft.world.entity.Mob mob;
                            protected double wantedX, wantedY, wantedZ;
                            public StandardLookControl(net.minecraft.world.entity.Mob mob) { this.mob = mob; }
                            public void setLookAt(double x, double y, double z) { wantedX = x; wantedY = y; wantedZ = z; }
                            public void tick() {}
                            public net.minecraft.world.phys.Vec3 getWantedPosition() { return new net.minecraft.world.phys.Vec3(wantedX, wantedY, wantedZ); }
                        }
                        """);
    }

    private static final String MOB = """
            package net.minecraft.world.entity;
            public class Mob {}
            """;
}
