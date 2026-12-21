/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.tree.ClassNode;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.objectweb.asm.Opcodes.*;

/** A 26.3 scroll panel subclass still draws on NeoForge 26.4, whose panel calls its draw methods without mouse and tick. */
class LegacyScrollPanelAdapterTest {

    private static final String PANEL = LegacyScrollPanelAdapter.SCROLL_PANEL;
    private static final String GUI = "net/minecraft/client/gui/GuiGraphicsExtractor";
    private static final String G = "L" + GUI + ";";
    private static final String RECORDER = Recorder.class.getName().replace('.', '/');
    private static final String MOD = "mod/ToggleList";

    /** What the generated classes report; one list per test run. */
    public static final class Recorder {
        public static final List<String> CALLS = new ArrayList<>();

        public static void call(String what, int a, int b, float tick) {
            CALLS.add(what + " " + a + " " + b + " " + tick);
        }
    }

    @Test
    void oldOverridesRunWhenTheNewPanelDrawsAndTheSuperCallReachesIt() throws Exception {
        byte[] adapted = LegacyScrollPanelAdapter.apply(oldSubclass(), (child, ancestor) -> child.equals(MOD), name -> null);

        ClassNode node = node(adapted);
        for (String[] form : new String[][] {{"extractRenderState", "(" + G + ")V"}, {"drawBackground", "(" + G + ")V"},
                {"drawPanel", "(" + G + "II)V"}}) {
            assertEquals(1, node.methods.stream().filter(m -> m.name.equals(form[0]) && m.desc.equals(form[1])).count(),
                    "the panel's 26.4 " + form[0] + " is declared");
        }

        Recorder.CALLS.clear();
        Loader loader = new Loader(Map.of(GUI, graphics(), PANEL, newPanel(), MOD, adapted));
        Object graphics = loader.loadClass(GUI.replace('/', '.')).getConstructor().newInstance();
        Object panel = loader.loadClass(MOD.replace('/', '.')).getConstructor().newInstance();
        Method render = panel.getClass().getMethod("extractRenderState", graphics.getClass());
        // The game calls the 26.4 form with the extractor alone.
        render.invoke(panel, graphics);

        assertEquals(List.of("render 7 9 0.5", "background 0 0 0.5", "panel 3 4 0.0", "panel-mouse 7 9 0.0"), Recorder.CALLS,
                "the old render override runs with the extractor's mouse and tick, and its super call draws the 26.4 panel");
    }

    @Test
    void aWidgetOutsideThePanelIsLeftAlone() {
        // The same old method names on a class that neither extends the panel nor calls it.
        byte[] unrelated = unrelatedWidget();
        assertSame(unrelated, LegacyScrollPanelAdapter.apply(unrelated, (child, ancestor) -> false, name -> null));
    }

    // ---- stand-ins ----

