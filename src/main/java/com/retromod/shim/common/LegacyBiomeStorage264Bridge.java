/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.SyntheticEmbedder;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.Frame;
import org.objectweb.asm.tree.analysis.SourceInterpreter;
import org.objectweb.asm.tree.analysis.SourceValue;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/** Keeps old quart reads and writes of section biomes, and old biome codecs, working on 26.4's per-block biome storage. */
public final class LegacyBiomeStorage264Bridge {

    /** Post-process flag the 26.4 shim turns on. */
    public static final String FLAG = "legacy-biome-storage-264";

    static final String HELPER = RebuiltApiClasses.ROOT + "minecraft/world/level/chunk/LegacyBiomeStorage264";
    static final String CHUNK = "net/minecraft/world/level/chunk/";
    static final String CONTAINER = CHUNK + "PalettedContainer";
    static final String READ_ONLY = CHUNK + "PalettedContainerRO";
    static final String FACTORY = CHUNK + "PalettedContainerFactory";
    static final String STRATEGY = CHUNK + "Strategy";
    static final String SECTION = CHUNK + "LevelChunkSection";
    private static final String CODEC = "Lcom/mojang/serialization/Codec;";
    private static final String L_CONTAINER = "L" + CONTAINER + ";";
    private static final String L_READ_ONLY = "L" + READ_ONLY + ";";
    private static final String L_STRATEGY = "L" + STRATEGY + ";";

    // The quart-addressed container calls an old mod makes, and the helper each one becomes, which takes the container first.
    static final Map<String, String> CONTAINER_CALLS = Map.of(
            "get(III)Ljava/lang/Object;", "get",
            "set(IIILjava/lang/Object;)V", "set",
            "getAndSet(IIILjava/lang/Object;)Ljava/lang/Object;", "getAndSet",
            "getAndSetUnchecked(IIILjava/lang/Object;)Ljava/lang/Object;", "getAndSetUnchecked");
    static final String READ_ONLY_GET = "get(III)Ljava/lang/Object;";

    private LegacyBiomeStorage264Bridge() {}

