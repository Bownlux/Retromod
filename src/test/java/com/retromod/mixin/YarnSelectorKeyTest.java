/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.RetromodTransformer;
import com.retromod.shim.fabric.Fabric_1_16_5_to_1_17;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** A Fabric mod's Yarn-named selector is a refmap key, so a newer mod keeps it while every shim up to the host is registered (#443). */
class YarnSelectorKeyTest {

    private static final String KEY = "Lnet/minecraft/entity/Entity;readCustomDataFromNbt(Lnet/minecraft/nbt/NbtCompound;)V";

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();

    @AfterEach
    void clear() {
        transformer.setModSourceVersion(null);
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("Cardinal Components 5's entity read keeps its refmap key in a mod built for 1.20.4")
    void newerModKeepsItsKey() {
        assertEquals(KEY, atTargetAfterTransform("1.20.4"),
                "a rewritten key misses the refmap, and the entity's components are never read back on load");
    }

    @Test
    @DisplayName("a mod built for 1.16.5 still gets the 1.16.5 class moves")
    void olderModKeepsTheMove() {
        assertEquals("Lnet/minecraft/world/entity/Entity;readCustomDataFromNbt(Lnet/minecraft/nbt/NbtCompound;)V",
                atTargetAfterTransform("1.16.5"));
    }

    private String atTargetAfterTransform(String sourceVersion) {
        transformer.clearRedirectsForTesting();
        new Fabric_1_16_5_to_1_17().registerRedirects(transformer);
        transformer.setModSourceVersion(sourceVersion);
        byte[] out = new MixinCompatibilityTransformer(transformer).transformMixinClass(entityMixin());
        ClassNode node = new ClassNode();
        new ClassReader(out).accept(node, 0);
        AnnotationNode inject = node.methods.stream().filter(m -> m.name.equals("fromTag")).findFirst().orElseThrow()
                .visibleAnnotations.get(0);
        AnnotationNode at = (AnnotationNode) ((List<?>) value(inject, "at")).get(0);
        return (String) value(at, "target");
    }

    /** CCA 5.4.0's MixinEntity read handler: an @Inject at the INVOKE of readCustomDataFromNbt in readNbt. */
    private static byte[] entityMixin() {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(V17, ACC_PUBLIC | ACC_ABSTRACT, "cca/MixinEntity", null, "java/lang/Object", null);
        AnnotationVisitor mixin = cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        AnnotationVisitor targets = mixin.visitArray("value");
        targets.visit(null, Type.getObjectType("net/minecraft/class_1297"));
        targets.visitEnd();
        mixin.visitEnd();
        MethodVisitor handler = cw.visitMethod(ACC_PRIVATE, "fromTag",
                "(Lnet/minecraft/class_2487;Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V", null, null);
        AnnotationVisitor inject = handler.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Inject;", true);
        AnnotationVisitor methods = inject.visitArray("method");
        methods.visit(null, "readNbt");
        methods.visitEnd();
        AnnotationVisitor ats = inject.visitArray("at");
        AnnotationVisitor at = ats.visitAnnotation(null, "Lorg/spongepowered/asm/mixin/injection/At;");
        at.visit("value", "INVOKE");
        at.visit("target", KEY);
        at.visitEnd();
        ats.visitEnd();
        inject.visitEnd();
        handler.visitCode();
        handler.visitInsn(RETURN);
        handler.visitMaxs(0, 3);
        handler.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static Object value(AnnotationNode annotation, String key) {
        List<Object> values = annotation.values;
        for (int i = 0; i < values.size(); i += 2) {
            if (key.equals(values.get(i))) return values.get(i + 1);
        }
        throw new AssertionError("no " + key + " on " + annotation.desc);
    }
}
