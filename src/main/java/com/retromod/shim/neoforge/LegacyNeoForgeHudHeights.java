/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;

import java.util.List;
import java.util.function.Function;

/** Sends NeoForge's {@code Gui.leftHeight} and {@code rightHeight} to the {@code Hud} that holds them since the HUD left {@code Gui}. */
public final class LegacyNeoForgeHudHeights {

    static final String HELPER = "com/retromod/generated/LegacyNeoForgeHudHeights";
    static final String GUI = "net/minecraft/client/gui/Gui";
    static final String HUD = "net/minecraft/client/gui/Hud";
    static final List<String> HEIGHTS = List.of("leftHeight", "rightHeight");

    private LegacyNeoForgeHudHeights() {}

    /** The NeoForge 26.2 shim calls this. */
    public static void register(RetromodTransformer t) {
        register(t, ClassResourceInspector::read);
    }

    static void register(RetromodTransformer t, Function<String, ClassNode> host) {
        if (!heightsMovedToHud(host.apply(GUI), host.apply(HUD))) return;
        t.registerSyntheticClass(HELPER, generateHelper());
        // A read or write of the old field goes through gui.hud, which the receiver still reaches.
        for (String height : HEIGHTS) {
            t.registerFieldStaticBridge(GUI, height, HELPER, height, "(L" + GUI + ";)I", setter(height), "(L" + GUI + ";I)V");
        }
    }

    /** Whether the host's Hud has the public heights, Gui has neither, and Gui reaches its Hud; an unreadable host has not. */
    static boolean heightsMovedToHud(ClassNode gui, ClassNode hud) {
        if (gui == null || hud == null || !hasField(gui, "hud", "L" + HUD + ";", true)) return false;
        for (String height : HEIGHTS) {
            if (hasField(gui, height, "I", false) || !hasField(hud, height, "I", true)) return false;
        }
        return true;
    }

    /** A static getter and setter per height, each reaching the field through {@code gui.hud}. */
    static byte[] generateHelper() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES) {
            @Override
            protected String getCommonSuperClass(String first, String second) {
                // Minecraft is not on Retromod's classpath when this class is generated.
                return "java/lang/Object";
            }
        };
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER, HELPER, null, "java/lang/Object", null);
        for (String height : HEIGHTS) {
            // A read before the Hud exists gives 0, which the old field held then.
            MethodVisitor get = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, height, "(L" + GUI + ";)I", null, null);
            get.visitCode();
            Label none = new Label();
            loadHud(get, none);
            get.visitFieldInsn(Opcodes.GETFIELD, HUD, height, "I");
            get.visitInsn(Opcodes.IRETURN);
            get.visitLabel(none);
            get.visitInsn(Opcodes.ICONST_0);
            get.visitInsn(Opcodes.IRETURN);
            get.visitMaxs(0, 0);
            get.visitEnd();

            // A write before then does nothing.
            MethodVisitor set = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, setter(height), "(L" + GUI + ";I)V", null, null);
            set.visitCode();
            Label skip = new Label();
            loadHud(set, skip);
            set.visitVarInsn(Opcodes.ILOAD, 1);
            set.visitFieldInsn(Opcodes.PUTFIELD, HUD, height, "I");
            set.visitLabel(skip);
            set.visitInsn(Opcodes.RETURN);
            set.visitMaxs(0, 0);
            set.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** Leaves {@code gui.hud} on the stack, or jumps to {@code missing} with an empty stack while the Hud is null. */
    private static void loadHud(MethodVisitor mv, Label missing) {
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, GUI, "hud", "L" + HUD + ";");
        mv.visitInsn(Opcodes.DUP);
        Label haveHud = new Label();
        mv.visitJumpInsn(Opcodes.IFNONNULL, haveHud);
        mv.visitInsn(Opcodes.POP);
        mv.visitJumpInsn(Opcodes.GOTO, missing);
        mv.visitLabel(haveHud);
    }

    private static String setter(String height) {
        return "set" + Character.toUpperCase(height.charAt(0)) + height.substring(1);
    }

    private static boolean hasField(ClassNode owner, String name, String desc, boolean mustBePublic) {
        for (FieldNode field : owner.fields) {
            if (field.name.equals(name) && field.desc.equals(desc)) return !mustBePublic || (field.access & Opcodes.ACC_PUBLIC) != 0;
        }
        return false;
    }
}
