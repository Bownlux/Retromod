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
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** An old command registration hook on the Commands constructor moves onto 26.4's static registerVanillaCommands. */
class MixinCommandsRetargetTest {

    private static final String COMMANDS = "net/minecraft/commands/Commands";
    private static final String DISPATCHER = "Lcom/mojang/brigadier/CommandDispatcher;";
    private static final String SELECTION = "Lnet/minecraft/commands/Commands$CommandSelection;";
    private static final String CONTEXT = "Lnet/minecraft/commands/CommandBuildContext;";
    private static final String CALLBACK = "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;";
    private static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String MIXIN = "com/example/mixin/CommandsMixin";
    private static final String SET_CONSUMER = "Lcom/mojang/brigadier/CommandDispatcher;setConsumer(Lcom/mojang/brigadier/ResultConsumer;)V";

    @TempDir
    Path dir;

    @Test
    @DisplayName("Carpet's and Alternate Current's hooks on 26.4: static handlers of registerVanillaCommands that get the dispatcher")
    void hooksMoveOntoTheStaticRegistration() throws Exception {
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(transformer(true));

        ClassNode out = read(mixins.applyPostRemapRepairs(commandsMixin()));

        assertTrue(out.fields.stream().noneMatch(f -> f.name.equals("dispatcher")), "26.4's Commands keeps no dispatcher to shadow");
        for (String name : List.of("mod$atReturn", "mod$beforeConsumer", "mod$callbackOnly")) {
            MethodNode hook = method(out, name);
            assertNotEquals(0, hook.access & Opcodes.ACC_STATIC, name + " targets a static method now");
            assertEquals("(" + DISPATCHER + SELECTION + CONTEXT + CALLBACK + ")V", hook.desc);
            assertEquals(List.of("registerVanillaCommands(" + DISPATCHER + SELECTION + CONTEXT + ")V"), selector(hook));
            assertTrue(passesSlotZeroToRegistrar(hook), name + " hands the dispatcher argument to the mod's registration");
        }
        verify(out);
    }

    @Test
    @DisplayName("A public hook that moves onto the static registration becomes private, since Mixin refuses one that is not")
    void publicHookBecomesPrivate() throws Exception {
        ClassNode mixin = read(commandsMixin());
        method(mixin, "mod$atReturn").access = Opcodes.ACC_PUBLIC;
        ClassWriter writer = new ClassWriter(0);
        mixin.accept(writer);

        ClassNode out = read(new MixinCompatibilityTransformer(transformer(true)).applyPostRemapRepairs(writer.toByteArray()));

        assertEquals(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, method(out, "mod$atReturn").access);
    }

    @Test
    @DisplayName("On 26.3, where the constructor and the dispatcher field remain, the mixin stays as written")
    void olderHostIsLeftAlone() throws Exception {
        byte[] original = commandsMixin();
        assertSame(original, MixinCommandsRetarget.apply(original, transformer(false).getFuzzyResolver(), null));
    }

    @Test
    @DisplayName("A hook that uses this for more than the dispatcher is left alone, with the whole mixin")
    void hookThatUsesThisIsDeclined() throws Exception {
        ClassWriter cw = mixinWriter();
        MethodVisitor mv = hook(cw, "mod$usesThis", "(" + SELECTION + CONTEXT + CALLBACK + ")V", "RETURN", null);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Object", "hashCode", "()I", false);
        mv.visitInsn(Opcodes.POP);
        end(mv);
        byte[] bytes = finish(cw);

        assertSame(bytes, MixinCommandsRetarget.apply(bytes, transformer(true).getFuzzyResolver(), null));
    }