    /** Registers the codec repairs and turns on the call rewrite, outside the host-code window since the helper calls the host's codecs. */
    public static void register(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, HELPER);
        // A codec an old mod builds for biomes also reads the 4x4x4 containers it saved on 26.3.
        t.registerMethodRedirect(FACTORY, "biomeContainerCodec", "()" + CODEC, HELPER, "biomeContainerCodec",
                "(L" + FACTORY + ";)" + CODEC, true);
        String codecArgs = "(" + CODEC + L_STRATEGY + "Ljava/lang/Object;)" + CODEC;
        t.registerMethodRedirect(CONTAINER, "codecRW", codecArgs, HELPER, "codecRW", codecArgs);
        t.registerMethodRedirect(CONTAINER, "codecRO", codecArgs, HELPER, "codecRO", codecArgs);
        t.enablePostProcess(FLAG);
    }

    /** Post-remap pass over a mod class; the original array when nothing changes. */
    public static byte[] apply(byte[] classBytes) {
        if (classBytes == null || !mentionsBiomeSource(classBytes)) return classBytes;
        try {
            ClassNode node = new ClassNode();
            new ClassReader(classBytes).accept(node, 0);
            // Retromod's own rebuilt classes take the per-block form already; its test mods live under com/retromod too, as mods.
            if (SyntheticEmbedder.isRetromodClass(node.name)) return classBytes;
            int changes = 0;
            for (MethodNode method : node.methods) changes += rewriteMethod(node.name, method);
            if (changes == 0) return classBytes;
            // Each helper takes the same values the call took, so the existing frames stay right.
            ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            node.accept(writer);
            return writer.toByteArray();
        } catch (RuntimeException e) {
            // A class this pass cannot read keeps its own bytes, as before the pass existed.
            return classBytes;
        }
    }

    // Cheap test before parsing: a class that never names a biome container source has nothing to rewrite.
    private static boolean mentionsBiomeSource(byte[] classBytes) {
        String text = new String(classBytes, StandardCharsets.ISO_8859_1);
        return text.contains(CONTAINER) && (text.contains("getBiomes") || text.contains("createForBiomes") || text.contains("biomeStrategy"));
    }

    private static int rewriteMethod(String owner, MethodNode method) {
        List<MethodInsnNode> calls = containerCalls(method);
        if (calls.isEmpty()) return 0;
        Frame<SourceValue>[] frames;
        try {
            frames = new Analyzer<>(new SourceInterpreter()).analyze(owner, method);
        } catch (AnalyzerException e) {
            return 0;
        }
        Provenance provenance = new Provenance(method, frames);
        int changes = 0;
        for (MethodInsnNode call : calls) {
            Frame<SourceValue> frame = frames[method.instructions.indexOf(call)];
            if (frame == null) continue;
            int args = Type.getArgumentTypes(call.desc).length;
            // Only a container this method provably got from a section's biomes or a biome strategy is quart-addressed.
            if (!provenance.isBiomes(frame.getStack(frame.getStackSize() - 1 - args))) continue;
            toHelper(call);
            changes++;
        }
        return changes;
    }

    private static List<MethodInsnNode> containerCalls(MethodNode method) {
        List<MethodInsnNode> out = new ArrayList<>();
        if (method.instructions == null) return out;
        for (AbstractInsnNode insn : method.instructions) {
            if (!(insn instanceof MethodInsnNode call)) continue;
            String key = call.name + call.desc;
            boolean container = call.getOpcode() == Opcodes.INVOKEVIRTUAL && call.owner.equals(CONTAINER) && CONTAINER_CALLS.containsKey(key);
            boolean readOnly = call.getOpcode() == Opcodes.INVOKEINTERFACE && call.owner.equals(READ_ONLY) && key.equals(READ_ONLY_GET);
            if (container || readOnly) out.add(call);
        }
        return out;
    }

    private static void toHelper(MethodInsnNode call) {
        boolean readOnly = call.owner.equals(READ_ONLY);
        String receiver = readOnly ? L_READ_ONLY : L_CONTAINER;
        call.name = readOnly ? "getReadOnly" : CONTAINER_CALLS.get(call.name + call.desc);
        call.desc = "(" + receiver + call.desc.substring(1);
        call.setOpcode(Opcodes.INVOKESTATIC);
        call.owner = HELPER;
        call.itf = false;
    }

    /** Where a value on a method's stack came from, followed through locals, casts, dups and container copies. */
    static final class Provenance {
        private final MethodNode method;
        private final Frame<SourceValue>[] frames;

        Provenance(MethodNode method, Frame<SourceValue>[] frames) {
            this.method = method;
            this.frames = frames;
        }

        boolean isBiomes(SourceValue value) {
            return traces(value, this::biomeContainerSource, new HashSet<>());
        }

        // A value counts only when every instruction that can produce it leads to a source.
        private boolean traces(SourceValue value, Predicate<AbstractInsnNode> source, Set<AbstractInsnNode> seen) {
            if (value == null || value.insns.isEmpty()) return false;
            for (AbstractInsnNode producer : value.insns) {
                if (!producerTraces(producer, source, seen)) return false;
            }
            return true;
        }

        private boolean producerTraces(AbstractInsnNode producer, Predicate<AbstractInsnNode> source, Set<AbstractInsnNode> seen) {
            // A producer met again on a loop path is decided by the other paths into it.
            if (!seen.add(producer)) return true;
            if (source.test(producer)) return true;
            int op = producer.getOpcode();
            if (op == Opcodes.CHECKCAST || op == Opcodes.DUP) return traces(top(producer, 0), source, seen);
            if (op == Opcodes.ALOAD) return loadTraces((VarInsnNode) producer, source, seen);
            if (producer instanceof MethodInsnNode call && isContainerCopy(call)) return traces(top(producer, 0), source, seen);
            return false;
        }

        // A local holds whatever its stores held; a parameter has no store and is unknown.
        private boolean loadTraces(VarInsnNode load, Predicate<AbstractInsnNode> source, Set<AbstractInsnNode> seen) {
            Frame<SourceValue> frame = frameAt(load);
            if (frame == null) return false;
            SourceValue local = frame.getLocal(load.var);
            if (local.insns.isEmpty()) return false;
            for (AbstractInsnNode store : local.insns) {
                if (store.getOpcode() != Opcodes.ASTORE) return false;
                if (!seen.add(store)) continue;
                if (!traces(top(store, 0), source, seen)) return false;
            }
            return true;
        }

        private boolean biomeContainerSource(AbstractInsnNode insn) {
            if (insn instanceof MethodInsnNode call) {
                // 26.4's section holds per-block biomes, and createForBiomes makes the same form.
                return call.owner.equals(SECTION) && call.name.equals("getBiomes") && call.desc.equals("()" + L_READ_ONLY)
                        || call.owner.equals(FACTORY) && call.name.equals("createForBiomes") && call.desc.equals("()" + L_CONTAINER);
            }
            return insn.getOpcode() == Opcodes.NEW && ((TypeInsnNode) insn).desc.equals(CONTAINER) && builtWithBiomeStrategy(insn);
        }

        // A new container counts when the constructor that finishes it takes a per-block biome strategy.
        private boolean builtWithBiomeStrategy(AbstractInsnNode created) {
            boolean found = false;
            for (AbstractInsnNode insn : method.instructions) {
                if (!(insn instanceof MethodInsnNode init) || init.getOpcode() != Opcodes.INVOKESPECIAL
                        || !init.owner.equals(CONTAINER) || !init.name.equals("<init>")) continue;
                int args = Type.getArgumentTypes(init.desc).length;
                if (!traces(top(init, args), candidate -> candidate == created, new HashSet<>())) continue;
                if (!init.desc.equals("(Ljava/lang/Object;" + L_STRATEGY + ")V")) return false;
                if (!traces(top(init, 0), Provenance::biomeStrategySource, new HashSet<>())) return false;
                found = true;
            }
            return found;
        }

        private static boolean biomeStrategySource(AbstractInsnNode insn) {
            return insn instanceof MethodInsnNode call
                    && (call.owner.equals(STRATEGY) && call.name.equals("createForBiomes")
                            && call.desc.equals("(Lnet/minecraft/core/IdMap;)" + L_STRATEGY)
                        || call.owner.equals(FACTORY) && call.name.equals("biomeStrategy") && call.desc.equals("()" + L_STRATEGY));
        }

        private static boolean isContainerCopy(MethodInsnNode call) {
            return (call.owner.equals(CONTAINER) || call.owner.equals(READ_ONLY))
                    && (call.name.equals("copy") || call.name.equals("recreate")) && call.desc.equals("()" + L_CONTAINER);
        }

        // The value {@code depth} entries below the top of the stack just before {@code insn} runs.
        private SourceValue top(AbstractInsnNode insn, int depth) {
            Frame<SourceValue> frame = frameAt(insn);
            if (frame == null || frame.getStackSize() <= depth) return null;
            return frame.getStack(frame.getStackSize() - 1 - depth);
        }

        private Frame<SourceValue> frameAt(AbstractInsnNode insn) {
            return frames[method.instructions.indexOf(insn)];
        }
    }
}
