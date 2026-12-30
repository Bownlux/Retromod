/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.core.VersionShim;
import com.retromod.shim.fabric.Fabric_26_1_to_26_2;
import com.retromod.shim.fabric.Fabric_26_2_to_26_3;
import com.retromod.shim.forge.Forge_26_1_to_26_2;
import com.retromod.shim.forge.Forge_26_2_to_26_3;
import com.retromod.shim.neoforge.NeoForge_26_1_to_26_2;
import com.retromod.shim.neoforge.NeoForge_26_2_to_26_3;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static com.retromod.shim.common.BridgeHarness.*;
import static org.junit.jupiter.api.Assertions.*;

/** Old mods' per-axis {@code withinManhattan} and its stream, flat world preset, entity creation from saved data and font ids, on hosts that renamed or removed them. */
class LegacyRemovedWorldMembersTest {

    private static final String WALKER = "mod/FootstepSolver";
    private static final String PRESETS = "mod/DebugWorlds";
    private static final String CARRY = "mod/CarriedEntity";
    private static final String HOST_WALK = LegacyBlockPosRanges263.BLOCK_POS + "." + LegacyBlockPosRanges263.HOST_WALK
            + LegacyBlockPosRanges263.WALK;
    private static final String REBUILT_STREAM = LegacyBlockPosRanges263.HELPER + ".withinManhattanStream"
            + LegacyBlockPosRanges263.STREAM;
    private static final String REBUILT_FLAT = Legacy262MemberBridge.PRESETS_HELPER + ".createFlatWorldDimensions"
            + Legacy262MemberBridge.FLAT_DIMENSIONS;
    private static final String REBUILT_CREATE = Legacy262MemberBridge.SPAWN_REASONS + ".create"
            + Legacy262MemberBridge.CREATE_BY_REASON;

    @TempDir
    static Path dir;

    private static Map<String, byte[]> walkerMod;
    private static byte[] blockPos262;
    private static Map<String, byte[]> host263;
    private static Map<String, byte[]> presetMod;
    private static Map<String, byte[]> carryMod;
    private static Map<String, byte[]> fontMod;
    private static Map<String, byte[]> fontHost262;

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    private static final String VEC3I = """
            package net.minecraft.core;
            public class Vec3i {
                private final int x, y, z;
                public Vec3i(int x, int y, int z) { this.x = x; this.y = y; this.z = z; }
                public int getX() { return x; }
                public int getY() { return y; }
                public int getZ() { return z; }
            }""";

