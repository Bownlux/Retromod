/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodVersion;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/** Gives old particle providers and their callers the {@code createParticle} with a {@code RandomSource} that 1.21.9 added. */
public final class LegacyParticleProviderAdapter {

    /** The provider and the types its method names, in Mojang or Fabric intermediary names. */
    record Names(String provider, String method, String options, String level, String particle, String random) {

        static final Names MOJANG = new Names("net/minecraft/client/particle/ParticleProvider", "createParticle",
                "net/minecraft/core/particles/ParticleOptions", "net/minecraft/client/multiplayer/ClientLevel",
                "net/minecraft/client/particle/Particle", "net/minecraft/util/RandomSource");
        static final Names INTERMEDIARY = new Names("net/minecraft/class_707", "method_3090", "net/minecraft/class_2394",
                "net/minecraft/class_638", "net/minecraft/class_703", "net/minecraft/class_5819");

        String tail() {
            return "L" + level + ";DDDDDD";
        }

        String newDesc() {
            return "(L" + options + ";" + tail() + "L" + random + ";)L" + particle + ";";
        }
    }

    static final String NEW_DESC = Names.MOJANG.newDesc();

    private LegacyParticleProviderAdapter() {}

    /** The 26.x repair; returns the original array when the class is not an old provider. */
    public static byte[] apply(byte[] classBytes) {
        return apply(classBytes, (LegacyParticleRenderTypeAdapter.Host) null);
    }

    /** Repairs in the host's own names for a 1.21.9 to 1.21.11 particle rework host, and for every 26.x host. */
    public static byte[] apply(byte[] classBytes, LegacyParticleRenderTypeAdapter.Host host) {
        Names names = null;
        if (host == LegacyParticleRenderTypeAdapter.Host.INTERMEDIARY_1_21_9) {
            names = Names.INTERMEDIARY;
        } else if (host == LegacyParticleRenderTypeAdapter.Host.MOJANG_1_21_9 || host == LegacyParticleRenderTypeAdapter.Host.MOJANG_26_1
                || RetromodVersion.isUnobfuscatedTarget(RetromodVersion.TARGET_MC_VERSION)) {
            names = Names.MOJANG;
        }
        if (names == null) return classBytes;
        // The random source goes to the calls first: a new form added below calls the provider's own old one.
        return addRandomSourceForm(passRandomSource(classBytes, names), names);
    }

    /** Passes a random source to an old call of a vanilla provider, which has only the new form now. */
    static byte[] passRandomSource(byte[] classBytes, Names names) {
        // A typed call on a vanilla provider keeps its own name on an intermediary host, so the client level marks those.
        if (classBytes == null || !LegacyWidgetInputAdapter.mentions(classBytes, names.method())
                && !(names == Names.INTERMEDIARY && LegacyWidgetInputAdapter.mentions(classBytes, names.level()))) {
            return classBytes;
        }
        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, 0);
        boolean changed = false;
        for (MethodNode method : node.methods) {
            if (method.instructions == null) continue;
            for (AbstractInsnNode insn : method.instructions) {
                if (!(insn instanceof MethodInsnNode call) || !isOldVanillaCall(call, names)) continue;
                // Every argument is on the stack already, so the random source goes on top as the new last one.
                method.instructions.insertBefore(call, new MethodInsnNode(Opcodes.INVOKESTATIC,
                        LegacyParticleRenderTypeAdapter.POLY, "randomSource", "()Ljava/lang/Object;", false));
                method.instructions.insertBefore(call, new TypeInsnNode(Opcodes.CHECKCAST, names.random()));
                call.desc = withRandomSource(call.desc, names);
                changed = true;
            }
        }
        if (!changed) return classBytes;
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    /** An old-form call whose owner is a Minecraft class: the provider interface or a vanilla provider, as a super call names. */
    private static boolean isOldVanillaCall(MethodInsnNode call, Names names) {
        if (!call.owner.startsWith("net/minecraft/") || !call.desc.endsWith(names.tail() + ")L" + names.particle() + ";")) {
            return false;
        }
        // The first argument is the options, typed by the provider: ParticleOptions or a type such as SimpleParticleType.
        Type[] arguments = Type.getArgumentTypes(call.desc);
        if (arguments.length != 8 || arguments[0].getSort() != Type.OBJECT) return false;
        if (call.name.equals(names.method())) return true;
        // On an intermediary host each vanilla provider's typed form has its own id, such as SplashParticle.Provider's
        // method_3102, so only the host shows that the call is one: it declares that id with the random source added.
        return names == Names.INTERMEDIARY && hostDeclares(call.owner, call.name, withRandomSource(call.desc, names));
    }