    private RetromodTransformer transformer(boolean host264) throws Exception {
        java.lang.reflect.Constructor<RetromodTransformer> constructor = RetromodTransformer.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        RetromodTransformer transformer = constructor.newInstance();
        Path jar = dir.resolve(host264 ? "client-26.4.jar" : "client-26.3.jar");
        ClassWriter commands = new ClassWriter(0);
        commands.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, COMMANDS, null, "java/lang/Object", null);
        if (host264) {
            commands.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljava/util/function/Consumer;)V", null, null).visitEnd();
            commands.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "registerVanillaCommands",
                    "(" + DISPATCHER + SELECTION + CONTEXT + ")V", null, null).visitEnd();
        } else {
            commands.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "dispatcher", DISPATCHER, null, null).visitEnd();
            commands.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(" + SELECTION + CONTEXT + ")V", null, null).visitEnd();
        }
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            byte[] bytes = finish(commands);
            out.putNextEntry(new JarEntry(COMMANDS + ".class"));
            out.write(bytes);
            out.closeEntry();
        }
        transformer.initFuzzyResolver(jar);
        return transformer;
    }

    /** Three 26.3 hooks: at the constructor's return, before it sets the result consumer, and one taking only the callback. */
    private static byte[] commandsMixin() {
        ClassWriter cw = mixinWriter();
        FieldVisitor field = cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "dispatcher", DISPATCHER, null, null);
        field.visitAnnotation("Lorg/spongepowered/asm/mixin/Shadow;", false).visitEnd();
        field.visitEnd();
        register(hook(cw, "mod$atReturn", "(" + SELECTION + CONTEXT + CALLBACK + ")V", "RETURN", null));
        register(hook(cw, "mod$beforeConsumer", "(" + SELECTION + CONTEXT + CALLBACK + ")V", "INVOKE", SET_CONSUMER));
        register(hook(cw, "mod$callbackOnly", "(" + CALLBACK + ")V", "RETURN", null));
        return finish(cw);
    }

    private static void register(MethodVisitor mv) {
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, MIXIN, "dispatcher", DISPATCHER);
        // A JDK call stands in for the mod's registration; the link check cannot read a mod class here.
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/util/Objects", "requireNonNull", "(Ljava/lang/Object;)Ljava/lang/Object;", false);
        mv.visitInsn(Opcodes.POP);
        end(mv);
    }

    private static ClassWriter mixinWriter() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, MIXIN, null, "java/lang/Object", null);
        AnnotationVisitor mixin = cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        AnnotationVisitor value = mixin.visitArray("value");
        value.visit(null, Type.getObjectType(COMMANDS));
        value.visitEnd();
        mixin.visitEnd();
        return cw;
    }

    private static MethodVisitor hook(ClassWriter cw, String name, String desc, String point, String target) {
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, name, desc, null, null);
        AnnotationVisitor inject = mv.visitAnnotation(INJECT, false);
        AnnotationVisitor method = inject.visitArray("method");
        method.visit(null, "<init>");
        method.visitEnd();
        AnnotationVisitor ats = inject.visitArray("at");
        AnnotationVisitor at = ats.visitAnnotation(null, "Lorg/spongepowered/asm/mixin/injection/At;");
        at.visit("value", point);
        if (target != null) {
            at.visit("target", target);
            at.visitEnum("shift", "Lorg/spongepowered/asm/mixin/injection/At$Shift;", "BEFORE");
        }
        at.visitEnd();
        ats.visitEnd();
        inject.visitEnd();
        mv.visitCode();
        return mv;
    }

    private static void end(MethodVisitor mv) {
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static byte[] finish(ClassWriter cw) {
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow(() -> new AssertionError("no " + name));
    }

    @SuppressWarnings("unchecked")
    private static List<String> selector(MethodNode hook) {
        for (AnnotationNode annotation : hook.invisibleAnnotations) {
            if (!annotation.desc.equals(INJECT)) continue;
            for (int i = 0; i < annotation.values.size(); i += 2) {
                if (annotation.values.get(i).equals("method")) return (List<String>) annotation.values.get(i + 1);
            }
        }
        return null;
    }

    private static boolean passesSlotZeroToRegistrar(MethodNode hook) {
        for (AbstractInsnNode insn : hook.instructions) {
            if (insn instanceof FieldInsnNode) return false;
            if (insn instanceof VarInsnNode var && var.getOpcode() == Opcodes.ALOAD && var.var == 0) return true;
        }
        return false;
    }

    private static void verify(ClassNode node) throws Exception {
        for (MethodNode method : node.methods) {
            if ((method.access & Opcodes.ACC_ABSTRACT) == 0) new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
        }
    }
}
