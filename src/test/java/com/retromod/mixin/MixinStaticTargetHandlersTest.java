/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.FuzzyMethodResolver;
import com.retromod.core.RetromodTransformer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An instance injector on a method 26.4 made static, as Carpet's redirect in Commands.performCommand is, still applies. */
class MixinStaticTargetHandlersTest {

    private static final String COMMANDS = "net/minecraft/commands/Commands";
    private static final String MIXIN = "carpet/mixins/Commands_customCommandsMixin";
    private static final String SETTINGS = "carpet/CarpetSettings";
    private static final String LOGGER = "org/slf4j/Logger";
    private static final String INJECTION = "Lorg/spongepowered/asm/mixin/injection/";
    private static final String PERFORM_264 = "(Lnet/minecraft/commands/CommandSourceStack;Lnet/minecraft/commands/ParseBox$Result;Ljava/lang/String;)V";

    @TempDir Path tempDir;
    private Path hostJar;
    private FuzzyMethodResolver host;

    @BeforeEach
    void indexHost() throws IOException {
        Path jar = tempDir.resolve("host.jar");
        hostJar = jar;
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            ClassWriter commands = new ClassWriter(0);
            commands.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, COMMANDS, null, "java/lang/Object", null);
            // 26.4's performCommand is static; performPrefixedCommand stayed an instance method.
            commands.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT, "performCommand", PERFORM_264, null, null).visitEnd();
            commands.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "performPrefixedCommand",
                    "(Lnet/minecraft/commands/CommandSourceStack;Ljava/lang/String;)V", null, null).visitEnd();
            commands.visitEnd();
            out.putNextEntry(new JarEntry(COMMANDS + ".class"));
            out.write(commands.toByteArray());
            out.closeEntry();
        }
        host = new FuzzyMethodResolver();
        host.indexJar(jar);
        assertTrue(host.isIndexed(), "the synthetic host jar must be indexed");
    }

    @Test
    @DisplayName("A public or protected handler made static becomes private, since Mixin refuses one that is not")
    void handlerMadeStaticBecomesPrivate() {
        for (int access : new int[] {Opcodes.ACC_PUBLIC, Opcodes.ACC_PROTECTED, 0}) {
            ClassNode node = node(carpetMixin("performCommand", false));
            node.methods.stream().filter(m -> m.name.equals("doesOutputCommandStackTrace")).findFirst().orElseThrow().access = access;
            ClassWriter writer = new ClassWriter(0);
            node.accept(writer);

            MethodNode handler = method(MixinStaticTargetHandlers.apply(writer.toByteArray(), host), "doesOutputCommandStackTrace");

            assertEquals(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, handler.access, "access " + access + " made static");
        }
    }

    @Test
    @DisplayName("Carpet's redirect that never reads this becomes static, and its logger moves to slot 0")
    void redirectBecomesStatic() throws Exception {
        byte[] repaired = MixinStaticTargetHandlers.apply(carpetMixin("performCommand", false), host);
        MethodNode handler = method(repaired, "doesOutputCommandStackTrace");
        assertTrue((handler.access & Opcodes.ACC_STATIC) != 0, "the handler must be static");
        LocalVariableNode logger = handler.localVariables.get(0);
        assertEquals("logger", logger.name);
        assertEquals(0, logger.index);
        assertEquals(1, handler.maxLocals);
        assertEquals("(L" + LOGGER + ";)Z", handler.desc, "the handler keeps its parameters, which a static target passes the same way");
        // Linking runs the JVM's verifier over the shifted locals and frames.
        assertEquals(1, linkedMethods(repaired));
    }

    @Test
    @DisplayName("A redirect that reads the mixin's instance is removed, so the rest of the mixin still applies")
    void handlerReadingThisIsRemoved() throws Exception {
        byte[] repaired = MixinStaticTargetHandlers.apply(carpetMixin("performCommand", true), host);
        ClassNode node = node(repaired);
        assertTrue(node.methods.stream().noneMatch(m -> m.name.equals("readsInstance")), "the handler that reads this must go");
        assertTrue(node.methods.stream().anyMatch(m -> m.name.equals("doesOutputCommandStackTrace")));
    }

    @Test
    @DisplayName("A handler on a target that is still an instance method is left exactly as it was")
    void instanceTargetIsUntouched() {
        byte[] mixin = carpetMixin("performPrefixedCommand", true);
        assertArrayEquals(mixin, MixinStaticTargetHandlers.apply(mixin, host));
    }

    @Test
    @DisplayName("A selector naming a descriptor the host no longer has is left to the other repairs")
    void staleDescriptorIsUntouched() {
        byte[] mixin = carpetMixin("performCommand(Lcom/mojang/brigadier/ParseResults;Ljava/lang/String;)V", false);
        assertArrayEquals(mixin, MixinStaticTargetHandlers.apply(mixin, host));
        assertNotEquals(0, mixin.length);
    }

    @Test
    @DisplayName("Through the post-remap repairs every path runs, Carpet's redirect on 26.4's static performCommand becomes static")
    void postRemapRepairsMakeTheRedirectStatic() throws Exception {
        RetromodTransformer transformer = transformerOn(hostJar);
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(transformer);
        byte[] repaired;
        // The jar's own CarpetSettings, which the handler reads, is there for the link check as a real jar's is.
        try (var jar = RetromodTransformer.getInstance().pushJarClassBytesProvider(Map.of(SETTINGS, settingsClass())::get)) {
            repaired = mixins.applyPostRemapRepairs(carpetMixin("performCommand", false));
        }
        MethodNode handler = method(repaired, "doesOutputCommandStackTrace");
        assertTrue((handler.access & Opcodes.ACC_STATIC) != 0, "the handler must be static after the full repair pipeline");
        assertEquals(1, linkedMethods(repaired));
    }

    @Test
    @DisplayName("Another injector that needs a match in a method the host lacks keeps the whole mixin as Mixin skipped it")
    void staleSiblingKeepsTheMixinAsItWas() {
        String old = "performCommand(Lcom/mojang/brigadier/ParseResults;Ljava/lang/String;)V";
        byte[] defaultRequire = carpetMixin("performCommand", false, cw -> inject(cw, old, null));
        assertArrayEquals(defaultRequire, MixinStaticTargetHandlers.apply(defaultRequire, host), "the config's default may require it");
        byte[] required = carpetMixin("performCommand", false, cw -> inject(cw, old, 1));
        assertArrayEquals(required, MixinStaticTargetHandlers.apply(required, host));
        // With require = 0, Mixin skips that injector alone, so the redirect is still repaired.
        byte[] optional = carpetMixin("performCommand", false, cw -> inject(cw, old, 0));
        assertTrue((method(MixinStaticTargetHandlers.apply(optional, host), "doesOutputCommandStackTrace").access
                & Opcodes.ACC_STATIC) != 0);
    }

    @Test
    @DisplayName("Code of the mixin that names a member the host lacks keeps the whole mixin as Mixin skipped it")
    void codeThatCannotLinkKeepsTheMixinAsItWas() throws Exception {
        MixinLinkCheck links = new MixinLinkCheck(host, Map.of(), Map.of(SETTINGS, settingsClass())::get);
        byte[] stale = carpetMixin("performCommand", false, cw -> {
            MethodVisitor helper = cw.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "helper", "()V", null, null);
            helper.visitCode();
            helper.visitMethodInsn(Opcodes.INVOKESTATIC, COMMANDS, "removedHelper", "()V", false);
            helper.visitInsn(Opcodes.RETURN);
            helper.visitMaxs(0, 0);
            helper.visitEnd();
        });
        assertArrayEquals(stale, MixinStaticTargetHandlers.apply(stale, host, links));
        // The same check passes the corpus shape, whose only other class is the mod's own settings.
        byte[] carpet = carpetMixin("performCommand", false);
        byte[] repaired = MixinStaticTargetHandlers.apply(carpet, host, links);
        assertTrue((method(repaired, "doesOutputCommandStackTrace").access & Opcodes.ACC_STATIC) != 0);
        assertEquals(1, linkedMethods(repaired));
    }

    @Test
    @DisplayName("A handler that picks a local of the target by index keeps the whole mixin, since every slot moved down one")
    void localByIndexKeepsTheMixinAsItWas() {
        byte[] modifyVariable = carpetMixin("performCommand", false, cw -> {
            MethodVisitor handler = cw.visitMethod(Opcodes.ACC_PRIVATE, "changeCommand", "(Ljava/lang/String;)Ljava/lang/String;", null, null);
            AnnotationVisitor annotation = handler.visitAnnotation(INJECTION + "ModifyVariable;", true);
            selectors(annotation, "performCommand");
            at(annotation, "HEAD", null);
            annotation.visit("index", 3);
            annotation.visitEnd();
            returnFirstArgument(handler, Opcodes.ARETURN);
        });
        assertArrayEquals(modifyVariable, MixinStaticTargetHandlers.apply(modifyVariable, host));
        byte[] sugarLocal = carpetMixin("performCommand", false, cw -> {
            MethodVisitor handler = cw.visitMethod(Opcodes.ACC_PRIVATE, "readLocal", "(ZLjava/lang/String;)Z", null, null);
            AnnotationVisitor annotation = handler.visitAnnotation("Lcom/llamalad7/mixinextras/injector/ModifyExpressionValue;", true);
            selectors(annotation, "performCommand");
            at(annotation, "INVOKE", "Lorg/slf4j/Logger;isDebugEnabled()Z");
            annotation.visitEnd();
            AnnotationVisitor local = handler.visitParameterAnnotation(1, "Lcom/llamalad7/mixinextras/sugar/Local;", false);
            local.visit("index", 3);
            local.visitEnd();
            returnFirstArgument(handler, Opcodes.IRETURN);
        });
        assertArrayEquals(sugarLocal, MixinStaticTargetHandlers.apply(sugarLocal, host));
    }

    @Test
    @DisplayName("A sibling whose argsOnly sugar the target no longer takes keeps the whole mixin, which would fail to apply")
    void siblingSugarTheTargetLostKeepsTheMixinAsItWas() {
        // Falling Leaves' shape on 26.4: a sibling reads an Identifier argument of a method that now takes a ResourceKey.
        byte[] lost = carpetMixin("performCommand", false, cw -> argumentReader(cw, "Lcom/mojang/brigadier/ParseResults;"));
        assertArrayEquals(lost, MixinStaticTargetHandlers.apply(lost, host));
        // performPrefixedCommand still takes its String, so the same sibling binds and the redirect is repaired.
        byte[] kept = carpetMixin("performCommand", false, cw -> argumentReader(cw, "Ljava/lang/String;"));
        assertEquals(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC,
                method(MixinStaticTargetHandlers.apply(kept, host), "doesOutputCommandStackTrace").access);
    }

    @Test
    @DisplayName("A sibling's argsOnly LocalRef is checked by the type it refers to")
    void siblingSugarRefIsCheckedByItsReferredType() {
        String ref = "Lcom/llamalad7/mixinextras/sugar/ref/LocalRef;";
        String refOf = "(ZLcom/llamalad7/mixinextras/sugar/ref/LocalRef<%s>;)Z";
        byte[] kept = carpetMixin("performCommand", false,
                cw -> argumentReader(cw, ref, refOf.formatted("Ljava/lang/String;")));
        assertEquals(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC,
                method(MixinStaticTargetHandlers.apply(kept, host), "doesOutputCommandStackTrace").access,
                "performPrefixedCommand takes the String the LocalRef refers to");

        byte[] lost = carpetMixin("performCommand", false,
                cw -> argumentReader(cw, ref, refOf.formatted("Lcom/mojang/brigadier/ParseResults;")));
        assertArrayEquals(lost, MixinStaticTargetHandlers.apply(lost, host));
        // A LocalIntRef refers to an int, which performPrefixedCommand does not take.
        byte[] intRef = carpetMixin("performCommand", false,
                cw -> argumentReader(cw, "Lcom/llamalad7/mixinextras/sugar/ref/LocalIntRef;", null));
        assertArrayEquals(intRef, MixinStaticTargetHandlers.apply(intRef, host));
    }

    // A @ModifyExpressionValue in performPrefixedCommand that takes one argument of the given type through @Local(argsOnly = true).
    private static void argumentReader(ClassWriter cw, String argument) {
        argumentReader(cw, argument, null);
    }

    private static void argumentReader(ClassWriter cw, String argument, String signature) {
        MethodVisitor handler = cw.visitMethod(Opcodes.ACC_PRIVATE, "readArgument", "(Z" + argument + ")Z", signature, null);
        AnnotationVisitor annotation = handler.visitAnnotation("Lcom/llamalad7/mixinextras/injector/ModifyExpressionValue;", true);
        selectors(annotation, "performPrefixedCommand");
        at(annotation, "INVOKE", "Lorg/slf4j/Logger;isDebugEnabled()Z");
        annotation.visitEnd();
        AnnotationVisitor local = handler.visitParameterAnnotation(1, "Lcom/llamalad7/mixinextras/sugar/Local;", false);
        local.visit("argsOnly", true);
        local.visitEnd();
        returnFirstArgument(handler, Opcodes.IRETURN);
    }

    // Commands_customCommandsMixin's @Redirect of Logger.isDebugEnabled() in performCommand, plus a handler that reads this.
    private static byte[] carpetMixin(String selector, boolean withInstanceReader) {
        return carpetMixin(selector, withInstanceReader, cw -> { });
    }

    private static byte[] carpetMixin(String selector, boolean withInstanceReader, Consumer<ClassWriter> more) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, MIXIN, null, "java/lang/Object", null);
        AnnotationVisitor mixin = cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        AnnotationVisitor targets = mixin.visitArray("value");
        targets.visit(null, Type.getObjectType(COMMANDS));
        targets.visitEnd();
        mixin.visitEnd();
        cw.visitField(Opcodes.ACC_PRIVATE, "flag", "Z", null, null).visitEnd();
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        MethodVisitor handler = cw.visitMethod(Opcodes.ACC_PRIVATE, "doesOutputCommandStackTrace", "(L" + LOGGER + ";)Z", null, null);
        redirect(handler, selector);
        Label start = new Label(), loggerCheck = new Label(), end = new Label();
        handler.visitCode();
        handler.visitLabel(start);
        handler.visitFieldInsn(Opcodes.GETSTATIC, SETTINGS, "superSecretSetting", "Z");
        handler.visitJumpInsn(Opcodes.IFEQ, loggerCheck);
        handler.visitInsn(Opcodes.ICONST_1);
        handler.visitInsn(Opcodes.IRETURN);
        handler.visitLabel(loggerCheck);
        handler.visitVarInsn(Opcodes.ALOAD, 1);
        handler.visitMethodInsn(Opcodes.INVOKEINTERFACE, LOGGER, "isDebugEnabled", "()Z", true);
        handler.visitInsn(Opcodes.IRETURN);
        handler.visitLabel(end);
        handler.visitLocalVariable("this", "L" + MIXIN + ";", null, start, end, 0);
        handler.visitLocalVariable("logger", "L" + LOGGER + ";", null, start, end, 1);
        handler.visitMaxs(0, 0);
        handler.visitEnd();

        if (withInstanceReader) {
            MethodVisitor reader = cw.visitMethod(Opcodes.ACC_PRIVATE, "readsInstance", "(L" + LOGGER + ";)Z", null, null);
            redirect(reader, selector);
            reader.visitCode();
            reader.visitVarInsn(Opcodes.ALOAD, 0);
            reader.visitFieldInsn(Opcodes.GETFIELD, MIXIN, "flag", "Z");
            reader.visitInsn(Opcodes.IRETURN);
            reader.visitMaxs(0, 0);
            reader.visitEnd();
        }
        more.accept(cw);
        cw.visitEnd();
        return cw.toByteArray();
    }

    // Carpet's onExecuteBegin shape: an @Inject at the head of the named method, with the given require or none.
    private static void inject(ClassWriter cw, String selector, Integer require) {
        MethodVisitor handler = cw.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "onExecuteBegin",
                "(Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V", null, null);
        AnnotationVisitor annotation = handler.visitAnnotation(INJECTION + "Inject;", true);
        selectors(annotation, selector);
        at(annotation, "HEAD", null);
        if (require != null) annotation.visit("require", require);
        annotation.visitEnd();
        handler.visitCode();
        handler.visitInsn(Opcodes.RETURN);
        handler.visitMaxs(0, 1);
        handler.visitEnd();
    }

    private static void selectors(AnnotationVisitor annotation, String selector) {
        AnnotationVisitor method = annotation.visitArray("method");
        method.visit(null, selector);
        method.visitEnd();
    }

    private static void at(AnnotationVisitor annotation, String point, String target) {
        AnnotationVisitor list = annotation.visitArray("at");
        AnnotationVisitor at = list.visitAnnotation(null, INJECTION + "At;");
        at.visit("value", point);
        if (target != null) at.visit("target", target);
        at.visitEnd();
        list.visitEnd();
    }

    private static void returnFirstArgument(MethodVisitor handler, int returnOpcode) {
        handler.visitCode();
        handler.visitVarInsn(returnOpcode == Opcodes.IRETURN ? Opcodes.ILOAD : Opcodes.ALOAD, 1);
        handler.visitInsn(returnOpcode);
        handler.visitMaxs(0, 0);
        handler.visitEnd();
    }

    private static void redirect(MethodVisitor handler, String selector) {
        AnnotationVisitor redirect = handler.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Redirect;", true);
        AnnotationVisitor method = redirect.visitArray("method");
        method.visit(null, selector);
        method.visitEnd();
        AnnotationVisitor at = redirect.visitAnnotation("at", "Lorg/spongepowered/asm/mixin/injection/At;");
        at.visit("value", "INVOKE");
        at.visit("target", "Lorg/slf4j/Logger;isDebugEnabled()Z");
        at.visit("remap", false);
        at.visitEnd();
        redirect.visit("require", 0);
        redirect.visitEnd();
    }

    // A stand-in for Carpet's settings class, which the handler reads.
    private static byte[] settingsClass() {
        ClassWriter settings = new ClassWriter(0);
        settings.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, SETTINGS, null, "java/lang/Object", null);
        settings.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "superSecretSetting", "Z", null, null).visitEnd();
        settings.visitEnd();
        return settings.toByteArray();
    }

    private static RetromodTransformer transformerOn(Path jar) throws Exception {
        java.lang.reflect.Constructor<RetromodTransformer> constructor = RetromodTransformer.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        RetromodTransformer transformer = constructor.newInstance();
        transformer.initFuzzyResolver(jar);
        return transformer;
    }

    /** Loads the class with a stand-in for CarpetSettings and links it, which verifies every method; answers how many methods it declares. */
    private static int linkedMethods(byte[] mixin) throws Exception {
        Map<String, byte[]> classes = Map.of(MIXIN.replace('/', '.'), mixin, SETTINGS.replace('/', '.'), settingsClass());
        ClassLoader loader = new ClassLoader(MixinStaticTargetHandlersTest.class.getClassLoader()) {
            @Override protected Class<?> findClass(String name) throws ClassNotFoundException {
                byte[] bytes = classes.get(name);
                if (bytes == null) throw new ClassNotFoundException(name);
                return defineClass(name, bytes, 0, bytes.length);
            }
        };
        return Class.forName(MIXIN.replace('/', '.'), false, loader).getDeclaredMethods().length;
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(byte[] bytes, String name) {
        List<MethodNode> methods = node(bytes).methods;
        return methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
    }
}
