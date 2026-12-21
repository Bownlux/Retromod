/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.RetromodTransformer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** 26.4's game calls Java's Math.clamp where 26.3 called Mth.clamp; a mixin point on the old call follows it. */
class MixinMovedCallPointsTest {

    private static final String SOUND_ENGINE = "net/minecraft/client/sounds/SoundEngine";
    private static final String MTH = "net/minecraft/util/Mth";
    private static final String OLD_FLOAT = "Lnet/minecraft/util/Mth;clamp(FFF)F";
    private static final String OLD_DOUBLE = "Lnet/minecraft/util/Mth;clamp(DDD)D";
    private static final String OLD_INT = "Lnet/minecraft/util/Mth;clamp(III)I";
    private static final String MIXIN = "com/example/mixin/SoundMixin";

    @TempDir
    Path dir;

    @Test
    @DisplayName("Extreme Sound Muffler's volume point and a smooth-scroll slice follow Mth.clamp to Math.clamp on 26.4")
    void pointsOnClampFollowTheCall() throws Exception {
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(transformer(true));

        ClassNode out = read(mixins.applyPostRemapRepairs(soundMixin()));

        assertEquals(List.of("Ljava/lang/Math;clamp(FFF)F"), strings(method(out, "mod$volume"), "target"),
                "the ModifyArg point names the call 26.4's calculateVolume makes");
        assertEquals(List.of("Ljava/lang/Math;clamp(DDD)D", "Ljava/lang/Math;clamp(DDD)D"), strings(method(out, "mod$scroll"), "target"),
                "the point and its slice bound both follow");
        assertEquals(List.of("Ljava/lang/Math;clamp(FFF)F"), strings(method(out, "mod$expression"), "method"),
                "a MixinExtras definition follows too");
        assertEquals(List.of(OLD_INT), strings(method(out, "mod$level"), "target"),
                "the int overload became Math.clamp(long, int, int), so its point is left alone");
        assertEquals("(F)F", method(out, "mod$volume").desc, "the call keeps its shape, so the handler keeps its own");
    }

    @Test
    @DisplayName("On 26.3, where Mth.clamp still exists, nothing changes")
    void olderHostIsLeftAlone() throws Exception {
        byte[] original = soundMixin();
        assertSame(original, MixinMovedCallPoints.apply(original, transformer(false).getFuzzyResolver()));
    }

    private RetromodTransformer transformer(boolean host264) throws Exception {
        java.lang.reflect.Constructor<RetromodTransformer> constructor = RetromodTransformer.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        RetromodTransformer transformer = constructor.newInstance();
        transformer.initFuzzyResolver(hostJar(host264));
        return transformer;
    }

