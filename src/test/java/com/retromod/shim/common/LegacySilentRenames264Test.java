/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.core.VersionShim;
import com.retromod.shim.ShimRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Old fluid predicates and structure piece reads keep 26.3's meaning on 26.4. */
class LegacySilentRenames264Test {

    private static final String PREDICATE = LegacySilentRenames264.BLOCK_PREDICATE;
    private static final String DESC = "([Lnet/minecraft/world/level/material/Fluid;)L" + PREDICATE + ";";
    private static final String PIECES_PKG = "net/minecraft/world/level/levelgen/structure/pieces/";
    private static final String BUILDER = PIECES_PKG + "StructurePiecesBuilder";
    private static final String CONTAINER = "L" + LegacySilentRenames264.PIECES + ";";
    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("Water alone is its source states, the empty fluid every state, and a mod fluid named with its flowing form every state")
    void predicatesMatchWhat263Matched(@TempDir Path dir) throws Throwable {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), host264());
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oldMod());
        BridgeHarness.Run run = new BridgeHarness.Run(host,
                BridgeHarness.transform("26.4", LegacySilentRenames264::register, BridgeHarness.only(old, "mod/"), host));

        assertEquals("[water] source", run.call("mod/Placements", "waterSource").toString(), "Biomes O' Plenty's disks");
        assertEquals("[empty] any", run.call("mod/Placements", "emptyFluid").toString());
        assertEquals("[oil] any", run.call("mod/Placements", "oilBothForms").toString());
        assertEquals("anyOf[[oil] any, [water] source]", run.call("mod/Placements", "waterAndFlowingOil").toString());
    }

    @Test
    @DisplayName("A 26.3 mod's call reaches the helper on Fabric and NeoForge 26.4, and stays the host's on 26.3")
    void throughTheShimChain() {
        for (String loader : List.of("fabric", "neoforge")) {
            MethodInsnNode call = onlyCall(chain(loader, "26.3", "26.4").transformClass(caller(), "mod/Calls"));
            assertEquals(LegacySilentRenames264.FLUID_PREDICATES + ".matchesFluids" + DESC, call.owner + "." + call.name + call.desc, loader);
            assertFalse(call.itf, "the helper is a class, not the interface the old call named");
            RetromodTransformer.getInstance().clearRedirectsForTesting();
        }
        MethodInsnNode kept = onlyCall(chain("fabric", "26.1", "26.3").transformClass(caller(), "mod/Calls"));
        assertEquals(PREDICATE, kept.owner);
        assertTrue(kept.itf);
    }

    @Test
    @DisplayName("A builder with no pieces reads as 26.3's empty container on 26.4, whose build answers null and whose container refuses no pieces")
    void noPiecesReadsAsEmpty(@TempDir Path dir) throws Throwable {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), piecesHost264());
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oldPiecesMod());
        Map<String, byte[]> mod = BridgeHarness.transform("26.4", LegacySilentRenames264::register, BridgeHarness.only(old, "mod/"), host);
        BridgeHarness.Run run = new BridgeHarness.Run(host, mod);

        assertEquals("0 inside=false saved=list of 0", run.call("mod/Layouts", "noPieces"), "Moog's layoutFits and Better Nether's city check read pieces()");
        assertEquals("1 inside=true saved=list of 1", run.call("mod/Layouts", "onePiece"));
        assertThrows(IllegalStateException.class, () -> run.call("mod/Layouts", "boxOfNoPieces"), "26.3 refused an empty container's box the same way");
        assertTrue(BridgeHarness.calls(mod.get("mod/Layouts"), "noPieces").contains(BUILDER + ".build()" + CONTAINER),
                "the old build keeps 26.4's nullable build, since 26.4 cannot make an empty container");
    }

    @Test
    @DisplayName("A 26.3 mod's piece reads take the null-safe forms on Fabric and NeoForge 26.4, and stay the host's on 26.3")
    void pieceReadsThroughTheShimChain() {
        String helper = LegacySilentRenames264.PIECES_READS;
        for (String loader : List.of("fabric", "neoforge")) {
            byte[] out = chain(loader, "26.3", "26.4").transformClass(pieceCaller(), "mod/PieceCalls");
            List<String> calls = BridgeHarness.calls(out, "pieces");
            assertTrue(calls.contains(BUILDER + ".build()" + CONTAINER), loader + " keeps the host's build");
            assertTrue(calls.contains(helper + ".pieces(" + CONTAINER + ")Ljava/util/List;"), loader + " reads pieces null-safely");
            assertTrue(BridgeHarness.calls(out, "empty").contains(LegacyWorldCommands264.HELPER + ".piecesEmpty(" + CONTAINER + ")Z"),
                    loader + " answers isEmpty for 26.4's null container");
            RetromodTransformer.getInstance().clearRedirectsForTesting();
        }
        byte[] kept = chain("fabric", "26.1", "26.3").transformClass(pieceCaller(), "mod/PieceCalls");
        assertTrue(BridgeHarness.calls(kept, "pieces").contains(LegacySilentRenames264.PIECES + ".pieces()Ljava/util/List;"));
    }

    private static RetromodTransformer chain(String loader, String source, String host) {
        RetromodVersion.TARGET_MC_VERSION = host;
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.clearRedirectsForTesting();
        ShimRegistry registry = new ShimRegistry();
        ServiceLoader.load(VersionShim.class).forEach(registry::register);
        for (VersionShim shim : registry.findShimChain(loader, source, host)) shim.registerRedirects(t);
        t.setModSourceVersion(source);
        return t;
    }

    // BlockPredicate.matchesFluids(fluids) as javac compiles it: a static interface call.
    private static byte[] caller() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "mod/Calls", null, "java/lang/Object", null);
        MethodVisitor m = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "water", "([Lnet/minecraft/world/level/material/Fluid;)L" + PREDICATE + ";", null, null);
        m.visitCode();
        m.visitVarInsn(Opcodes.ALOAD, 0);
        m.visitMethodInsn(Opcodes.INVOKESTATIC, PREDICATE, "matchesFluids", DESC, true);
        m.visitInsn(Opcodes.ARETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    // builder.build().pieces() and builder.build().isEmpty(), as a 26.3 mod compiles them.
    private static byte[] pieceCaller() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "mod/PieceCalls", null, "java/lang/Object", null);
        String[][] reads = {{"pieces", "()Ljava/util/List;", "Ljava/util/List;"}, {"empty", "()Z", "Z"}};
        for (String[] read : reads) {
            MethodVisitor m = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, read[0], "(L" + BUILDER + ";)" + read[2], null, null);
            m.visitCode();
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, BUILDER, "build", "()" + CONTAINER, false);
            m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, LegacySilentRenames264.PIECES, read[0].equals("empty") ? "isEmpty" : read[0], read[1], false);
            m.visitInsn(read[2].equals("Z") ? Opcodes.IRETURN : Opcodes.ARETURN);
            m.visitMaxs(0, 0);
            m.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static MethodInsnNode onlyCall(byte[] bytes) {
        for (AbstractInsnNode insn : BridgeHarness.method(bytes, "water").instructions.toArray()) {
            if (insn instanceof MethodInsnNode call) return call;
        }
        throw new AssertionError("no call");
    }

    // 26.3's fluids and predicates as a mod compiles against them, with a mod fluid in its two old forms.
    private static Map<String, String> oldMod() {
        Map<String, String> sources = new HashMap<>();
        sources.put("net/minecraft/world/level/material/Fluid.java", """
                package net.minecraft.world.level.material;
                public class Fluid { public final String name; public Fluid(String name) { this.name = name; } public String toString() { return name; } }
                """);
        sources.put("net/minecraft/world/level/material/FlowingFluid.java", """
                package net.minecraft.world.level.material;
                public abstract class FlowingFluid extends Fluid { public FlowingFluid(String name) { super(name); } public abstract Fluid getSource(); }
                """);
        sources.put("net/minecraft/world/level/material/Fluids.java", """
                package net.minecraft.world.level.material;
                public class Fluids { public static Fluid EMPTY; public static FlowingFluid WATER; }
                """);
        sources.put("net/minecraft/world/level/levelgen/blockpredicates/BlockPredicate.java", """
                package net.minecraft.world.level.levelgen.blockpredicates;
                public interface BlockPredicate {
                    static BlockPredicate matchesFluids(net.minecraft.world.level.material.Fluid... fluids) { return null; }
                }
                """);
        sources.put("mod/OilFluid.java", """
                package mod;
                public class OilFluid extends net.minecraft.world.level.material.FlowingFluid {
                    public static final OilFluid SOURCE = new OilFluid("oil"), FLOWING = new OilFluid("flowing_oil");
                    OilFluid(String name) { super(name); }
                    public net.minecraft.world.level.material.Fluid getSource() { return SOURCE; }
                }
                """);
        sources.put("mod/Placements.java", """
                package mod;
                import net.minecraft.world.level.levelgen.blockpredicates.BlockPredicate;
                import net.minecraft.world.level.material.Fluids;
                public class Placements {
                    public static Object waterSource() { return BlockPredicate.matchesFluids(Fluids.WATER); }
                    public static Object emptyFluid() { return BlockPredicate.matchesFluids(Fluids.EMPTY); }
                    public static Object oilBothForms() { return BlockPredicate.matchesFluids(OilFluid.SOURCE, OilFluid.FLOWING); }
                    public static Object waterAndFlowingOil() { return BlockPredicate.matchesFluids(Fluids.WATER, OilFluid.FLOWING); }
                }
                """);
        return sources;
    }

    // 26.4's predicates, describing what each one matches, and the fluid types the helpers name.
    private static Map<String, String> host264() {
        Map<String, String> sources = new HashMap<>();
        sources.put("net/minecraft/core/Vec3i.java", "package net.minecraft.core; public class Vec3i { public static final Vec3i ZERO = new Vec3i(); }");
        sources.put("net/minecraft/core/Directional.java", "package net.minecraft.core; public interface Directional { Vec3i getStep(); }");
        sources.put("net/minecraft/tags/TagKey.java", "package net.minecraft.tags; public class TagKey<T> {}");
        sources.put("net/minecraft/core/Holder.java", """
                package net.minecraft.core;
                public interface Holder<T> {
                    boolean is(net.minecraft.tags.TagKey<T> tag);
                    class Reference<T> implements Holder<T> { public boolean is(net.minecraft.tags.TagKey<T> tag) { return false; } }
                }
                """);
        sources.put("net/minecraft/world/level/material/FluidState.java", "package net.minecraft.world.level.material; public class FluidState {}");
        sources.put("net/minecraft/world/level/material/Fluid.java", """
                package net.minecraft.world.level.material;
                public class Fluid {
                    public final String name;
                    public Fluid(String name) { this.name = name; }
                    public String toString() { return name; }
                    public FluidState defaultFluidState() { return new FluidState(); }
                    public net.minecraft.core.Holder.Reference<Fluid> builtInRegistryHolder() { return new net.minecraft.core.Holder.Reference<>(); }
                }
                """);
        sources.put("net/minecraft/world/level/material/FlowingFluid.java", """
                package net.minecraft.world.level.material;
                public class FlowingFluid extends Fluid { public FlowingFluid(String name) { super(name); } public FluidState getSource() { return new FluidState(); } }
                """);
        sources.put("net/minecraft/world/level/material/Fluids.java", """
                package net.minecraft.world.level.material;
                public class Fluids { public static Fluid EMPTY = new Fluid("empty"); public static FlowingFluid WATER = new FlowingFluid("water"); }
                """);
        sources.put("net/minecraft/advancements/predicates/StatePropertiesPredicate.java", """
                package net.minecraft.advancements.predicates;
                public class StatePropertiesPredicate { public final String name; public StatePropertiesPredicate(String name) { this.name = name; } }
                """);
        sources.put("net/minecraft/world/level/levelgen/blockpredicates/BlockPredicate.java", """
                package net.minecraft.world.level.levelgen.blockpredicates;
                import net.minecraft.advancements.predicates.StatePropertiesPredicate;
                public interface BlockPredicate {
                    StatePropertiesPredicate FLUID_SOURCE_BLOCK = new StatePropertiesPredicate("source");
                    StatePropertiesPredicate ANY_FLUID_STATE = new StatePropertiesPredicate("any");
                    static BlockPredicate matchesFluids(net.minecraft.core.Vec3i offset, java.util.List<net.minecraft.world.level.material.Fluid> fluids,
                            StatePropertiesPredicate state) { return new Described(fluids + " " + state.name); }
                    static BlockPredicate matchesFluids(net.minecraft.world.level.material.Fluid... fluids) { return new Described(java.util.Arrays.toString(fluids) + " any"); }
                    static BlockPredicate anyOf(BlockPredicate... predicates) { return new Described("anyOf" + java.util.Arrays.toString(predicates)); }
                    record Described(String text) implements BlockPredicate { public String toString() { return text; } }
                }
                """);
        return sources;
    }

    // The structure types both piece stand-ins share: a piece covers y 0, and a list tag says how many pieces it saved.
    private static Map<String, String> pieceTypes() {
        Map<String, String> sources = new HashMap<>();
        sources.put("net/minecraft/core/BlockPos.java", "package net.minecraft.core; public class BlockPos { public final int y; public BlockPos(int y) { this.y = y; } }");
        sources.put("net/minecraft/nbt/Tag.java", "package net.minecraft.nbt; public interface Tag {}");
        sources.put("net/minecraft/nbt/ListTag.java", """
                package net.minecraft.nbt;
                public class ListTag implements Tag { public int count; public String toString() { return "list of " + count; } }
                """);
        sources.put("net/minecraft/world/level/levelgen/structure/BoundingBox.java",
                "package net.minecraft.world.level.levelgen.structure; public class BoundingBox {}");
        sources.put("net/minecraft/world/level/levelgen/structure/StructurePiece.java",
                "package net.minecraft.world.level.levelgen.structure; public class StructurePiece {}");
        sources.put(PIECES_PKG + "StructurePieceSerializationContext.java",
                "package net.minecraft.world.level.levelgen.structure.pieces; public record StructurePieceSerializationContext() {}");
        return sources;
    }

    // 26.3's always-a-container builder as a mod compiles against it, and the corpus mods' reads of what it builds.
    private static Map<String, String> oldPiecesMod() {
        Map<String, String> sources = pieceTypes();
        sources.put(PIECES_PKG + "PiecesContainer.java", """
                package net.minecraft.world.level.levelgen.structure.pieces;
                import net.minecraft.world.level.levelgen.structure.*;
                public record PiecesContainer(java.util.List<StructurePiece> pieces) {
                    public boolean isInsidePiece(net.minecraft.core.BlockPos pos) { return false; }
                    public net.minecraft.nbt.Tag save(StructurePieceSerializationContext context) { return null; }
                    public BoundingBox calculateBoundingBox() { return null; }
                }
                """);
        sources.put(PIECES_PKG + "StructurePiecesBuilder.java", """
                package net.minecraft.world.level.levelgen.structure.pieces;
                public class StructurePiecesBuilder {
                    public void addPiece(net.minecraft.world.level.levelgen.structure.StructurePiece piece) {}
                    public PiecesContainer build() { return null; }
                }
                """);
        sources.put("mod/Layouts.java", """
                package mod;
                import net.minecraft.core.BlockPos;
                import net.minecraft.world.level.levelgen.structure.StructurePiece;
                import net.minecraft.world.level.levelgen.structure.pieces.*;
                public class Layouts {
                    static String read(PiecesContainer container) {
                        return container.pieces().size() + " inside=" + container.isInsidePiece(new BlockPos(0))
                                + " saved=" + container.save(new StructurePieceSerializationContext());
                    }
                    public static String noPieces() { return read(new StructurePiecesBuilder().build()); }
                    public static String onePiece() {
                        StructurePiecesBuilder builder = new StructurePiecesBuilder();
                        builder.addPiece(new StructurePiece());
                        return read(builder.build());
                    }
                    public static Object boxOfNoPieces() { return new StructurePiecesBuilder().build().calculateBoundingBox(); }
                }
                """);
        return sources;
    }

    // 26.4's builder answers null for no pieces, and its container refuses an empty list.
    private static Map<String, String> piecesHost264() {
        Map<String, String> sources = pieceTypes();
        sources.put(PIECES_PKG + "PiecesContainer.java", """
                package net.minecraft.world.level.levelgen.structure.pieces;
                import net.minecraft.world.level.levelgen.structure.*;
                public record PiecesContainer(java.util.List<StructurePiece> pieces) {
                    public PiecesContainer {
                        if (pieces.isEmpty()) throw new IllegalArgumentException("26.4 refuses a container with no pieces");
                        pieces = java.util.List.copyOf(pieces);
                    }
                    public boolean isInsidePiece(net.minecraft.core.BlockPos pos) { return pos.y == 0; }
                    public net.minecraft.nbt.Tag save(StructurePieceSerializationContext context) {
                        net.minecraft.nbt.ListTag tag = new net.minecraft.nbt.ListTag();
                        tag.count = pieces.size();
                        return tag;
                    }
                    public BoundingBox calculateBoundingBox() { return new BoundingBox(); }
                }
                """);
        sources.put(PIECES_PKG + "StructurePiecesBuilder.java", """
                package net.minecraft.world.level.levelgen.structure.pieces;
                public class StructurePiecesBuilder {
                    private final java.util.List<net.minecraft.world.level.levelgen.structure.StructurePiece> pieces = new java.util.ArrayList<>();
                    public void addPiece(net.minecraft.world.level.levelgen.structure.StructurePiece piece) { pieces.add(piece); }
                    public PiecesContainer build() { return pieces.isEmpty() ? null : buildOrThrow(); }
                    public PiecesContainer buildOrThrow() { return new PiecesContainer(pieces); }
                }
                """);
        return sources;
    }
}
