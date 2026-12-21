/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.core.VersionShim;
import com.retromod.mapping.IntermediaryToMojangMapper;
import com.retromod.shim.ShimRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Old quart reads and writes of section biomes, old biome codecs and old structure piece builds on 26.4's shapes. */
class LegacyBiomeStorage264Test {

    private static final String HELPER = LegacyBiomeStorage264Bridge.HELPER;
    private static final String CHUNK = "net/minecraft/world/level/chunk/";
    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("A quart write through a section's biomes fills every block of that quart, under the container's lock")
    void quartWriteFillsTheQuart(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Object section = run.loadClass("net.minecraft.world.level.chunk.LevelChunkSection").getConstructor().newInstance();

        run.call("mod/Biomes", "setQuart", section, 1, 2, 3, "desert");

        Object biomes = section.getClass().getMethod("getBiomes").invoke(section);
        assertEquals("desert", blockAt(biomes, 4, 8, 12), "the quart's first block");
        assertEquals("desert", blockAt(biomes, 7, 11, 15), "the quart's last block");
        assertEquals("plains", blockAt(biomes, 8, 8, 12), "the next quart is untouched");
        assertEquals("plains", blockAt(biomes, 1, 2, 3), "26.4 would have read the quart as this block");
        assertEquals(1, biomes.getClass().getField("locks").get(biomes), "set takes the lock once, as the host's set does");
    }

    @Test
    @DisplayName("A quart swap answers the quart's old biome and replaces the whole quart")
    void quartSwapAnswersTheOldBiome(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Object section = run.loadClass("net.minecraft.world.level.chunk.LevelChunkSection").getConstructor().newInstance();

        assertEquals("plains", run.call("mod/Biomes", "swapQuart", section, 3, 0, 0, "jungle"));
        assertEquals("jungle", run.call("mod/Biomes", "readQuart", section, 3, 0, 0), "a quart read sees the quart written");
        Object biomes = section.getClass().getMethod("getBiomes").invoke(section);
        assertEquals("jungle", blockAt(biomes, 14, 3, 2));
        assertEquals(0, biomes.getClass().getField("locks").get(biomes), "the unchecked swap stays unlocked");
    }

    @Test
    @DisplayName("A container built on createForBiomes and filled in a 4x4x4 loop holds each value over its quart's blocks")
    void quartLoopFillsPerBlockContainer(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Object[] values = new Object[64];
        for (int i = 0; i < values.length; i++) values[i] = "biome" + i;

        Object biomes = run.call("mod/Biomes", "readQuarts", values, "plains");

        // Quart (1, 2, 3) is the loop's entry y * 16 + z * 4 + x.
        assertEquals("biome45", blockAt(biomes, 5, 9, 13));
        assertEquals("biome0", blockAt(biomes, 3, 3, 3));
        assertEquals("biome63", blockAt(biomes, 15, 15, 15));
    }

    @Test
    @DisplayName("Block states, a container from a parameter and a block-state strategy keep block coordinates")
    void otherContainersAreLeftAlone(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Object section = run.loadClass("net.minecraft.world.level.chunk.LevelChunkSection").getConstructor().newInstance();
        Object states = section.getClass().getMethod("getStates").invoke(section);
        states.getClass().getMethod("set", int.class, int.class, int.class, Object.class).invoke(states, 5, 6, 7, "stone");

        assertEquals("stone", run.call("mod/Biomes", "blockState", section, 5, 6, 7));
        assertEquals("stone", run.call("mod/Biomes", "fromParameter", states, 5, 6, 7));
        assertEquals("ore", run.call("mod/Biomes", "blockStrategy", "air"));

        Map<String, byte[]> mod = transformed(dir.resolve("again"));
        for (String method : List.of("blockState", "fromParameter", "blockStrategy")) {
            assertFalse(BridgeHarness.calls(mod.get("mod/Biomes"), method).stream().anyMatch(c -> c.startsWith(HELPER)),
                    method + " is not proven to hold biomes, so it keeps the host's call");
        }
    }