    private Path hostJar(boolean host264) throws Exception {
        Path jar = dir.resolve(host264 ? "client-26.4.jar" : "client-26.3.jar");
        ClassWriter mth = new ClassWriter(0);
        mth.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, MTH, null, "java/lang/Object", null);
        mth.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "sqrt", "(F)F", null, null).visitEnd();
        if (!host264) {
            for (String desc : List.of("(FFF)F", "(DDD)D", "(III)I", "(JJJ)J")) {
                mth.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "clamp", desc, null, null).visitEnd();
            }
        }
        ClassWriter engine = new ClassWriter(0);
        engine.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, SOUND_ENGINE, null, "java/lang/Object", null);
        engine.visitMethod(Opcodes.ACC_PRIVATE, "calculateVolume", "(F)F", null, null).visitEnd();
        engine.visitMethod(Opcodes.ACC_PUBLIC, "mouseScrolled", "(D)Z", null, null).visitEnd();
        List<ClassWriter> classes = new ArrayList<>(List.of(mth, engine));
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            for (ClassWriter cw : classes) {
                cw.visitEnd();
                byte[] bytes = cw.toByteArray();
                out.putNextEntry(new JarEntry(new ClassReader(bytes).getClassName() + ".class"));
                out.write(bytes);
                out.closeEntry();
            }
        }
        return jar;
    }

    /** A 26.3 mixin with points on three clamp overloads, one inside a slice, and a MixinExtras definition. */
    private static byte[] soundMixin() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, MIXIN, null, "java/lang/Object", null);
        AnnotationVisitor mixin = cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        AnnotationVisitor value = mixin.visitArray("value");
        value.visit(null, Type.getObjectType(SOUND_ENGINE));
        value.visitEnd();
        mixin.visitEnd();

        MethodVisitor volume = handler(cw, "mod$volume", "(F)F");
        point(volume.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/ModifyArg;", false), OLD_FLOAT, false);
        returnFirst(volume, Opcodes.FLOAD, Opcodes.FRETURN);

        MethodVisitor scroll = handler(cw, "mod$scroll", "(DDD)D");
        point(scroll.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Redirect;", false), OLD_DOUBLE, true);
        returnFirst(scroll, Opcodes.DLOAD, Opcodes.DRETURN);

        MethodVisitor expression = handler(cw, "mod$expression", "(F)F");
        AnnotationVisitor definition = expression.visitAnnotation("Lcom/llamalad7/mixinextras/expression/Definition;", false);
        definition.visit("id", "clamp");
        AnnotationVisitor methods = definition.visitArray("method");
        methods.visit(null, OLD_FLOAT);
        methods.visitEnd();
        definition.visitEnd();
        returnFirst(expression, Opcodes.FLOAD, Opcodes.FRETURN);

        MethodVisitor level = handler(cw, "mod$level", "(I)I");
        point(level.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/ModifyArg;", false), OLD_INT, false);
        returnFirst(level, Opcodes.ILOAD, Opcodes.IRETURN);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static MethodVisitor handler(ClassWriter cw, String name, String desc) {
        return cw.visitMethod(Opcodes.ACC_PRIVATE, name, desc, null, null);
    }

    /** The injector's method and point, written as a list as Loom ships it, with a slice bound on the same call when asked. */
    private static void point(AnnotationVisitor injector, String target, boolean slice) {
        AnnotationVisitor method = injector.visitArray("method");
        method.visit(null, "calculateVolume");
        method.visitEnd();
        AnnotationVisitor ats = injector.visitArray("at");
        AnnotationVisitor at = ats.visitAnnotation(null, "Lorg/spongepowered/asm/mixin/injection/At;");
        at.visit("value", "INVOKE");
        at.visit("target", target);
        at.visitEnd();
        ats.visitEnd();
        if (slice) {
            AnnotationVisitor bound = injector.visitAnnotation("slice", "Lorg/spongepowered/asm/mixin/injection/Slice;");
            AnnotationVisitor from = bound.visitAnnotation("from", "Lorg/spongepowered/asm/mixin/injection/At;");
            from.visit("value", "INVOKE");
            from.visit("target", target);
            from.visitEnd();
            bound.visitEnd();
        }
        injector.visitEnd();
    }

    private static void returnFirst(MethodVisitor mv, int load, int ret) {
        mv.visitCode();
        mv.visitVarInsn(load, 1);
        mv.visitInsn(ret);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow(() -> new AssertionError("no " + name));
    }

    /** Every string value under {@code key} in the method's annotations, at any depth, in order. */
    private static List<String> strings(MethodNode method, String key) {
        List<String> found = new ArrayList<>();
        for (AnnotationNode annotation : method.invisibleAnnotations) collect(annotation, key, found);
        return found;
    }

    private static void collect(Object value, String key, List<String> found) {
        if (value instanceof AnnotationNode node && node.values != null) {
            for (int i = 0; i + 1 < node.values.size(); i += 2) {
                Object item = node.values.get(i + 1);
                boolean named = key.equals(node.values.get(i));
                if (named && item instanceof String text) found.add(text);
                else if (named && item instanceof List<?> list && !list.isEmpty() && list.get(0) instanceof String) {
                    list.forEach(text -> found.add((String) text));
                } else collect(item, key, found);
            }
        } else if (value instanceof List<?> list) {
            for (Object item : list) collect(item, key, found);
        }
    }
}