    // The 26.4 extractor: the mouse at (7, 9) and half a tick.
    private static byte[] graphics() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, GUI, null, "java/lang/Object", null);
        constructor(cw, "java/lang/Object");
        intGetter(cw, "mouseX", 7);
        intGetter(cw, "mouseY", 9);
        MethodVisitor tick = cw.visitMethod(ACC_PUBLIC, "partialTicks", "()F", null, null);
        tick.visitCode();
        tick.visitLdcInsn(0.5f);
        tick.visitInsn(FRETURN);
        tick.visitMaxs(0, 0);
        tick.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    // NeoForge 26.4's panel: its render draws the background, then the panel at (3, 4).
    private static byte[] newPanel() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER | ACC_ABSTRACT, PANEL, null, "java/lang/Object", null);
        constructor(cw, "java/lang/Object");
        MethodVisitor render = cw.visitMethod(ACC_PUBLIC, "extractRenderState", "(" + G + ")V", null, null);
        render.visitCode();
        render.visitVarInsn(ALOAD, 0);
        render.visitVarInsn(ALOAD, 1);
        render.visitMethodInsn(INVOKEVIRTUAL, PANEL, "drawBackground", "(" + G + ")V", false);
        render.visitVarInsn(ALOAD, 0);
        render.visitVarInsn(ALOAD, 1);
        render.visitInsn(ICONST_3);
        render.visitInsn(ICONST_4);
        render.visitMethodInsn(INVOKEVIRTUAL, PANEL, "drawPanel", "(" + G + "II)V", false);
        render.visitInsn(RETURN);
        render.visitMaxs(0, 0);
        render.visitEnd();
        MethodVisitor background = cw.visitMethod(ACC_PROTECTED, "drawBackground", "(" + G + ")V", null, null);
        background.visitCode();
        background.visitInsn(RETURN);
        background.visitMaxs(0, 0);
        background.visitEnd();
        cw.visitMethod(ACC_PROTECTED | ACC_ABSTRACT, "drawPanel", "(" + G + "II)V", null, null).visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    // A 26.3 subclass, as SecurityCraft's toggle list: the three old overrides and a super call to the old render.
    private static byte[] oldSubclass() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, MOD, null, PANEL, null);
        constructor(cw, PANEL);
        MethodVisitor render = cw.visitMethod(ACC_PUBLIC, "extractRenderState", "(" + G + "IIF)V", null, null);
        render.visitCode();
        record(render, "render", 2, 3, 4);
        render.visitVarInsn(ALOAD, 0);
        render.visitVarInsn(ALOAD, 1);
        render.visitVarInsn(ILOAD, 2);
        render.visitVarInsn(ILOAD, 3);
        render.visitVarInsn(FLOAD, 4);
        render.visitMethodInsn(INVOKESPECIAL, PANEL, "extractRenderState", "(" + G + "IIF)V", false);
        render.visitInsn(RETURN);
        render.visitMaxs(0, 0);
        render.visitEnd();
        MethodVisitor background = cw.visitMethod(ACC_PROTECTED, "drawBackground", "(" + G + "F)V", null, null);
        background.visitCode();
        record(background, "background", -1, -1, 2);
        background.visitInsn(RETURN);
        background.visitMaxs(0, 0);
        background.visitEnd();
        MethodVisitor panel = cw.visitMethod(ACC_PROTECTED, "drawPanel", "(" + G + "IIII)V", null, null);
        panel.visitCode();
        record(panel, "panel", 2, 3, -1);
        record(panel, "panel-mouse", 4, 5, -1);
        panel.visitInsn(RETURN);
        panel.visitMaxs(0, 0);
        panel.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] unrelatedWidget() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, "mod/OtherWidget", null, "java/lang/Object", null);
        constructor(cw, "java/lang/Object");
        for (String[] form : new String[][] {{"extractRenderState", "(" + G + "IIF)V"}, {"drawPanel", "(" + G + "IIII)V"}}) {
            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, form[0], form[1], null, null);
            mv.visitCode();
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    // Recorder.call(what, local a, local b, local tick), with -1 for a value the method has not got.
    private static void record(MethodVisitor mv, String what, int a, int b, int tick) {
        mv.visitLdcInsn(what);
        if (a < 0) mv.visitInsn(ICONST_0); else mv.visitVarInsn(ILOAD, a);
        if (b < 0) mv.visitInsn(ICONST_0); else mv.visitVarInsn(ILOAD, b);
        if (tick < 0) mv.visitInsn(FCONST_0); else mv.visitVarInsn(FLOAD, tick);
        mv.visitMethodInsn(INVOKESTATIC, RECORDER, "call", "(Ljava/lang/String;IIF)V", false);
    }

    private static void constructor(ClassWriter cw, String superName) {
        MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, superName, "<init>", "()V", false);
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
    }

    private static void intGetter(ClassWriter cw, String name, int value) {
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, name, "()I", null, null);
        mv.visitCode();
        mv.visitIntInsn(BIPUSH, value);
        mv.visitInsn(IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    /** Defines the stand-ins and the adapted class; the recorder comes from the test's own loader. */
    private static final class Loader extends ClassLoader {
        private final Map<String, byte[]> classes;

        Loader(Map<String, byte[]> classes) {
            super(LegacyScrollPanelAdapterTest.class.getClassLoader());
            this.classes = classes;
        }

        // The stand-ins win over any class of the same name on the test classpath.
        @Override
        protected synchronized Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            byte[] bytes = classes.get(name.replace('.', '/'));
            if (bytes == null) return super.loadClass(name, resolve);
            Class<?> loaded = findLoadedClass(name);
            return loaded != null ? loaded : defineClass(name, bytes, 0, bytes.length);
        }
    }
}
