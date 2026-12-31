/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.FuzzyMethodResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** A hook on a feature's old {@code place(context)} reads 26.3's place arguments where it read the context's accessors. */
class MixinFeatureContextUnpackTest {

    private static final String FEATURE = "net/minecraft/world/level/levelgen/feature/VinesFeature";
    private static final String CONTEXT = "com/retromod/embedded/Mod_1/com/retromod/generated/LegacyFeaturePlaceContext";
    private static final String CIR = "org/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable";
    private static final String HANDLER_DESC = "(L" + CONTEXT + ";L" + CIR + ";)V";

    @TempDir
    Path dir;

    private FuzzyMethodResolver host;

    @BeforeEach
    void indexHost() throws Exception {
        Path jar = dir.resolve("host.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            ClassWriter writer = new ClassWriter(0);
            writer.visit(V21, ACC_PUBLIC | ACC_FINAL, FEATURE, null, "java/lang/Record", null);
            writer.visitMethod(ACC_PUBLIC, "place", MixinFeatureContextUnpack.PLACE, null, null).visitEnd();
            writer.visitEnd();
            out.putNextEntry(new JarEntry(FEATURE + ".class"));
            out.write(writer.toByteArray());
            out.closeEntry();
        }
        host = new FuzzyMethodResolver();
        host.indexJar(jar);
    }

    @Test
    @DisplayName("each accessor read becomes a read of its argument, and the handler's own locals move past the new arguments")
    void accessorsBecomeArguments() throws Exception {
        ClassNode out = node(MixinFeatureContextUnpack.apply(mixin(true), host, null));

        MethodNode handler = handler(out);
        assertEquals("(Lnet/minecraft/world/level/WorldGenLevel;Lnet/minecraft/world/level/chunk/ChunkGenerator;"
                + "Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;L" + CIR + ";)V", handler.desc);
        // origin, level, random and chunkGenerator in the order the handler read them, then its own local and the callback.
        assertEquals(List.of("ALOAD 4", "ASTORE 6", "ALOAD 1", "ALOAD 3", "ALOAD 2", "ALOAD 6", "ALOAD 5"), varInsns(handler));
        assertEquals(List.of("place" + MixinFeatureContextUnpack.PLACE), value(inject(handler), "method"));
        // Every slot the code names holds what it read before, so the method verifies.
        new Analyzer<>(new BasicVerifier()).analyze(out.name, handler);
    }

    @Test
    @DisplayName("a handler that hands the context on, or whose target has no place(level, generator, random, origin), stays as it was")
    void otherUsesStay() {
        byte[] passesContext = mixin(false);
        assertSame(passesContext, MixinFeatureContextUnpack.apply(passesContext, host, null));
        FuzzyMethodResolver empty = new FuzzyMethodResolver();
        byte[] mixin = mixin(true);
        assertSame(mixin, MixinFeatureContextUnpack.apply(mixin, empty, null));
    }

    /** A HEAD hook on VinesFeature.place that reads the context only through its accessors, or also passes it on. */
    private static byte[] mixin(boolean onlyAccessors) {
        // It reads origin() and stores it, reads level(), random() and chunkGenerator(), then the stored origin and the callback.
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V21, ACC_PUBLIC | ACC_SUPER, "mod/NoVinesMixin", null, "java/lang/Object", null);
        AnnotationVisitor mixin = cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        AnnotationVisitor targets = mixin.visitArray("value");
        targets.visit(null, Type.getObjectType(FEATURE));
        targets.visitEnd();
        mixin.visitEnd();
        MethodVisitor mv = cw.visitMethod(ACC_PRIVATE, "noVines", HANDLER_DESC, null, null);
        AnnotationVisitor inject = mv.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Inject;", true);
        AnnotationVisitor methods = inject.visitArray("method");
        methods.visit(null, "place");
        methods.visitEnd();
        AnnotationVisitor at = inject.visitArray("at");
        AnnotationVisitor head = at.visitAnnotation(null, "Lorg/spongepowered/asm/mixin/injection/At;");
        head.visit("value", "HEAD");
        head.visitEnd();
        at.visitEnd();
        inject.visitEnd();
        mv.visitCode();
        if (onlyAccessors) {
            accessor(mv, "origin", "Lnet/minecraft/core/BlockPos;");
            mv.visitVarInsn(ASTORE, 3);
            accessor(mv, "level", "Lnet/minecraft/world/level/WorldGenLevel;");
            accessor(mv, "random", "Lnet/minecraft/util/RandomSource;");
            accessor(mv, "chunkGenerator", "Lnet/minecraft/world/level/chunk/ChunkGenerator;");
            mv.visitVarInsn(ALOAD, 3);
            mv.visitMethodInsn(INVOKESTATIC, "mod/Util", "check", "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;"
                    + "Ljava/lang/Object;)V", false);
        } else {
            mv.visitVarInsn(ALOAD, 1);
            mv.visitMethodInsn(INVOKESTATIC, "mod/Util", "check", "(Ljava/lang/Object;)V", false);
        }
        mv.visitVarInsn(ALOAD, 2);
        mv.visitMethodInsn(INVOKEVIRTUAL, CIR, "cancel", "()V", false);
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void accessor(MethodVisitor mv, String name, String type) {
        mv.visitVarInsn(ALOAD, 1);
        mv.visitMethodInsn(INVOKEVIRTUAL, CONTEXT, name, "()" + type, false);
    }

    private static List<String> varInsns(MethodNode method) {
        List<String> found = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof VarInsnNode var) found.add((var.getOpcode() == ALOAD ? "ALOAD " : "ASTORE ") + var.var);
        }
        return found;
    }

    private static MethodNode handler(ClassNode node) {
        return node.methods.stream().filter(m -> m.name.equals("noVines")).findFirst().orElseThrow();
    }

    private static AnnotationNode inject(MethodNode method) {
        return method.visibleAnnotations.stream().filter(a -> a.desc.endsWith("/Inject;")).findFirst().orElseThrow();
    }

    private static Object value(AnnotationNode annotation, String key) {
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (annotation.values.get(i).equals(key)) return annotation.values.get(i + 1);
        }
        return null;
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }
}
