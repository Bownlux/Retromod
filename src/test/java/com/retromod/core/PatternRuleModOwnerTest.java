/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/**
 * #440: Mortaar's debug overlay mixin calls its own {@code BuggerScreen.render(GuiGraphics)}, a static
 * helper on a class that only ends in "Screen". The 26.1 render rule renamed the call to
 * {@code extractRenderState} while the declaration kept its name, so Envelope crashed with
 * {@code NoSuchMethodError} on the first frame of Fabric 26.3.
 */
class PatternRuleModOwnerTest {

    private static final String GRAPHICS = "Lnet/minecraft/client/gui/GuiGraphics;";
    private static final String EXTRACTOR = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;";
    private static final String SCREEN = "net/minecraft/client/gui/screens/Screen";
    private static final String BUGGER = "test/mortaar/bugger/screen/BuggerScreen";
    private static final String OVERLAY_MIXIN = "test/mortaar/mixin/bugger/ScreenOverlayMixin";

    private RetromodTransformer transformer;
    private String savedTarget;
    private final Map<String, byte[]> jar = new HashMap<>();

    @BeforeEach
    void setUp() {
        savedTarget = RetromodVersion.TARGET_MC_VERSION;
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        transformer = RetromodTransformer.getInstance();
        transformer.clearRedirectsForTesting();
        // A method redirect, however unrelated, makes the transformer rewrite method bodies at all.
        transformer.registerMethodRedirect("test/Unrelated", "old", "()V", "test/Unrelated", "renamed", "()V");
        transformer.setJarClassBytesProvider(jar::get);
    }

    @AfterEach
    void tearDown() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        transformer.clearJarClassBytesProvider();
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("A mod helper class named like a screen keeps the render it declares, at every call")
    void modDeclaredRenderKeepsItsName() {
        jar.put(BUGGER, modClass(BUGGER, "java/lang/Object", "render", "(" + GRAPHICS + ")Z", true));

        MethodInsnNode call = onlyCall(transform(caller(OVERLAY_MIXIN, INVOKESTATIC, BUGGER, "render",
                "(" + GRAPHICS + ")Z")));

        assertEquals("render", call.name, "BuggerScreen still declares render, so the mixin handler must call render");
        assertEquals(BUGGER, call.owner);
    }

    @Test
    @DisplayName("A static call on another mod's class that cannot be read stays as written")
    void unreadableModClassKeepsTheCall() {
        String other = "other/mod/client/FancyScreen";

        MethodInsnNode call = onlyCall(transform(caller(OVERLAY_MIXIN, INVOKESTATIC, other, "render",
                "(" + GRAPHICS + ")Z")));

        assertEquals("render", call.name, "nothing proves FancyScreen inherits a renamed Minecraft render");
    }

    @Test
    @DisplayName("Every pattern rule leaves a mod's own declared method alone, not only render")
    void modDeclaredDayTimeKeepsItsName() {
        String clock = "test/mod/level/SeasonLevelClock";
        jar.put(clock, modClass(clock, "java/lang/Object", "getDayTime", "()J", false));

        MethodInsnNode call = onlyCall(transform(caller("test/mod/Caller", INVOKEVIRTUAL, clock, "getDayTime", "()J")));

        assertEquals("getDayTime", call.name, "the Level getDayTime rule matched this mod class by its package name");
    }

    @Test
    @DisplayName("A mod screen that inherits Minecraft's render still takes the 26.1 rename")
    void inheritedRenderIsStillRenamed() {
        String plain = "test/mod/client/PlainScreen";
        jar.put(plain, modClass(plain, SCREEN, "init", "()V", false));
        String renderDesc = "(" + GRAPHICS + "IIF)V";

        MethodInsnNode call = onlyCall(transform(caller("test/mod/Caller", INVOKEVIRTUAL, plain, "render", renderDesc)));

        assertEquals("extractRenderState", call.name, "PlainScreen runs Screen's render, which 26.1 renamed");
        assertEquals("(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V", call.desc);
    }

    @Test
    @DisplayName("A mod screen's own render override still follows Minecraft's rename, as its declaration does")
    void overriddenRenderFollowsTheRename() {
        String own = "test/mod/client/OwnScreen";
        String renderDesc = "(" + GRAPHICS + "IIF)V";
        jar.put(own, modClass(own, SCREEN, "render", renderDesc, false));

        MethodInsnNode call = onlyCall(transform(caller("test/mod/Caller", INVOKEVIRTUAL, own, "render", renderDesc)));

        assertEquals("extractRenderState", call.name,
                "Retromod renames a screen's render override, so a call on that screen must be renamed too");
    }

