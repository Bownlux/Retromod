/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodVersion;
import com.retromod.util.SafeClassWriter;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

/** Gives a 1.21.5 to 1.21.11 block model or model part the particleMaterial and materialFlags that 26.1 made abstract. */
public final class LegacyBlockModelPartAdapter {

    static final String HELPER = LegacyBlockModelsBridge.HELPER;
    static final String MODEL = LegacyBlockModelsBridge.MODEL;
    static final String PART = LegacyBlockModelsBridge.PART;
    static final String SPRITE_DESC = "()L" + LegacyBlockModelsBridge.SPRITE + ";";
    static final String MATERIAL_DESC = "()L" + LegacyBlockModelsBridge.BAKED_MATERIAL + ";";
    // From 26.1 a mod writes particleMaterial itself, so only an older mod's model has particleIcon alone.
    static final String FIRST_VERSION_WITH_MATERIALS = "26.1";
    // The two interfaces under every name a jar's own classes may still use: 26.x, 1.21.11 Mojang and intermediary.
    private static final Set<String> MODEL_NAMES = Set.of(MODEL, "net/minecraft/client/renderer/block/model/BlockStateModel",
            "net/minecraft/class_1087");
    private static final Set<String> PART_NAMES = Set.of(PART, "net/minecraft/client/renderer/block/model/BlockModelPart",
            "net/minecraft/class_10889");
    // particleIcon() of a model and of a part, as a jar's own classes declare it before the remap.
    private static final Set<String> OLD_PARTICLE_NAMES = Set.of("particleIcon", "method_68511", "comp_3752");
    private static final int MAX_DEPTH = 16;

    private LegacyBlockModelPartAdapter() {}

    /** The class with the 26.x members added, or the bytes as given when it is not an old model or part. */
    public static byte[] apply(byte[] classBytes, String modSourceVersion) {
        if (classBytes == null) return null;
        if (modSourceVersion != null && RetromodVersion.compareMcVersions(modSourceVersion, FIRST_VERSION_WITH_MATERIALS) >= 0) {
            return classBytes;
        }
        try {
            ClassReader reader = new ClassReader(classBytes);
            ClassNode node = new ClassNode();
            reader.accept(node, 0);
            String type = oldModelType(node);
            if (type == null) return classBytes;
            node.methods.add(particleMaterial(node.name));
            if (!declares(node, "materialFlags", "()I")) node.methods.add(materialFlags(type));
            SafeClassWriter writer = new SafeClassWriter(reader, ClassWriter.COMPUTE_MAXS);
            node.accept(writer);
            return writer.toByteArray();
        } catch (RuntimeException unreadable) {
            return classBytes;
        }
    }

    // MODEL or PART for a mod class that first declares the old particleIcon and has no particleMaterial, else null.
    static String oldModelType(ClassNode node) {
        // A mixin is merged into its target, and a vanilla class keeps the host's own members.
        if (OldRenderShapes.isMixin(node) || (node.access & Opcodes.ACC_INTERFACE) != 0 || node.name.startsWith("net/minecraft/")) {
            return null;
        }
        if (!declares(node, "particleIcon", SPRITE_DESC) || declares(node, "particleMaterial", MATERIAL_DESC)) return null;
        // The members go where particleIcon is first declared, so a subclass inherits them and its own particleIcon answers.
        if (OldRenderShapes.jarAncestorDeclares(node.superName,
                m -> OLD_PARTICLE_NAMES.contains(m.name) && OldRenderShapes.isInstance(m) && m.desc.startsWith("()"))) {
            return null;
        }
        if (implementsThroughJar(node, MODEL_NAMES)) return MODEL;
        if (implementsThroughJar(node, PART_NAMES)) return PART;
        return null;
    }

    private static boolean declares(ClassNode node, String name, String desc) {
        return node.methods.stream().anyMatch(m -> m.name.equals(name) && m.desc.equals(desc) && OldRenderShapes.isInstance(m));
    }

    // Whether the class, or a supertype the jar has, lists one of the names among its interfaces.
    private static boolean implementsThroughJar(ClassNode node, Set<String> names) {
        ArrayDeque<String> work = new ArrayDeque<>(node.interfaces);
        if (node.superName != null) work.add(node.superName);
        Set<String> seen = new HashSet<>();
        while (!work.isEmpty() && seen.size() < MAX_DEPTH * 4) {
            String name = work.poll();
            if (!seen.add(name)) continue;
            if (names.contains(name)) return true;
            ClassNode jar = OldRenderShapes.jarClass(name);
            if (jar == null) continue;
            work.addAll(jar.interfaces);
            if (jar.superName != null) work.add(jar.superName);
        }
        return false;
    }

    // particleMaterial() { return LegacyBlockModels.particleMaterial(this.particleIcon()); }
    private static MethodNode particleMaterial(String owner) {
        MethodNode method = new MethodNode(Opcodes.ACC_PUBLIC, "particleMaterial", MATERIAL_DESC, null, null);
        method.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        method.instructions.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, owner, "particleIcon", SPRITE_DESC, false));
        method.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HELPER, "particleMaterial",
                "(L" + LegacyBlockModelsBridge.SPRITE + ";)L" + LegacyBlockModelsBridge.BAKED_MATERIAL + ";", false));
        method.instructions.add(new InsnNode(Opcodes.ARETURN));
        return method;
    }

    // materialFlags() { return LegacyBlockModels.materialFlags((type) this); }
    private static MethodNode materialFlags(String type) {
        MethodNode method = new MethodNode(Opcodes.ACC_PUBLIC, "materialFlags", "()I", null, null);
        method.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        method.instructions.add(new TypeInsnNode(Opcodes.CHECKCAST, type));
        method.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HELPER, "materialFlags", "(L" + type + ";)I", false));
        method.instructions.add(new InsnNode(Opcodes.IRETURN));
        return method;
    }
}
