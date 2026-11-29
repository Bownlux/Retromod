/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.shim.common.embedded.LegacyLog;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** An old mod's client code that names members a 1.21.1 shaped host lacks: which methods get the guard, and that it skips and verifies. */
class LegacyMissingMemberGuardTest {

    private static final String SCREEN = "net/minecraft/client/gui/screens/Screen";
    private static final String GRAPHICS = "net/minecraft/client/gui/GuiGraphics";
    private static final String POSE = "com/mojang/blaze3d/vertex/PoseStack";
    private static final String NEW_BACKGROUND = "(L" + GRAPHICS + ";IIF)V";
    private static final String OLD_BACKGROUND = "(L" + GRAPHICS + ";)V";
    private static final String CAPABILITY = "net/minecraftforge/common/capabilities/Capability";

    @Test
    @DisplayName("A screen's old renderBackground call and a renderer helper's missing call are guarded; server code and present members are not")
    void guardsOnlyClientCodeWithAMissingMember() {
        Map<String, byte[]> jar = jar();
        LegacyMissingMemberGuard.Lookup lookup = lookup(jar);
        assertTrue(skips(LegacyMissingMemberGuard.apply(jar.get("mod/OldScreen"), lookup), "render"), "a screen's inherited old call");
        assertFalse(skips(LegacyMissingMemberGuard.apply(jar.get("mod/OldScreen"), lookup), "tidy"), "a method whose members all exist");
        assertTrue(skips(LegacyMissingMemberGuard.apply(jar.get("mod/RenderUtil"), lookup), "draw"), "a helper that takes a pose stack");
        assertSame(jar.get("mod/ServerLogic"), LegacyMissingMemberGuard.apply(jar.get("mod/ServerLogic"), lookup),
                "code that is not client code keeps failing as before");
        assertSame(jar.get("mod/UsesStandIn"), LegacyMissingMemberGuard.apply(jar.get("mod/UsesStandIn"), lookup),
                "a class Retromod adds to the mod under an old Forge name is never missing");
    }

    @Test
    @DisplayName("With no host to read, nothing is guarded")
    void offlineLeavesClassesAlone() {
        Map<String, byte[]> jar = jar();
        LegacyMissingMemberGuard.Lookup offline = new LegacyMissingMemberGuard.Lookup(name -> null, name -> node(jar.get(name)), name -> false);
        assertSame(jar.get("mod/OldScreen"), LegacyMissingMemberGuard.apply(jar.get("mod/OldScreen"), offline));
    }

