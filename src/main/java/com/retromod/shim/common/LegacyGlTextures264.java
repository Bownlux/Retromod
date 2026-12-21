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
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import java.nio.charset.StandardCharsets;

/** Rebuilds 26.3's GlTexture for mods that wrap their own GL texture ids, which 26.4 made private to its GL backend. */
final class LegacyGlTextures264 {

    /** Post-process flag: casts to the old GlTexture go through the rebuilt one. */
    static final String FLAG = "legacy-gl-textures-264";

    static final String GL = "com/mojang/renderpearl/backend/opengl/";
    static final String TEXTURE = RebuiltApiClasses.ROOT + "minecraft/client/renderer/texture/LegacyGlTexture";
    static final String TEXTURES = RebuiltApiClasses.ROOT + "minecraft/client/renderer/texture/LegacyGlTextures";
    private static final String DEVICE = "com/mojang/renderpearl/api/device/GpuDevice";
    private static final String L_TEXTURE = "Lcom/mojang/renderpearl/api/textures/GpuTexture;";
    private static final String L_VIEW = "Lcom/mojang/renderpearl/api/textures/GpuTextureView;";

    private LegacyGlTextures264() {}

    /** Registers outside the host-code window, since the rebuilt helper calls the device's own createTextureView. */
    static void register(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, TEXTURES);
        // A mod's subclass extends the rebuilt texture, and its other references to the class follow it.
        t.registerClassRedirect(GL + "GlTexture", TEXTURE);
        // The game's own textures are GL textures too, so instanceof and casts ask the helper.
        t.registerInstanceofHelper(TEXTURE, TEXTURES, "isGlTexture");
        t.enablePostProcess(FLAG);
        // 26.4's cache takes the device's state manager; the device's own cache is the one its textures use.
        t.registerConstructorRedirect(GL + "FrameBufferCache", "()V", TEXTURES, "frameBufferCache",
                "()L" + GL + "FrameBufferCache;");
        // A view of an old texture is made over the backend's own texture for the same id.
        t.registerMethodRedirect(DEVICE, "createTextureView", "(" + L_TEXTURE + ")" + L_VIEW, TEXTURES, "createTextureView",
                "(L" + DEVICE + ";" + L_TEXTURE + ")" + L_VIEW, true);
        t.registerMethodRedirect(DEVICE, "createTextureView", "(" + L_TEXTURE + "II)" + L_VIEW, TEXTURES, "createTextureView",
                "(L" + DEVICE + ";" + L_TEXTURE + "II)" + L_VIEW, true);
        // 26.4's GL view still returns its private GlTexture, so the renamed call would link nowhere; a helper answers both spellings.
        for (String texture : new String[] {GL + "GlTexture", TEXTURE}) {
            t.registerMethodRedirect(GL + "GlTextureView", "texture", "()L" + texture + ";", TEXTURES, "viewTexture",
                    "(" + L_VIEW + ")L" + TEXTURE + ";", true);
        }
    }

    /** Post-remap pass: a cast to, or check for, the old GlTexture also accepts the game's textures; the original array when none is. */
    static byte[] applyCasts(byte[] classBytes) {
        if (classBytes == null || !new String(classBytes, StandardCharsets.ISO_8859_1).contains(TEXTURE)) return classBytes;
        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, 0);
        // The rebuilt classes cast among themselves and need no help; a test mod under com/retromod is still a mod.
        if (SyntheticEmbedder.isRetromodClass(node.name)) return classBytes;
        int changes = 0;
        for (MethodNode method : node.methods) {
            if (method.instructions == null) continue;
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (insn.getOpcode() == Opcodes.CHECKCAST && ((TypeInsnNode) insn).desc.equals(TEXTURE)) {
                    method.instructions.set(insn, new MethodInsnNode(Opcodes.INVOKESTATIC, TEXTURES, "asGlTexture",
                            "(Ljava/lang/Object;)L" + TEXTURE + ";", false));
                    changes++;
                } else if (insn.getOpcode() == Opcodes.INSTANCEOF && ((TypeInsnNode) insn).desc.equals(TEXTURE)) {
                    // The instanceof pass keeps the exact check where the method also casts, as a pattern binding does;
                    // that cast now accepts whatever the helper does, so the check asks the helper too.
                    method.instructions.set(insn, new MethodInsnNode(Opcodes.INVOKESTATIC, TEXTURES, "isGlTexture",
                            "(Ljava/lang/Object;)Z", false));
                    changes++;
                }
            }
        }
        if (changes == 0) return classBytes;
        // A cast or check and the call that replaces it leave the same type on the stack, so the frames stay right.
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }
}
