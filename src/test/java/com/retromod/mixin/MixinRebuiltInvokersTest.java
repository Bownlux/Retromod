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
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** An old invoker of a method 26.4 replaced with another shape calls the replacement and converts its result back. */
class MixinRebuiltInvokersTest {

    private static final String BEHAVIOUR = "net/minecraft/world/level/block/state/BlockBehaviour";
    private static final String STATE = "Lnet/minecraft/world/level/block/state/BlockState;";
    private static final String LEGACY_SOUND = "Lcom/retromod/legacyapi/minecraft/world/level/block/LegacySoundType;";
    private static final String ACCESSOR = "com/example/mixin/BlockBehaviourAccess";

    @TempDir
    Path dir;

    @Test
    @DisplayName("Snow! Real Magic's getSoundType invoker on 26.4 calls getSounds and turns the sound set into the old sound type")
    void soundTypeInvokerCallsGetSounds() throws Exception {
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(transformer(true));

        ClassNode out = read(mixins.fallBackMissingAccessors(accessor()));

        MethodNode old = method(out, "callGetSoundType");
        assertTrue((old.access & Opcodes.ACC_ABSTRACT) == 0 && (old.access & Opcodes.ACC_SYNTHETIC) != 0,
                "the old invoker becomes a body Mixin leaves out of the accessor check");
        List<String> calls = new ArrayList<>();
        for (AbstractInsnNode insn : old.instructions) {
            if (insn instanceof MethodInsnNode call) calls.add(call.name);
        }
        assertEquals(List.of("retromod$getSounds$BlockBehaviourAccess", "fromSounds"), calls);
        MethodNode added = method(out, "retromod$getSounds$BlockBehaviourAccess");
        assertEquals("(" + STATE + ")Ljava/util/Optional;", added.desc);
        assertEquals(List.of("value", "getSounds"), invoker(added).values, "the new invoker binds 26.4's protected getSounds");
    }

    @Test
    @DisplayName("Merged into BlockBehaviour as Mixin merges it, the rebuilt invoker links and returns the converted sound type")
    void mergedBodyLinksInTheTarget() throws Exception {
        ClassNode accessor = read(new MixinCompatibilityTransformer(transformer(true)).fallBackMissingAccessors(accessor()));

        // Mixin copies a public synthetic method into the target and points calls on the mixin at the target, keeping
        // each call's opcode; it also generates the new invoker there.
        MethodNode merged = copy(method(accessor, "callGetSoundType"));
        for (AbstractInsnNode insn : merged.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(ACCESSOR)) call.owner = BEHAVIOUR;
        }
        Map<String, byte[]> classes = new HashMap<>();
        classes.put(ACCESSOR, write(accessor));
        classes.put(BEHAVIOUR, mergedTarget(merged));
        classes.put(STATE_CLASS, emptyClass(STATE_CLASS, null));
        classes.put(LEGACY_SOUND_CLASS, emptyClass(LEGACY_SOUND_CLASS, null));
        classes.put(CONVERTER, converter());
        ClassLoader loader = new DefinedFirst(classes);

        Object behaviour = loader.loadClass(dotted(BEHAVIOUR)).getConstructor().newInstance();
        Object state = loader.loadClass(dotted(STATE_CLASS)).getConstructor().newInstance();
        java.lang.reflect.Method call = loader.loadClass(dotted(ACCESSOR)).getMethod("callGetSoundType", state.getClass());
        Object sound = call.invoke(behaviour, state);