    @Test
    @DisplayName("A 26.3 mod takes the repair through the 26.4 step on Fabric and NeoForge")
    void mod263ThroughTheShimChain() {
        for (String loader : List.of("fabric", "neoforge")) {
            RetromodTransformer t = chain(loader, "26.3", "26.4", false);
            byte[] out = t.transformClass(mojangCaller(), "mod/Calls");
            assertTrue(BridgeHarness.calls(out, "swap").contains(HELPER + ".getAndSetUnchecked(L" + CHUNK
                    + "PalettedContainer;IIILjava/lang/Object;)Ljava/lang/Object;"), loader + " rewrites the quart swap");
            assertTrue(BridgeHarness.calls(out, "codec").contains(HELPER + ".biomeContainerCodec(L" + CHUNK
                    + "PalettedContainerFactory;)Lcom/mojang/serialization/Codec;"), loader + " routes the biome codec");
            assertTrue(BridgeHarness.calls(out, "codecRO").contains(HELPER + ".codecRO(Lcom/mojang/serialization/Codec;L" + CHUNK
                    + "Strategy;Ljava/lang/Object;)Lcom/mojang/serialization/Codec;"), loader + " routes a mod-built container codec");
            t.clearRedirectsForTesting();
        }
    }

    @Test
    @DisplayName("A 1.20.1 Fabric mod's WorldEdit-style biome write takes the repair after the intermediary remap")
    void fabric1201ThroughTheWholeChain() {
        RetromodTransformer t = chain("fabric", "1.20.1", "26.4", true);
        byte[] out = t.transformClass(intermediaryCaller(), "mod/Calls");
        assertTrue(BridgeHarness.calls(out, "swap").contains(HELPER + ".getAndSetUnchecked(L" + CHUNK
                + "PalettedContainer;IIILjava/lang/Object;)Ljava/lang/Object;"), "the remapped call reaches the helper");
    }

    @Test
    @DisplayName("A 26.3 host keeps every call as the mod wrote it")
    void host263IsUntouched() {
        RetromodTransformer t = chain("fabric", "26.1", "26.3", false);
        byte[] out = t.transformClass(mojangCaller(), "mod/Calls");
        for (String method : List.of("swap", "codec", "codecRO")) {
            assertFalse(BridgeHarness.calls(out, method).stream().anyMatch(c -> c.startsWith(HELPER)),
                    method + " stays the host's on 26.3, where the old meaning is the host's own");
        }
    }

    @Test
    @DisplayName("Retromod's own rebuilt classes are left alone")
    void retromodsOwnClassesAreLeftAlone() {
        byte[] own = mojangCallerNamed("com/retromod/legacyapi/probe/Calls");
        assertArrayEquals(own, LegacyBiomeStorage264Bridge.apply(own));
    }

    private static Object blockAt(Object container, int x, int y, int z) throws Exception {
        return container.getClass().getMethod("get", int.class, int.class, int.class).invoke(container, x, y, z);
    }

