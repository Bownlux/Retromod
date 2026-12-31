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

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** A 26.2 mod's reads of invulnerableTime, instance view vector calls and widened mineshaft piece calls run on 26.3's shapes. */
class LegacyClosedMembers263Test {

    private static final String ENTITY = "net/minecraft/world/entity/Entity";
    // The 26.2 client jar where Fabric Loom keeps it; the real-jar check is skipped on a machine without one.
    private static final Path CLIENT_262 = Path.of(System.getProperty("user.home"), ".gradle/caches/fabric-loom/26.2/minecraft-client.jar");

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("Carry On's and GeckoLib's invulnerableTime reads and writes go through 26.3's getter and setter, through any entity type")
    void invulnerableTime(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Object living = run.loadClass("net.minecraft.world.entity.LivingEntity").getConstructor().newInstance();
        assertEquals(15, run.call("mod/Calls", "bump", living), "the old += reads through the getter and writes through the setter");
        assertEquals(15, run.call("mod/Calls", "read", living), "a read naming LivingEntity reaches the same private field");
    }

    @Test
    @DisplayName("Supplementaries' instance call of the now static calculateViewVector drops the receiver, and a static call stays")
    void viewVector(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Object villager = run.loadClass("net.minecraft.world.entity.npc.villager.Villager").getConstructor().newInstance();
        assertEquals("view 10.0 20.0", run.call("mod/Calls", "view", villager).toString());

        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("host"), host(true));
        Map<String, String> newer = host(true);
        newer.put("mod/Newer.java", """
                package mod;
                public class Newer {
                    public static Object view() { return net.minecraft.world.entity.Entity.calculateViewVector(1f, 2f); }
                }
                """);
        Map<String, byte[]> compiled = BridgeHarness.only(BridgeHarness.compile(dir.resolve("newer"), newer), "mod/");
        Map<String, byte[]> mod = BridgeHarness.transform("26.3", t -> LegacyClosedMembers263.register(t, classes(host)), compiled, host);
        assertEquals(List.of(ENTITY + ".calculateViewVector(FF)Lnet/minecraft/world/phys/Vec3;"),
                BridgeHarness.calls(mod.get("mod/Newer"), "view"), "a mod built for 26.3 already calls it statically");
    }

    @Test
    @DisplayName("A widened 26.2 call of the private mineshaft piece generator reaches 26.3's builder form reflectively")
    void mineshaftPiece(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Object builder = run.loadClass("net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder")
                .getConstructor().newInstance();
        assertEquals("piece at 1,2,3 depth 4", run.call("mod/Calls", "piece", builder).toString());
        assertEquals("[piece at 1,2,3 depth 4]", builder.toString(), "the generator added the piece to the builder it was given");
    }

    @Test
    @DisplayName("A 26.2 host keeps every member, and an unreadable host decides by the target version")
    void gates(@TempDir Path dir) throws Exception {
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), host(false));
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        assertEquals(new LegacyClosedMembers263.Changes(false, false, false), LegacyClosedMembers263.changes(classes(old)));
        assertEquals(new LegacyClosedMembers263.Changes(true, true, true), LegacyClosedMembers263.changes(name -> null));
        RetromodVersion.TARGET_MC_VERSION = "26.2";
        assertEquals(new LegacyClosedMembers263.Changes(false, false, false), LegacyClosedMembers263.changes(name -> null));

        RetromodTransformer t = RetromodTransformer.getInstance();
        t.clearRedirectsForTesting();
        LegacyClosedMembers263.register(t, classes(old));
        assertFalse(t.getSyntheticClasses().containsKey(LegacyClosedMembers263.HELPER), "a 26.2 host needs no helper");
    }

    @Test
    @DisplayName("The redirected piece descriptor is the generator's shape in the real 26.2 game jar, and the gate leaves that jar alone")
    void oldPieceDescriptor() throws Exception {
        assumeTrue(Files.isRegularFile(CLIENT_262), "no 26.2 game jar at " + CLIENT_262);
        try (ZipFile jar = new ZipFile(CLIENT_262.toFile())) {
            Function<String, ClassNode> real = jarClasses(jar);
            List<String> generators = real.apply(LegacyClosedMembers263.MINESHAFT).methods.stream()
                    .filter(m -> m.name.equals("generateAndAddPiece")).map(m -> m.desc).toList();
            assertEquals(List.of(LegacyClosedMembers263.OLD_PIECE), generators, "the one generator 26.2 has, which old wideners name");

            // On a 26.3 target an unreadable class counts as changed, so each false here comes from the jar.
            RetromodVersion.TARGET_MC_VERSION = "26.3";
            assertEquals(new LegacyClosedMembers263.Changes(false, false, false), LegacyClosedMembers263.changes(real),
                    "26.2 keeps the public field, the instance view vector and the accessor-typed generator");
        }
    }

    /** Reads classes from a real game jar as the game's class lookup does. */
    private static Function<String, ClassNode> jarClasses(ZipFile jar) {
        return name -> {
            ZipEntry entry = jar.getEntry(name + ".class");
            if (entry == null) return null;
            try (InputStream in = jar.getInputStream(entry)) {
                ClassNode node = new ClassNode();
                new ClassReader(in).accept(node, ClassReader.SKIP_CODE);
                return node;
            } catch (IOException unreadable) {
                throw new UncheckedIOException(unreadable);
            }
        };
    }

    private static BridgeHarness.Run run(Path dir) throws Exception {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), host(true));
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oldMod());
        Map<String, byte[]> mod = BridgeHarness.transform("26.3", t -> {
            // The accessor's removal is what retypes the call to the builder, as in the real 26.3 step.
            LegacyStructurePieceAccessorBridge.register(t, name -> null);
            LegacyClosedMembers263.register(t, classes(host));
        }, BridgeHarness.only(old, "mod/"), host);
        return new BridgeHarness.Run(host, mod);
    }

    /** Reads a compiled host's classes as the game's class lookup does. */
    private static Function<String, ClassNode> classes(Map<String, byte[]> compiled) {
        return name -> {
            byte[] bytes = compiled.get(name);
            if (bytes == null) return null;
            ClassNode node = new ClassNode();
            new ClassReader(bytes).accept(node, ClassReader.SKIP_CODE);
            return node;
        };
    }

    // Carry On's pickup, GeckoLib's query, Supplementaries' raid mixin and elevator piece, as calls.
    private static Map<String, String> oldMod() {
        Map<String, String> sources = host(false);
        sources.put("mod/Calls.java", """
                package mod;
                import net.minecraft.world.entity.Entity;
                import net.minecraft.world.entity.LivingEntity;
                import net.minecraft.world.level.levelgen.structure.StructurePieceAccessor;
                import net.minecraft.world.level.levelgen.structure.structures.MineshaftPieces;
                public class Calls {
                    public static int bump(Entity entity) { entity.invulnerableTime += 5; return entity.invulnerableTime; }
                    public static int read(LivingEntity entity) { return entity.invulnerableTime; }
                    public static Object view(net.minecraft.world.entity.npc.villager.Villager villager) { return villager.calculateViewVector(10f, 20f); }
                    public static Object piece(StructurePieceAccessor pieces) {
                        return MineshaftPieces.generateAndAddPiece(null, pieces, null, 1, 2, 3, net.minecraft.core.Direction.NORTH, 4);
                    }
                }
                """);
        return sources;
    }

    // 26.2 as an access widener opened it, or 26.3 with the field private, the view vector static and the generator retyped.
    private static Map<String, String> host(boolean is263) {
        Map<String, String> sources = new HashMap<>();
        sources.put("net/minecraft/world/phys/Vec3.java", """
                package net.minecraft.world.phys;
                public record Vec3(double x, double y, double z) { public String toString() { return "view " + x + " " + y; } }
                """);
        sources.put("net/minecraft/world/entity/Entity.java", """
                package net.minecraft.world.entity;
                import net.minecraft.world.phys.Vec3;
                public class Entity {
                    %s
                }
                """.formatted(is263
                ? "private int invulnerableTime = 10; public int getInvulnerableTime() { return invulnerableTime; }"
                + " public void setInvulnerableTime(int time) { invulnerableTime = time; }"
                + " public static Vec3 calculateViewVector(float xRot, float yRot) { return new Vec3(xRot, yRot, 0); }"
                : "public int invulnerableTime = 10;"
                + " public final Vec3 calculateViewVector(float xRot, float yRot) { return new Vec3(xRot, yRot, 0); }"));
        sources.put("net/minecraft/world/entity/LivingEntity.java",
                "package net.minecraft.world.entity; public class LivingEntity extends Entity {}");
        sources.put("net/minecraft/world/entity/npc/villager/Villager.java",
                "package net.minecraft.world.entity.npc.villager; public class Villager extends net.minecraft.world.entity.LivingEntity {}");
        sources.put("net/minecraft/core/Direction.java", "package net.minecraft.core; public enum Direction { NORTH }");
        sources.put("net/minecraft/util/RandomSource.java", "package net.minecraft.util; public interface RandomSource {}");
        sources.put("net/minecraft/world/level/levelgen/structure/StructurePiece.java",
                "package net.minecraft.world.level.levelgen.structure; public abstract class StructurePiece {}");
        String builder = is263 ? "net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder"
                : "net.minecraft.world.level.levelgen.structure.StructurePieceAccessor";
        if (is263) {
            sources.put("net/minecraft/world/level/levelgen/structure/pieces/StructurePiecesBuilder.java", """
                    package net.minecraft.world.level.levelgen.structure.pieces;
                    public class StructurePiecesBuilder {
                        private final java.util.List<Object> pieces = new java.util.ArrayList<>();
                        public void addPiece(net.minecraft.world.level.levelgen.structure.StructurePiece piece) { pieces.add(piece); }
                        public String toString() { return pieces.toString(); }
                    }
                    """);
        } else {
            sources.put("net/minecraft/world/level/levelgen/structure/StructurePieceAccessor.java", """
                    package net.minecraft.world.level.levelgen.structure;
                    public interface StructurePieceAccessor { void addPiece(StructurePiece piece); }
                    """);
        }
        sources.put("net/minecraft/world/level/levelgen/structure/structures/MineshaftPieces.java", """
                package net.minecraft.world.level.levelgen.structure.structures;
                import net.minecraft.world.level.levelgen.structure.StructurePiece;
                public class MineshaftPieces {
                    public abstract static class MineShaftPiece extends StructurePiece {}
                    %s static MineShaftPiece generateAndAddPiece(StructurePiece start, %s pieces, net.minecraft.util.RandomSource random,
                            int x, int y, int z, net.minecraft.core.Direction direction, int depth) {
                        MineShaftPiece piece = new MineShaftPiece() { public String toString() { return "piece at " + x + "," + y + "," + z + " depth " + depth; } };
                        pieces.addPiece(piece);
                        return piece;
                    }
                }
                """.formatted(is263 ? "private" : "public", builder));
        return sources;
    }
}