        assertEquals(dotted(LEGACY_SOUND_CLASS), sound.getClass().getName(),
                "an interface call on the merged copy would throw IncompatibleClassChangeError here");
    }

    @Test
    @DisplayName("On 26.3, where getSoundType still exists, the invoker stays as written")
    void olderHostIsLeftAlone() throws Exception {
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(transformer(false));
        byte[] original = accessor();
        assertSame(original, mixins.fallBackMissingAccessors(original));
    }

    private RetromodTransformer transformer(boolean host264) throws Exception {
        java.lang.reflect.Constructor<RetromodTransformer> constructor = RetromodTransformer.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        RetromodTransformer transformer = constructor.newInstance();
        transformer.initFuzzyResolver(hostJar(host264));
        transformer.setModSourceVersion("26.3");
        return transformer;
    }

    private Path hostJar(boolean host264) throws Exception {
        Path jar = dir.resolve(host264 ? "client-26.4.jar" : "client-26.3.jar");
        ClassWriter behaviour = new ClassWriter(0);
        behaviour.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, BEHAVIOUR, null, "java/lang/Object", null);
        if (host264) {
            behaviour.visitMethod(Opcodes.ACC_PROTECTED, "getSounds", "(" + STATE + ")Ljava/util/Optional;", null, null).visitEnd();
        } else {
            behaviour.visitMethod(Opcodes.ACC_PROTECTED, "getSoundType", "(" + STATE + ")Lnet/minecraft/world/level/block/SoundType;",
                    null, null).visitEnd();
        }
        behaviour.visitEnd();
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new JarEntry(BEHAVIOUR + ".class"));
            out.write(behaviour.toByteArray());
            out.closeEntry();
        }
        return jar;
    }

    /** The accessor interface as Retromod's 26.4 class pass leaves it: SoundType is already the stand-in. */
    private static byte[] accessor() {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE, ACCESSOR, null, "java/lang/Object", null);
        AnnotationVisitor mixin = cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        AnnotationVisitor value = mixin.visitArray("value");
        value.visit(null, Type.getObjectType(BEHAVIOUR));
        value.visitEnd();
        mixin.visitEnd();
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "callGetSoundType", "(" + STATE + ")" + LEGACY_SOUND,
                null, null);
        mv.visitAnnotation("Lorg/spongepowered/asm/mixin/gen/Invoker;", true).visitEnd();
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static final String STATE_CLASS = "net/minecraft/world/level/block/state/BlockState";
    private static final String LEGACY_SOUND_CLASS = "com/retromod/legacyapi/minecraft/world/level/block/LegacySoundType";
    private static final String CONVERTER = "com/retromod/legacyapi/minecraft/world/level/block/LegacySoundTypes264";

    /** BlockBehaviour after Mixin applied the accessor: its getSounds, the generated invoker and the merged body. */
    private static byte[] mergedTarget(MethodNode merged) {
        ClassNode target = new ClassNode();
        target.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, BEHAVIOUR, null, "java/lang/Object", new String[] {ACCESSOR});
        MethodVisitor init = target.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(1, 1);
        MethodVisitor sounds = target.visitMethod(Opcodes.ACC_PROTECTED, "getSounds", "(" + STATE + ")Ljava/util/Optional;", null, null);
        sounds.visitLdcInsn("block.stone");
        sounds.visitMethodInsn(Opcodes.INVOKESTATIC, "java/util/Optional", "of", "(Ljava/lang/Object;)Ljava/util/Optional;", false);
        sounds.visitInsn(Opcodes.ARETURN);
        sounds.visitMaxs(1, 2);
        MethodVisitor invoker = target.visitMethod(Opcodes.ACC_PUBLIC, "retromod$getSounds$BlockBehaviourAccess",
                "(" + STATE + ")Ljava/util/Optional;", null, null);
        invoker.visitVarInsn(Opcodes.ALOAD, 0);
        invoker.visitVarInsn(Opcodes.ALOAD, 1);
        invoker.visitMethodInsn(Opcodes.INVOKEVIRTUAL, BEHAVIOUR, "getSounds", "(" + STATE + ")Ljava/util/Optional;", false);
        invoker.visitInsn(Opcodes.ARETURN);
        invoker.visitMaxs(2, 2);
        target.methods.add(merged);
        return write(target);
    }

    /** A stand-in for the rebuilt converter: any sound set key becomes a new LegacySoundType. */
    private static byte[] converter() {
        ClassNode node = new ClassNode();
        node.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, CONVERTER, null, "java/lang/Object", null);
        MethodVisitor from = node.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "fromSounds",
                "(Ljava/util/Optional;)" + LEGACY_SOUND, null, null);
        from.visitTypeInsn(Opcodes.NEW, LEGACY_SOUND_CLASS);
        from.visitInsn(Opcodes.DUP);
        from.visitMethodInsn(Opcodes.INVOKESPECIAL, LEGACY_SOUND_CLASS, "<init>", "()V", false);
        from.visitInsn(Opcodes.ARETURN);
        from.visitMaxs(2, 1);
        return write(node);
    }

    private static byte[] emptyClass(String name, String[] interfaces) {
        ClassNode node = new ClassNode();
        node.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", interfaces);
        MethodVisitor init = node.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(1, 1);
        return write(node);
    }

    private static MethodNode copy(MethodNode method) {
        MethodNode copy = new MethodNode(method.access, method.name, method.desc, method.signature, null);
        method.accept(copy);
        return copy;
    }

    private static byte[] write(ClassNode node) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    private static String dotted(String internal) {
        return internal.replace('/', '.');
    }

    /** Defines the given classes itself, before asking its parent, so the stand-ins win over anything on the test path. */
    private static final class DefinedFirst extends ClassLoader {
        private final Map<String, byte[]> classes;

        DefinedFirst(Map<String, byte[]> classes) {
            super(DefinedFirst.class.getClassLoader());
            this.classes = classes;
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                Class<?> loaded = findLoadedClass(name);
                byte[] bytes = classes.get(name.replace('.', '/'));
                if (loaded == null && bytes != null) loaded = defineClass(name, bytes, 0, bytes.length);
                if (loaded == null) return super.loadClass(name, resolve);
                if (resolve) resolveClass(loaded);
                return loaded;
            }
        }
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow(() -> new AssertionError("no " + name));
    }

    private static AnnotationNode invoker(MethodNode method) {
        for (List<AnnotationNode> list : java.util.Arrays.asList(method.visibleAnnotations, method.invisibleAnnotations)) {
            if (list == null) continue;
            for (AnnotationNode annotation : list) {
                if (annotation.desc.equals("Lorg/spongepowered/asm/mixin/gen/Invoker;")) return annotation;
            }
        }
        throw new AssertionError("no @Invoker on " + method.name);
    }
}