    private static BridgeHarness.Run run(Path dir) throws Exception {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), host264());
        return new BridgeHarness.Run(host, transformed(dir.resolve("old")));
    }

    private static Map<String, byte[]> transformed(Path dir) throws Exception {
        Map<String, byte[]> old = BridgeHarness.compile(dir, oldMod());
        return BridgeHarness.transform("26.4", LegacyBiomeStorage264Bridge::register, BridgeHarness.only(old, "mod/"));
    }

    // The chain a mod takes to the host, as the CLI and the game register it.
    private static RetromodTransformer chain(String loader, String source, String host, boolean intermediary) {
        RetromodVersion.TARGET_MC_VERSION = host;
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.clearRedirectsForTesting();
        if (intermediary) IntermediaryToMojangMapper.applyTo(t);
        ShimRegistry registry = new ShimRegistry();
        ServiceLoader.load(VersionShim.class).forEach(registry::register);
        for (VersionShim shim : registry.findShimChain(loader, source, host)) shim.registerRedirects(t);
        t.setModSourceVersion(source);
        return t;
    }

    private static byte[] mojangCaller() {
        return mojangCallerNamed("mod/Calls");
    }

    // A 26.3 mod's calls, Mojang-named: WorldEdit's quart swap, JourneyMap's codec and Bobby's codec.
    private static byte[] mojangCallerNamed(String name) {
        return caller(name, CHUNK + "LevelChunkSection", "getBiomes", "()L" + CHUNK + "PalettedContainerRO;",
                CHUNK + "PalettedContainer", "getAndSetUnchecked", true);
    }

    // The same swap as Loom compiles it for 1.20.1.
    private static byte[] intermediaryCaller() {
        return caller("mod/Calls", "net/minecraft/class_2826", "method_38294", "()Lnet/minecraft/class_7522;",
                "net/minecraft/class_2841", "method_16678", false);
    }

    private static byte[] caller(String name, String section, String getBiomes, String getBiomesDesc, String container, String swap,
            boolean withCodecs) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        MethodVisitor m = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "swap",
                "(L" + section + ";Ljava/lang/Object;)Ljava/lang/Object;", null, null);
        m.visitCode();
        m.visitVarInsn(Opcodes.ALOAD, 0);
        m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, section, getBiomes, getBiomesDesc, false);
        m.visitTypeInsn(Opcodes.CHECKCAST, container);
        m.visitInsn(Opcodes.ICONST_1);
        m.visitInsn(Opcodes.ICONST_2);
        m.visitInsn(Opcodes.ICONST_3);
        m.visitVarInsn(Opcodes.ALOAD, 1);
        m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, container, swap, "(IIILjava/lang/Object;)Ljava/lang/Object;", false);
        m.visitInsn(Opcodes.ARETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
        if (withCodecs) {
            String codec = "Lcom/mojang/serialization/Codec;";
            m = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "codec", "(L" + CHUNK + "PalettedContainerFactory;)" + codec, null, null);
            m.visitCode();
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, CHUNK + "PalettedContainerFactory", "biomeContainerCodec", "()" + codec, false);
            m.visitInsn(Opcodes.ARETURN);
            m.visitMaxs(0, 0);
            m.visitEnd();
            m = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "codecRO",
                    "(" + codec + "Lnet/minecraft/core/IdMap;Ljava/lang/Object;)" + codec, null, null);
            m.visitCode();
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitVarInsn(Opcodes.ALOAD, 1);
            m.visitMethodInsn(Opcodes.INVOKESTATIC, CHUNK + "Strategy", "createForBiomes",
                    "(Lnet/minecraft/core/IdMap;)L" + CHUNK + "Strategy;", false);
            m.visitVarInsn(Opcodes.ALOAD, 2);
            m.visitMethodInsn(Opcodes.INVOKESTATIC, CHUNK + "PalettedContainer", "codecRO",
                    "(" + codec + "L" + CHUNK + "Strategy;Ljava/lang/Object;)" + codec, false);
            m.visitInsn(Opcodes.ARETURN);
            m.visitMaxs(0, 0);
            m.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    // 26.3's chunk containers as a mod compiles against them, and the mod's calls modeled on the corpus mods that make them.
    private static Map<String, String> oldMod() {
        Map<String, String> sources = new HashMap<>();
        sources.put("net/minecraft/core/IdMap.java", "package net.minecraft.core; public interface IdMap<T> {}");
        sources.put("net/minecraft/world/level/chunk/PalettedContainerRO.java",
                "package net.minecraft.world.level.chunk; public interface PalettedContainerRO<T> { T get(int x, int y, int z); }");
        sources.put("net/minecraft/world/level/chunk/Strategy.java", """
                package net.minecraft.world.level.chunk;
                public abstract class Strategy<T> {
                    public static <T> Strategy<T> createForBiomes(net.minecraft.core.IdMap<T> ids) { return null; }
                    public static <T> Strategy<T> createForBlockStates(net.minecraft.core.IdMap<T> ids) { return null; }
                }
                """);
        sources.put("net/minecraft/world/level/chunk/PalettedContainer.java", """
                package net.minecraft.world.level.chunk;
                public class PalettedContainer<T> implements PalettedContainerRO<T> {
                    public PalettedContainer(T fallback, Strategy<T> strategy) {}
                    public T get(int x, int y, int z) { return null; }
                    public void set(int x, int y, int z, T value) {}
                    public T getAndSetUnchecked(int x, int y, int z, T value) { return null; }
                }
                """);
        sources.put("net/minecraft/world/level/chunk/LevelChunkSection.java", """
                package net.minecraft.world.level.chunk;
                public class LevelChunkSection {
                    public PalettedContainerRO<Object> getBiomes() { return null; }
                    public PalettedContainer<Object> getStates() { return null; }
                }
                """);
        sources.put("mod/Biomes.java", """
                package mod;
                import net.minecraft.core.IdMap;
                import net.minecraft.world.level.chunk.*;
                @SuppressWarnings({"unchecked", "rawtypes"})
                public class Biomes {
                    // Carpet's set_biome.
                    public static void setQuart(LevelChunkSection section, int qx, int qy, int qz, Object biome) {
                        ((PalettedContainer<Object>) section.getBiomes()).set(qx & 3, qy & 3, qz & 3, biome);
                    }
                    // WorldEdit's setBiome.
                    public static Object swapQuart(LevelChunkSection section, int qx, int qy, int qz, Object biome) {
                        return ((PalettedContainer<Object>) section.getBiomes()).getAndSetUnchecked(qx, qy, qz, biome);
                    }
                    public static Object readQuart(LevelChunkSection section, int qx, int qy, int qz) {
                        return section.getBiomes().get(qx, qy, qz);
                    }
                    // JourneyMap's network read: a container filled quart by quart.
                    public static PalettedContainer<Object> readQuarts(Object[] values, Object fallback) {
                        PalettedContainer<Object> biomes = new PalettedContainer<>(fallback, Strategy.createForBiomes(new IdMap<Object>() {}));
                        int i = 0;
                        for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++) biomes.set(x, y, z, values[i++]);
                        return biomes;
                    }
                    public static Object blockState(LevelChunkSection section, int x, int y, int z) {
                        return section.getStates().get(x, y, z);
                    }
                    public static Object fromParameter(PalettedContainer<Object> container, int x, int y, int z) {
                        return container.get(x, y, z);
                    }
                    public static Object blockStrategy(Object fallback) {
                        PalettedContainer container = new PalettedContainer(fallback, Strategy.createForBlockStates(new IdMap<Object>() {}));
                        container.set(1, 2, 3, "ore");
                        return container.get(1, 2, 3);
                    }
                }
                """);
        return sources;
    }

    // 26.4's per-block containers, recording the lock, and the types the helper names.
    private static Map<String, String> host264() {
        Map<String, String> sources = new HashMap<>();
        sources.put("net/minecraft/core/IdMap.java", "package net.minecraft.core; public interface IdMap<T> {}");
        sources.put("net/minecraft/core/QuartPos.java",
                "package net.minecraft.core; public final class QuartPos { public static int toBlock(int q) { return q << 2; } }");
        sources.put("net/minecraft/world/level/chunk/PalettedContainerRO.java",
                "package net.minecraft.world.level.chunk; public interface PalettedContainerRO<T> { T get(int x, int y, int z); }");
        sources.put("net/minecraft/world/level/chunk/Strategy.java", """
                package net.minecraft.world.level.chunk;
                public abstract class Strategy<T> {
                    public static <T> Strategy<T> createForBiomes(net.minecraft.core.IdMap<T> ids) { return new Strategy<T>() {}; }
                    public static <T> Strategy<T> createForBlockStates(net.minecraft.core.IdMap<T> ids) { return new Strategy<T>() {}; }
                }
                """);
        sources.put("net/minecraft/world/level/chunk/PalettedContainer.java", """
                package net.minecraft.world.level.chunk;
                public class PalettedContainer<T> implements PalettedContainerRO<T> {
                    private final Object[] values = new Object[4096];
                    public int locks;
                    public PalettedContainer(T fallback, Strategy<T> strategy) { java.util.Arrays.fill(values, fallback); }
                    private static int index(int x, int y, int z) {
                        if ((x | y | z) < 0 || x > 15 || y > 15 || z > 15) throw new IllegalArgumentException("outside the section");
                        return (y << 8) | (z << 4) | x;
                    }
                    @SuppressWarnings("unchecked") public T get(int x, int y, int z) { return (T) values[index(x, y, z)]; }
                    public void set(int x, int y, int z, T value) { values[index(x, y, z)] = value; }
                    public T getAndSetUnchecked(int x, int y, int z, T value) { T old = get(x, y, z); set(x, y, z, value); return old; }
                    public void acquire() { locks++; }
                    public void release() {}
                    public void fillUnchecked(int x0, int y0, int z0, int x1, int y1, int z1, T value) {
                        for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) for (int x = x0; x <= x1; x++) set(x, y, z, value);
                    }
                }
                """);
        sources.put("net/minecraft/world/level/chunk/LevelChunkSection.java", """
                package net.minecraft.world.level.chunk;
                public class LevelChunkSection {
                    private final PalettedContainer<Object> biomes = new PalettedContainer<>("plains", Strategy.createForBiomes(null));
                    private final PalettedContainer<Object> states = new PalettedContainer<>("air", Strategy.createForBlockStates(null));
                    public PalettedContainerRO<Object> getBiomes() { return biomes; }
                    public PalettedContainer<Object> getStates() { return states; }
                }
                """);
        return sources;
    }
}