    @BeforeAll
    static void compileShapes() throws Exception {
        Map<String, byte[]> walkOld = compile(dir.resolve("walk-old"), Map.of(
                "net/minecraft/core/Vec3i.java", VEC3I,
                "net/minecraft/core/BlockPos.java", """
                        package net.minecraft.core;
                        public class BlockPos extends Vec3i {
                            public BlockPos(int x, int y, int z) { super(x, y, z); }
                            public static Iterable<BlockPos> withinManhattan(BlockPos origin, int x, int y, int z) { return null; }
                            public static java.util.stream.Stream<BlockPos> withinManhattanStream(BlockPos origin, int x, int y, int z) { return null; }
                        }""",
                "mod/FootstepSolver.java", """
                        package mod;
                        import net.minecraft.core.BlockPos;
                        import java.util.stream.Collectors;
                        public class FootstepSolver {
                            public static String walk(int x, int y, int z) {
                                StringBuilder out = new StringBuilder();
                                for (BlockPos pos : BlockPos.withinManhattan(new BlockPos(5, 6, 7), x, y, z)) {
                                    if (out.length() > 0) out.append(' ');
                                    out.append(pos.getX()).append('/').append(pos.getY()).append('/').append(pos.getZ());
                                }
                                return out.toString();
                            }
                            public static String stream(int x, int y, int z) {
                                return BlockPos.withinManhattanStream(new BlockPos(5, 6, 7), x, y, z)
                                        .map(pos -> pos.getX() + "/" + pos.getY() + "/" + pos.getZ()).collect(Collectors.joining(" "));
                            }
                        }"""));
        walkerMod = only(walkOld, "mod/");
        blockPos262 = walkOld.get(LegacyBlockPosRanges263.BLOCK_POS);
        // The renamed walk hands back the origin and the reaches it was given, so a test sees what the old call passes on.
        host263 = compile(dir.resolve("walk-host"), Map.of(
                "net/minecraft/core/Vec3i.java", VEC3I,
                "net/minecraft/core/BlockPos.java", """
                        package net.minecraft.core;
                        public class BlockPos extends Vec3i {
                            public BlockPos(int x, int y, int z) { super(x, y, z); }
                            public static Iterable<BlockPos> withinManhattan(BlockPos origin, int reach) { return null; }
                            public static Iterable<BlockPos> withinBoxByManhattanDistance(BlockPos origin, int x, int y, int z) {
                                return java.util.List.of(origin, new BlockPos(x, y, z));
                            }
                        }"""));
        presetMod = only(compile(dir.resolve("preset-old"), Map.of(
                "net/minecraft/core/HolderLookup.java", "package net.minecraft.core; public interface HolderLookup { interface Provider {} }",
                "net/minecraft/world/level/levelgen/WorldDimensions.java",
                "package net.minecraft.world.level.levelgen; public class WorldDimensions {}",
                "net/minecraft/world/level/levelgen/presets/WorldPresets.java", """
                        package net.minecraft.world.level.levelgen.presets;
                        public class WorldPresets {
                            public static net.minecraft.world.level.levelgen.WorldDimensions createFlatWorldDimensions(
                                    net.minecraft.core.HolderLookup.Provider registries) { return null; }
                        }""",
                "mod/DebugWorlds.java", """
                        package mod;
                        import java.util.function.Function;
                        import net.minecraft.core.HolderLookup;
                        import net.minecraft.world.level.levelgen.WorldDimensions;
                        import net.minecraft.world.level.levelgen.presets.WorldPresets;
                        public class DebugWorlds {
                            public static WorldDimensions direct(HolderLookup.Provider r) { return WorldPresets.createFlatWorldDimensions(r); }
                            public static Function<HolderLookup.Provider, WorldDimensions> reference() { return WorldPresets::createFlatWorldDimensions; }
                        }""")), "mod/");
        carryMod = only(compile(dir.resolve("carry-old"), Map.of(
                "net/minecraft/world/level/storage/ValueInput.java", "package net.minecraft.world.level.storage; public interface ValueInput {}",
                "net/minecraft/world/level/Level.java", "package net.minecraft.world.level; public class Level {}",
                "net/minecraft/world/entity/Entity.java", "package net.minecraft.world.entity; public class Entity {}",
                "net/minecraft/world/entity/EntitySpawnReason.java",
                "package net.minecraft.world.entity; public enum EntitySpawnReason { BUCKET }",
                "net/minecraft/world/entity/EntityType.java", """
                        package net.minecraft.world.entity;
                        public class EntityType {
                            public static java.util.Optional<Entity> create(net.minecraft.world.level.storage.ValueInput input,
                                    net.minecraft.world.level.Level level, EntitySpawnReason reason) { return null; }
                        }""",
                "mod/CarriedEntity.java", """
                        package mod;
                        import net.minecraft.world.entity.*;
                        public class CarriedEntity {
                            public static Object place(net.minecraft.world.level.storage.ValueInput input, net.minecraft.world.level.Level level) {
                                return EntityType.create(input, level, EntitySpawnReason.BUCKET);
                            }
                        }""")), "mod/");
    }

    @BeforeAll
    static void compileFontShapes() throws Exception {
        String identifier = """
                package net.minecraft.resources;
                public record Identifier(String namespace, String path) {
                    public static Identifier withDefaultNamespace(String path) { return new Identifier("minecraft", path); }
                    public String toString() { return namespace + ":" + path; }
                }""";
        fontMod = only(compile(dir.resolve("font-old"), Map.of(
                "net/minecraft/resources/Identifier.java", identifier,
                "net/minecraft/client/Minecraft.java", """
                        package net.minecraft.client;
                        public class Minecraft {
                            public static final net.minecraft.resources.Identifier UNIFORM_FONT = null;
                            public static final net.minecraft.resources.Identifier ALT_FONT = null;
                        }""",
                "mod/BookFonts.java", """
                        package mod;
                        public class BookFonts {
                            public static String fonts() { return net.minecraft.client.Minecraft.UNIFORM_FONT + " " + net.minecraft.client.Minecraft.ALT_FONT; }
                        }""")), "mod/");
        fontHost262 = compile(dir.resolve("font-host"), Map.of(
                "net/minecraft/resources/Identifier.java", identifier,
                "net/minecraft/client/Minecraft.java", "package net.minecraft.client; public class Minecraft {}"));
    }

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("on 26.3 the per-axis walk fails as written and, mapped, hands the host's renamed walk the same origin and reaches")
    void walkReachesTheRenamedHostWalk() throws Throwable {
        Run old = new Run(host263, walkerMod);
        assertInstanceOf(NoSuchMethodError.class, assertThrows(Throwable.class, () -> old.call(WALKER, "walk", 1, 2, 1)),
                "26.3 has the per-axis walk only under its new name");
        assertInstanceOf(NoSuchMethodError.class, assertThrows(Throwable.class, () -> old.call(WALKER, "stream", 1, 2, 1)),
                "26.3 has no stream form");

        Run bridged = new Run(host263, transform("26.3", LegacyBlockPosRanges263::register, walkerMod));
        assertEquals("5/6/7 1/2/1", bridged.call(WALKER, "walk", 1, 2, 1), "PresenceFootsteps' shape: (r, 2, r)");
        assertEquals("5/6/7 2/-1/1", bridged.call(WALKER, "walk", 2, -1, 1), "a negative reach is passed on as it is");
        assertEquals("5/6/7 1/2/1", bridged.call(WALKER, "stream", 1, 2, 1), "the stream form streams the host's walk");
    }

