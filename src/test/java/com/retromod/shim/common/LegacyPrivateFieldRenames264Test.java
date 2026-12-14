/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.mixin.MixinCompatibilityTransformer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** A 26.3 mod's shadow or accessor of a private field 26.4 renamed binds the renamed field. */
class LegacyPrivateFieldRenames264Test {

    private static final String HUD = "net/minecraft/client/gui/Hud";
    private static final String RANDOM = "Lnet/minecraft/util/RandomSource;";
    private static final String LOGIN = "net/minecraft/server/network/ServerLoginPacketListenerImpl";
    private static final String PROFILE = "Lcom/mojang/authlib/GameProfile;";
    private static final String HUD_ACCESSOR = "com/example/mixin/HudAccessor";
    private static final String LOGIN_MIXIN = "com/example/mixin/LoginMixin";
    private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String ACCESSOR = "Lorg/spongepowered/asm/mixin/gen/Accessor;";

    @Test
    @DisplayName("UKUS Armor HUD's getRandom accessor binds 26.4's healthExtractionRandom instead of answering null")
    void hudRandomAccessorBindsTheRenamedField() {
        ClassNode out = read(new MixinCompatibilityTransformer(transformer264()).transformMixinClass(hudAccessor()));

        AnnotationNode accessor = annotation(method(out, "getRandom"), ACCESSOR);
        assertEquals(List.of("value", "healthExtractionRandom"), accessor.values,
                "the name Mixin would infer, random, is gone on 26.4, so the accessor names the field outright");
    }

    @Test
    @DisplayName("Silk's login mixin shadows 26.4's resolvedUserProfile, so the shadow gate no longer disables it")
    void loginShadowAndItsReadFollowTheRename() {
        ClassNode out = read(new MixinCompatibilityTransformer(transformer264()).transformMixinClass(loginMixin()));

        assertTrue(out.fields.stream().anyMatch(f -> f.name.equals("resolvedUserProfile") && f.desc.equals(PROFILE)));
        assertTrue(out.fields.stream().noneMatch(f -> f.name.equals("authenticatedProfile")));
        assertEquals("resolvedUserProfile", firstField(method(out, "onQuit")), "the handler reads the renamed shadow");
    }

    @Test
    @DisplayName("Without the 26.4 step, as on a 26.3 host, both mixins stay as written")
    void olderHostKeepsTheNames() {
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(transformer(false));

        ClassNode accessor = read(mixins.transformMixinClass(hudAccessor()));
        ClassNode login = read(mixins.transformMixinClass(loginMixin()));

        assertNull(annotation(method(accessor, "getRandom"), ACCESSOR).values);
        assertTrue(login.fields.stream().anyMatch(f -> f.name.equals("authenticatedProfile")));
    }

    private static RetromodTransformer transformer264() {
        return transformer(true);
    }

    /** A transformer for a 26.3 mod, with the 26.3 to 26.4 step registered when {@code host264}. */
    private static RetromodTransformer transformer(boolean host264) {
        try {
            java.lang.reflect.Constructor<RetromodTransformer> constructor = RetromodTransformer.class.getDeclaredConstructor();
            constructor.setAccessible(true);
            RetromodTransformer transformer = constructor.newInstance();
            // The 26.3 to 26.4 step a 26.3 mod takes, as every loader's shim registers it.
            if (host264) Mc26_3To26_4CoreMoves.register(transformer);
            transformer.setModSourceVersion("26.3");
            return transformer;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** UKUS Armor HUD's accessor: a getter whose name gives the field, with no value. */
    private static byte[] hudAccessor() {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE, HUD_ACCESSOR, null,
                "java/lang/Object", null);
        mixinAnnotation(cw, HUD);
        MethodVisitor getter = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "getRandom", "()" + RANDOM, null, null);
        getter.visitAnnotation(ACCESSOR, true).visitEnd();
        getter.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** Silk's login mixin: a profile shadow read by a hook on disconnect. */
    private static byte[] loginMixin() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, LOGIN_MIXIN, null, "java/lang/Object", null);
        mixinAnnotation(cw, LOGIN);
        FieldVisitor field = cw.visitField(Opcodes.ACC_PRIVATE, "authenticatedProfile", PROFILE, null, null);
        field.visitAnnotation("Lorg/spongepowered/asm/mixin/Shadow;", true).visitEnd();
        field.visitEnd();
        MethodVisitor hook = cw.visitMethod(Opcodes.ACC_PRIVATE, "onQuit", "()" + PROFILE, null, null);
        hook.visitCode();
        hook.visitVarInsn(Opcodes.ALOAD, 0);
        hook.visitFieldInsn(Opcodes.GETFIELD, LOGIN_MIXIN, "authenticatedProfile", PROFILE);
        hook.visitInsn(Opcodes.ARETURN);
        hook.visitMaxs(0, 0);
        hook.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void mixinAnnotation(ClassWriter cw, String target) {
        AnnotationVisitor mixin = cw.visitAnnotation(MIXIN, false);
        AnnotationVisitor value = mixin.visitArray("value");
        value.visit(null, Type.getObjectType(target));
        value.visitEnd();
        mixin.visitEnd();
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow(() -> new AssertionError("no " + name));
    }

    private static AnnotationNode annotation(MethodNode method, String desc) {
        return method.visibleAnnotations.stream().filter(a -> a.desc.equals(desc)).findFirst()
                .orElseThrow(() -> new AssertionError("no " + desc + " on " + method.name));
    }

    private static String firstField(MethodNode method) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof FieldInsnNode access) return access.name;
        }
        return null;
    }
}
