/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.tree.ClassNode;

import java.util.List;
import java.util.function.Function;

import static org.objectweb.asm.Opcodes.*;

/** Builds the screen background and foreground events a 26.3 screen posts itself, which 26.4 makes without mouse and tick. */
public final class LegacyScreenRenderEvents264 {

    static final String RENDER = "net/neoforged/neoforge/client/event/ScreenEvent$Render";
    static final String HELPER = "com/retromod/generated/LegacyScreenRenderEvents264";
    static final String SCREEN_AND_GRAPHICS = "Lnet/minecraft/client/gui/screens/Screen;Lnet/minecraft/client/gui/GuiGraphicsExtractor;";
    static final String OLD_DESC = "(" + SCREEN_AND_GRAPHICS + "IIF)V";
    static final String NEW_DESC = "(" + SCREEN_AND_GRAPHICS + ")V";
    static final List<String> KINDS = List.of("Background", "Foreground");
    static final String FIRST_HOST = "26.4";

    private LegacyScreenRenderEvents264() {}

    /** The NeoForge 26.4 shim calls this. */
    public static void register(RetromodTransformer t) {
        register(t, ClassResourceInspector::read);
    }

    static void register(RetromodTransformer t, Function<String, ClassNode> host) {
        if (!hostDropsMouse(host.apply(RENDER + "$Foreground"))) return;
        t.registerSyntheticClass(HELPER, generateHelper());
        // 26.4's events read the mouse and the frame's timing from the graphics, so the old values are dropped.
        for (String kind : KINDS) {
            String event = RENDER + "$" + kind;
            String factory = "(" + SCREEN_AND_GRAPHICS + "IIF)L" + event + ";";
            t.registerConstructorRedirect(event, OLD_DESC, HELPER, kind.toLowerCase(java.util.Locale.ROOT), factory);
        }
    }

    /** Whether the host's event takes only the screen and graphics; offline or unreadable, by version. */
    static boolean hostDropsMouse(ClassNode foreground) {
        if (foreground == null) return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, FIRST_HOST) >= 0;
        boolean oldShape = foreground.methods.stream().anyMatch(m -> m.name.equals("<init>") && m.desc.equals(OLD_DESC));
        boolean newShape = foreground.methods.stream().anyMatch(m -> m.name.equals("<init>") && m.desc.equals(NEW_DESC));
        return newShape && !oldShape;
    }

    /** {@code background(...)} and {@code foreground(...)}: the 26.4 event from the screen and graphics. */
    static byte[] generateHelper() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, HELPER, null, "java/lang/Object", null);
        for (String kind : KINDS) {
            String event = RENDER + "$" + kind;
            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, kind.toLowerCase(java.util.Locale.ROOT),
                    "(" + SCREEN_AND_GRAPHICS + "IIF)L" + event + ";", null, null);
            mv.visitCode();
            mv.visitTypeInsn(NEW, event);
            mv.visitInsn(DUP);
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ALOAD, 1);
            mv.visitMethodInsn(INVOKESPECIAL, event, "<init>", NEW_DESC, false);
            mv.visitInsn(ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }
}