    /** Whether any call in the class still has the old provider shape on a Minecraft owner. */
    private static boolean hasOldVanillaCall(ClassNode node, Names names) {
        String oldTail = names.tail() + ")L" + names.particle() + ";";
        for (MethodNode method : node.methods) {
            if (method.instructions == null) continue;
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call && call.owner.startsWith("net/minecraft/") && call.desc.endsWith(oldTail)
                        && Type.getArgumentTypes(call.desc).length == 8) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String withRandomSource(String desc, Names names) {
        return desc.replace(")L" + names.particle() + ";", "L" + names.random() + ";)L" + names.particle() + ";");
    }

    /** Whether the host's class, or a vanilla class it extends, declares the method; false when the host cannot be read. */
    private static boolean hostDeclares(String owner, String name, String desc) {
        String current = owner;
        for (int depth = 0; current != null && current.startsWith("net/minecraft/") && depth < 4; depth++) {
            ClassNode host = com.retromod.core.ClassResourceInspector.read(current);
            if (host == null) return false;
            if (host.methods.stream().anyMatch(m -> m.name.equals(name) && m.desc.equals(desc))) return true;
            current = host.superName;
        }
        return false;
    }

    static byte[] addRandomSourceForm(byte[] classBytes, Names names) {
        if (classBytes == null) return classBytes;
        ClassReader reader = new ClassReader(classBytes);
        boolean itf = (reader.getAccess() & Opcodes.ACC_INTERFACE) != 0;
        // Only a class that declares the method, or an interface that extends the provider, can be an old provider;
        // most classes stop at this byte check. The provider may come through the mod's own interface, as Polytone's does,
        // or through a vanilla provider the class extends, as Supplementaries' tinted splash does.
        boolean extendsVanilla = !itf && reader.getSuperName() != null && reader.getSuperName().startsWith("net/minecraft/");
        if (!LegacyWidgetInputAdapter.mentions(classBytes, itf ? names.provider() : names.method())) return classBytes;
        boolean viaInterface = java.util.Arrays.stream(reader.getInterfaces())
                .anyMatch(iface -> LegacyParticleRenderTypeAdapter.extendsInterface(iface, names.provider(), 0));
        if (!extendsVanilla && !viaInterface) return classBytes;
        ClassNode node = new ClassNode();
        reader.accept(node, 0);
        // The bridge would make the engine run the old method, so a super call it still makes in the old shape, which
        // the host could not prove repairable, keeps the vanilla provider's own method in charge instead.
        if (!viaInterface && names == Names.INTERMEDIARY && hasOldVanillaCall(node, names)) return classBytes;
        if (itf && (node.version & 0xFFFF) < Opcodes.V1_8) return classBytes;
        String newDesc = names.newDesc();
        if (node.methods.stream().anyMatch(m -> m.name.equals(names.method()) && m.desc.equals(newDesc))) return classBytes;
        // Prefer the erased bridge javac wrote for the old interface; otherwise the typed method.
        String options = "L" + names.options() + ";";
        String oldTail = names.tail() + ")L" + names.particle() + ";";
        MethodNode old = node.methods.stream().filter(m -> m.name.equals(names.method())
                && m.desc.endsWith(oldTail) && (m.access & Opcodes.ACC_STATIC) == 0)
                .min(java.util.Comparator.comparing(m -> m.desc.startsWith("(" + options) ? 0 : 1)).orElse(null);
        // An interface that names neither form gets the old one back, which Polytone calls through it; its classes implement it.
        if (old == null && itf) {
            old = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, names.method(), "(" + options + oldTail, null, null);
            node.methods.add(old);
        }
        if (old == null) return classBytes;
        // An interface holds the old method as a default or as the abstract one its classes implement; it gets a default bridge.

        // The new method passes everything but the random source on; the provider keeps its own randomness, as it did.
        MethodNode bridge = new MethodNode(Opcodes.ACC_PUBLIC, names.method(), newDesc, null, null);
        bridge.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        bridge.instructions.add(new VarInsnNode(Opcodes.ALOAD, 1));
        Type first = Type.getArgumentTypes(old.desc)[0];
        if (!first.getDescriptor().equals(options)) bridge.instructions.add(new TypeInsnNode(Opcodes.CHECKCAST, first.getInternalName()));
        bridge.instructions.add(new VarInsnNode(Opcodes.ALOAD, 2));
        int slot = 3;
        for (int i = 0; i < 6; i++, slot += 2) bridge.instructions.add(new VarInsnNode(Opcodes.DLOAD, slot));
        bridge.instructions.add(new MethodInsnNode(itf ? Opcodes.INVOKEINTERFACE : Opcodes.INVOKEVIRTUAL, node.name, old.name,
                old.desc, itf));
        bridge.instructions.add(new InsnNode(Opcodes.ARETURN));
        node.methods.add(bridge);
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }
}