    @Test
    @DisplayName("A mod screen's own render overload keeps its name, while its override follows the rename")
    void ownOverloadKeepsItsName() {
        // 26.3's Screen, which has only the four-argument extractRenderState.
        ClassWriter screen = new ClassWriter(0);
        screen.visit(V21, ACC_PUBLIC | ACC_SUPER, SCREEN, null, "java/lang/Object", null);
        screen.visitMethod(ACC_PUBLIC, "extractRenderState", "(" + EXTRACTOR + "IIF)V", null, null).visitEnd();
        screen.visitEnd();
        byte[] screenBytes = screen.toByteArray();
        ClassResourceInspector.setOfflineHost(new ClassLoader(null) {
            @Override
            public java.io.InputStream getResourceAsStream(String resource) {
                return resource.equals(SCREEN + ".class") ? new java.io.ByteArrayInputStream(screenBytes) : null;
            }
        });
        try {
            String hud = "test/mod/client/HudScreen";
            jar.put(hud, modClass(hud, SCREEN, "render", "(" + GRAPHICS + ")V", false));
            MethodInsnNode overload = onlyCall(transform(caller("test/mod/Caller", INVOKEVIRTUAL, hud, "render",
                    "(" + GRAPHICS + ")V")));
            assertEquals("render", overload.name, "26.3's Screen has no one-argument extractRenderState to rename it to");

            String own = "test/mod/client/OwnScreen";
            String renderDesc = "(" + GRAPHICS + "IIF)V";
            jar.put(own, modClass(own, SCREEN, "render", renderDesc, false));
            MethodInsnNode override = onlyCall(transform(caller("test/mod/Caller2", INVOKEVIRTUAL, own, "render", renderDesc)));
            assertEquals("extractRenderState", override.name, "the override is renamed with its declaration");
        } finally {
            ClassResourceInspector.setOfflineHost(null);
        }
    }

    @Test
    @DisplayName("A mod's own class named GuiGraphics keeps its name in a renamed screen call")
    void modOwnGuiGraphicsKeepsItsName() {
        // REI ships me.shedaniel.rei.api.client.gui.compat.GuiGraphics; the 26.1 rename is Minecraft's class only.
        String addons = "test/mod/client/AddonsScreen";
        jar.put(addons, modClass(addons, SCREEN, "init", "()V", false));
        String compatDesc = "(Ltest/mod/gui/compat/GuiGraphics;IIF)V";

        MethodInsnNode call = onlyCall(transform(caller("test/mod/Caller", INVOKEVIRTUAL, addons, "render", compatDesc)));

        assertEquals(compatDesc, call.desc, "the mod's GuiGraphics became a GuiGraphicsExtractor class that does not exist");
        assertEquals("render", call.name, "Minecraft's render takes Minecraft's GuiGraphics, not the mod's");
    }

    @Test
    @DisplayName("A mod's own GuiGraphics subclass keeps its own drawString, as REI's compat wrapper declares it")
    void modOwnGuiGraphicsDrawStringKeepsItsOwner() {
        String compat = "test/mod/gui/compat/GuiGraphics";
        String drawDesc = "(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;III)V";
        jar.put(compat, modClass(compat, EXTRACTOR.substring(1, EXTRACTOR.length() - 1), "drawString", drawDesc, false));

        MethodInsnNode call = onlyCall(transform(caller("test/mod/Caller", INVOKEVIRTUAL, compat, "drawString", drawDesc)));

        assertEquals(compat, call.owner, "the owner became test/mod/gui/compat/GuiGraphicsExtractor, which REI does not have");
        assertEquals("drawString", call.name, "the call must reach the mod's own drawString");
    }

    private byte[] transform(byte[] classBytes) {
        String name = new ClassReader(classBytes).getClassName();
        return transformer.transformClass(classBytes, name);
    }

    /** A mod class extending {@code superName} that declares one method with an empty body. */
    private static byte[] modClass(String name, String superName, String method, String desc, boolean isStatic) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        cw.visit(V21, ACC_PUBLIC | ACC_SUPER, name, null, superName, null);
        MethodVisitor m = cw.visitMethod(ACC_PUBLIC | (isStatic ? ACC_STATIC : 0), method, desc, null, null);
        m.visitCode();
        switch (desc.charAt(desc.length() - 1)) {
            case 'Z' -> { m.visitInsn(ICONST_0); m.visitInsn(IRETURN); }
            case 'J' -> { m.visitInsn(LCONST_0); m.visitInsn(LRETURN); }
            default -> m.visitInsn(RETURN);
        }
        m.visitMaxs(0, 0);
        m.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** A class whose one method makes a single call, with nulls or zeros for its receiver and arguments. */
    private static byte[] caller(String name, int opcode, String owner, String method, String desc) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V21, ACC_PUBLIC | ACC_SUPER, name, null, "java/lang/Object", null);
        MethodVisitor m = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "run", "()V", null, null);
        m.visitCode();
        if (opcode != INVOKESTATIC) m.visitInsn(ACONST_NULL);
        for (org.objectweb.asm.Type arg : org.objectweb.asm.Type.getArgumentTypes(desc)) {
            m.visitInsn(arg.getSort() == org.objectweb.asm.Type.OBJECT ? ACONST_NULL
                    : arg.getSort() == org.objectweb.asm.Type.FLOAT ? FCONST_0 : ICONST_0);
        }
        m.visitMethodInsn(opcode, owner, method, desc, false);
        switch (org.objectweb.asm.Type.getReturnType(desc).getSize()) {
            case 2 -> m.visitInsn(POP2);
            case 1 -> m.visitInsn(POP);
            default -> { }
        }
        m.visitInsn(RETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static MethodInsnNode onlyCall(byte[] classBytes) {
        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, 0);
        for (MethodNode method : node.methods) {
            if (!method.name.equals("run")) continue;
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call) return call;
            }
        }
        throw new AssertionError("no call left in run()");
    }
}
