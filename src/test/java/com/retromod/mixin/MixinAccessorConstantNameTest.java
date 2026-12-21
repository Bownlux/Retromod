/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** An accessor named after a constant reads the constant, as Mixin inflects it, so the fallback leaves it alone. */
class MixinAccessorConstantNameTest {

    private static final String HUD = "net/minecraft/client/gui/Hud";
    private static final String ID = "Lnet/minecraft/resources/Identifier;";

    @TempDir
    Path dir;

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restoreTarget() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
    }

    @Test
    @DisplayName("Skyblocker's getFOOD_EMPTY_SPRITE accessor keeps working on 26.4, which still has the constant")
    void constantAccessorStays() throws Exception {
        byte[] accessor = accessor("getFOOD_EMPTY_SPRITE");
        assertSame(accessor, new MixinCompatibilityTransformer(transformer()).fallBackMissingAccessors(accessor),
                "Mixin binds FOOD_EMPTY_SPRITE, not fOOD_EMPTY_SPRITE, so nothing is missing");
    }

    @Test
    @DisplayName("An accessor of a constant the host lost still gets the empty fallback")
    void missingConstantFallsBack() throws Exception {
        ClassNode out = read(new MixinCompatibilityTransformer(transformer()).fallBackMissingAccessors(accessor("getFOOD_GONE_SPRITE")));
        MethodNode method = out.methods.stream().filter(m -> m.name.equals("getFOOD_GONE_SPRITE")).findFirst().orElseThrow();
        assertNotEquals(0, method.access & Opcodes.ACC_SYNTHETIC, "the lost constant's accessor gets the fallback body");
    }

    private RetromodTransformer transformer() throws Exception {
        java.lang.reflect.Constructor<RetromodTransformer> constructor = RetromodTransformer.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        RetromodTransformer transformer = constructor.newInstance();
        Path jar = dir.resolve("client-26.4.jar");
        ClassWriter hud = new ClassWriter(0);
        hud.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, HUD, null, "java/lang/Object", null);
        hud.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL, "FOOD_EMPTY_SPRITE", ID, null, null).visitEnd();
        hud.visitEnd();
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new JarEntry(HUD + ".class"));
            out.write(hud.toByteArray());
            out.closeEntry();
        }
        transformer.initFuzzyResolver(jar);
        // A mod built for 26.3 names members as the 26.4 host does, so the exact name decides.
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        transformer.setModSourceVersion("26.3");
        // The mod's own jar, whose mixins add no member to Hud.
        Path mod = dir.resolve("mod.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(mod))) {
            out.putNextEntry(new JarEntry("fabric.mod.json"));
            out.write("{}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            out.closeEntry();
        }
        transformer.setModSourceJar(mod);
        return transformer;
    }

    /** A static getter accessor on Hud, as Skyblocker's HudAccessor declares it. */
    private static byte[] accessor(String name) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE, "com/example/mixin/HudAccessor", null,
                "java/lang/Object", null);
        AnnotationVisitor mixin = cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        AnnotationVisitor value = mixin.visitArray("value");
        value.visit(null, Type.getObjectType(HUD));
        value.visitEnd();
        mixin.visitEnd();
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, name, "()" + ID, null, null);
        // Accessor annotations are runtime-visible, the only set Mixin reads them from.
        mv.visitAnnotation("Lorg/spongepowered/asm/mixin/gen/Accessor;", true).visitEnd();
        mv.visitCode();
        mv.visitTypeInsn(Opcodes.NEW, "java/lang/AssertionError");
        mv.visitInsn(Opcodes.DUP);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/AssertionError", "<init>", "()V", false);
        mv.visitInsn(Opcodes.ATHROW);
        mv.visitMaxs(2, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }
}