    @Test
    @DisplayName("The guarded screen passes the JVM verifier, runs once, then skips itself")
    void guardedScreenRunsOnceThenSkips() throws Exception {
        Map<String, byte[]> jar = jar();
        Map<String, byte[]> classes = new HashMap<>(host());
        classes.put("mod/OldScreen", LegacyMissingMemberGuard.apply(jar.get("mod/OldScreen"), lookup(jar)));
        classes.put(LegacyDrawGuard.SKIPS, RebuiltApiClasses.read(LegacyDrawGuard.SKIPS));
        String log = LegacyLog.class.getName().replace('.', '/');
        try (InputStream in = LegacyLog.class.getResourceAsStream("/" + log + ".class")) {
            classes.put(log, in.readAllBytes());
        }
        ClassLoader loader = new ClassLoader(ClassLoader.getPlatformClassLoader()) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                byte[] bytes = classes.get(name.replace('.', '/'));
                if (bytes == null) throw new ClassNotFoundException(name);
                return defineClass(name, bytes, 0, bytes.length);
            }
        };
        Class<?> screen = Class.forName("mod.OldScreen", true, loader);
        Object instance = screen.getConstructor().newInstance();
        Object graphics = loader.loadClass(GRAPHICS.replace('/', '.')).getConstructor().newInstance();
        var render = screen.getMethod("render", graphics.getClass(), int.class, int.class, float.class);
        render.invoke(instance, graphics, 1, 2, 0.5F);
        render.invoke(instance, graphics, 1, 2, 0.5F);
        assertEquals(1, screen.getField("renders").getInt(null), "the second frame returns before it starts");
    }

    // ---- the host and the mod ----

    private static LegacyMissingMemberGuard.Lookup lookup(Map<String, byte[]> jar) {
        Map<String, byte[]> host = host();
        return new LegacyMissingMemberGuard.Lookup(name -> node(host.get(name)), name -> node(jar.get(name)), CAPABILITY::equals);
    }

    /** A 1.21.1 shaped host: the anchor, the screen with only the new background call, and empty graphics and pose types. */
    private static Map<String, byte[]> host() {
        Map<String, byte[]> host = new HashMap<>();
        host.put("net/minecraft/world/entity/Entity", type("net/minecraft/world/entity/Entity", "java/lang/Object", cw -> {}));
        host.put(GRAPHICS, type(GRAPHICS, "java/lang/Object", cw -> {}));
        host.put(POSE, type(POSE, "java/lang/Object", cw -> {}));
        host.put(SCREEN, type(SCREEN, "java/lang/Object", cw -> method(cw, ACC_PUBLIC, "renderBackground", NEW_BACKGROUND, mv -> mv.visitInsn(RETURN))));
        return host;
    }

    private static Map<String, byte[]> jar() {
        Map<String, byte[]> jar = new HashMap<>();
        jar.put("mod/OldScreen", type("mod/OldScreen", SCREEN, cw -> {
            cw.visitField(ACC_PUBLIC | ACC_STATIC, "renders", "I", null, null).visitEnd();
            // Counts its frames, then asks for the 1.20.1 background the host no longer has.
            method(cw, ACC_PUBLIC, "render", NEW_BACKGROUND, mv -> {
                mv.visitFieldInsn(GETSTATIC, "mod/OldScreen", "renders", "I");
                mv.visitInsn(ICONST_1);
                mv.visitInsn(IADD);
                mv.visitFieldInsn(PUTSTATIC, "mod/OldScreen", "renders", "I");
                mv.visitVarInsn(ALOAD, 0);
                mv.visitVarInsn(ALOAD, 1);
                mv.visitMethodInsn(INVOKEVIRTUAL, "mod/OldScreen", "renderBackground", OLD_BACKGROUND, false);
                mv.visitInsn(RETURN);
            });
            method(cw, ACC_PUBLIC, "tidy", "()V", mv -> {
                mv.visitVarInsn(ALOAD, 0);
                mv.visitInsn(ACONST_NULL);
                mv.visitInsn(ICONST_0);
                mv.visitInsn(ICONST_0);
                mv.visitInsn(FCONST_0);
                mv.visitMethodInsn(INVOKEVIRTUAL, "mod/OldScreen", "renderBackground", NEW_BACKGROUND, false);
                mv.visitInsn(RETURN);
            });
        }));
        jar.put("mod/RenderUtil", type("mod/RenderUtil", "java/lang/Object", cw -> method(cw, ACC_PUBLIC | ACC_STATIC, "draw",
                "(L" + POSE + ";)V", mv -> {
                    mv.visitVarInsn(ALOAD, 0);
                    mv.visitMethodInsn(INVOKEVIRTUAL, POSE, "mulPoseMatrix", "(Lorg/joml/Matrix4f;)V", false);
                    mv.visitInsn(RETURN);
                })));
        jar.put("mod/ServerLogic", type("mod/ServerLogic", "java/lang/Object", cw -> method(cw, ACC_PUBLIC | ACC_STATIC, "tick", "()V", mv -> {
            mv.visitMethodInsn(INVOKESTATIC, "net/minecraft/world/entity/Entity", "removedHelper", "()V", false);
            mv.visitInsn(RETURN);
        })));
        jar.put("mod/UsesStandIn", type("mod/UsesStandIn", SCREEN, cw -> method(cw, ACC_PUBLIC, "show", "()V", mv -> {
            mv.visitInsn(ACONST_NULL);
            mv.visitMethodInsn(INVOKEVIRTUAL, CAPABILITY, "getName", "()Ljava/lang/String;", false);
            mv.visitInsn(POP);
            mv.visitInsn(RETURN);
        })));
        return jar;
    }

    private static byte[] type(String name, String superName, Consumer<ClassWriter> members) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS) {
            @Override
            protected String getCommonSuperClass(String first, String second) {
                return "java/lang/Object";
            }
        };
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, name, null, superName, null);
        method(cw, ACC_PUBLIC, "<init>", "()V", mv -> {
            mv.visitVarInsn(ALOAD, 0);
            mv.visitMethodInsn(INVOKESPECIAL, superName, "<init>", "()V", false);
            mv.visitInsn(RETURN);
        });
        members.accept(cw);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void method(ClassWriter cw, int access, String name, String desc, Consumer<MethodVisitor> body) {
        MethodVisitor mv = cw.visitMethod(access, name, desc, null, null);
        mv.visitCode();
        body.accept(mv);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static ClassNode node(byte[] bytes) {
        if (bytes == null) return null;
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    /** Whether the method starts with the guard's skip check. */
    private static boolean skips(byte[] bytes, String method) {
        MethodNode found = node(bytes).methods.stream().filter(m -> m.name.equals(method)).findFirst().orElseThrow();
        for (AbstractInsnNode insn : found.instructions) {
            if (insn instanceof MethodInsnNode call) return call.owner.equals(LegacyDrawGuard.SKIPS);
        }
        return false;
    }
}