    @Test
    @DisplayName("each loader's 26.2 to 26.3 shim maps the walk, and a host with the old name or without the new one keeps the call")
    void everyLoaderMapsTheWalkFrom263() {
        for (VersionShim shim : List.of(new Fabric_26_2_to_26_3(), new Forge_26_2_to_26_3(), new NeoForge_26_2_to_26_3())) {
            Map<String, byte[]> out = transform("26.4.1", shim::registerRedirects, walkerMod);
            assertTrue(calls(out.get(WALKER), "walk").contains(HOST_WALK), shim.getShimName());
            assertTrue(calls(out.get(WALKER), "stream").contains(REBUILT_STREAM), shim.getShimName());
        }
        Map<String, byte[]> kept = transform("26.2", LegacyBlockPosRanges263::register, walkerMod);
        assertFalse(calls(kept.get(WALKER), "walk").contains(HOST_WALK), "26.2 still has the per-axis walk");

        assertTrue(LegacyBlockPosRanges263.renamedPerAxisWalk(node(host263.get(LegacyBlockPosRanges263.BLOCK_POS))), "26.3's shape");
        assertFalse(LegacyBlockPosRanges263.renamedPerAxisWalk(node(blockPos262)), "26.2's shape keeps its own walk");
        ClassNode neither = node(host263.get(LegacyBlockPosRanges263.BLOCK_POS));
        neither.methods.removeIf(method -> method.name.equals(LegacyBlockPosRanges263.HOST_WALK));
        assertFalse(LegacyBlockPosRanges263.renamedPerAxisWalk(neither), "a host without either walk gets no guessed mapping");
    }

    @Test
    @DisplayName("the flat preset and entity creation are bridged from 26.2 on every loader, method references included")
    void removedIn262AreBridgedOnEveryLoader() {
        for (VersionShim shim : List.of(new Fabric_26_1_to_26_2(), new Forge_26_1_to_26_2(), new NeoForge_26_1_to_26_2())) {
            Map<String, byte[]> presets = transform("26.4.1", shim::registerRedirects, presetMod);
            assertTrue(calls(presets.get(PRESETS), "direct").contains(REBUILT_FLAT), shim.getShimName());
            assertTrue(handles(presets.get(PRESETS), "reference").contains(REBUILT_FLAT),
                    shim.getShimName() + ": Konkrete passes the old method on as a reference");
            Map<String, byte[]> carry = transform("26.4.1", shim::registerRedirects, carryMod);
            assertTrue(calls(carry.get(CARRY), "place").contains(REBUILT_CREATE), shim.getShimName());
        }
        Map<String, byte[]> kept = transform("26.1.2", Legacy262MemberBridge::register, presetMod);
        assertFalse(calls(kept.get(PRESETS), "direct").contains(REBUILT_FLAT), "26.1 still has the flat preset call");
    }

    @Test
    @DisplayName("the font ids 26.2 removed read as the same ids, whose fonts the game still ships")
    void fontIdsReadAsBefore() throws Throwable {
        Run old = new Run(fontHost262, fontMod);
        assertInstanceOf(NoSuchFieldError.class, assertThrows(Throwable.class, () -> old.call("mod/BookFonts", "fonts")));
        Run bridged = new Run(fontHost262, transform("26.2", Legacy262MemberBridge::register, fontMod));
        assertEquals("minecraft:uniform minecraft:alt", bridged.call("mod/BookFonts", "fonts"));
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    /** Each method handle the method's invokedynamic instructions pass, as {@code owner.name(desc)}. */
    private static List<String> handles(byte[] bytes, String method) {
        List<String> handles = new java.util.ArrayList<>();
        for (var insn : method(bytes, method).instructions) {
            if (!(insn instanceof org.objectweb.asm.tree.InvokeDynamicInsnNode indy)) continue;
            for (Object argument : indy.bsmArgs) {
                if (argument instanceof org.objectweb.asm.Handle handle) {
                    handles.add(handle.getOwner() + "." + handle.getName() + handle.getDesc());
                }
            }
        }
        return handles;
    }
}
