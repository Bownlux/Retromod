/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.FuzzyMethodResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ViaFabricPlus's redirect of the client's command check moves onto 26.4's suggestion box and stays as it was on 26.3. */
class MixinCommandCheckRetargetTest {

    private static final String LISTENER = MixinCommandCheckRetarget.LISTENER;
    private static final String COMMON = "net/minecraft/client/multiplayer/ClientCommonPacketListenerImpl";
    private static final String OLD = MixinCommandCheckRetarget.OLD_RESULT;
    private static final String NEW = MixinCommandCheckRetarget.NEW_RESULT;
    private static final String BOX = MixinCommandCheckRetarget.BOX;
    private static final String CLIENT_CONTEXT = MixinCommandCheckRetarget.CLIENT_CONTEXT;
    private static final String MIXIN = "com/viaversion/viafabricplus/injection/mixin/features/v1_21_5/MixinClientPacketListener";
    private static final String REDIRECT = "Lorg/spongepowered/asm/mixin/injection/Redirect;";

    @TempDir
    Path tempDir;

    @Test
    void redirectAndShadowFollowTheCheckToTheBoxOn264() throws Exception {
        ClassNode mixin = read(MixinCommandCheckRetarget.apply(viaFabricPlusMixin(true), host264()));

        MethodNode handler = method(mixin, "dontOpenConfirmationScreens");
        assertEquals("(L" + BOX + ";Ljava/lang/String;L" + MixinCommandCheckRetarget.CONTEXT + ";L"
                + MixinCommandCheckRetarget.CONTEXT + ";)L" + NEW + ";", handler.desc);
        assertEquals(MixinCommandCheckRetarget.NEW_POINT, value(point(handler), "target"));
        // The command keeps slot 2 and the handler's own result local moves past the two contexts.
        assertTrue(loads(handler, 2));
        assertTrue(handler.instructions.toArray().length > 0 && stores(handler, 5), "the old slot 3 local moved to 5");
        assertFalse(stores(handler, 3));
        // The enum constants the handler compares against are the box's.
        assertTrue(readsConstantOf(handler, NEW));

        MethodNode check = method(mixin, "verifyCommand");
        assertNull(MixinMaterialRuleRepair.annotation(check, "Lorg/spongepowered/asm/mixin/Shadow;"));
        assertNotNull(MixinMaterialRuleRepair.annotation(check, "Lorg/spongepowered/asm/mixin/Unique;"));
        assertEquals(0, check.access & Opcodes.ACC_ABSTRACT);
        assertTrue(calls(check, BOX, "verifyCommand"));
        for (String provider : MixinCommandCheckRetarget.PROVIDERS) {
            FieldNode field = field(mixin, provider);
            assertEquals("L" + CLIENT_CONTEXT + ";", field.desc);
            assertNotNull(annotation(field.visibleAnnotations, "Lorg/spongepowered/asm/mixin/Final;"));
        }
        for (MethodNode method : mixin.methods) {
            if (method.instructions.size() > 0) new Analyzer<>(new BasicVerifier()).analyze(mixin.name, method);
        }
    }

    @Test
    void aRedirectWhosePointIsOneAnnotationMovesToo() throws Exception {
        ClassNode mixin = read(MixinCommandCheckRetarget.apply(viaFabricPlusMixin(false), host264()));

        AnnotationNode redirect = MixinMaterialRuleRepair.annotation(method(mixin, "dontOpenConfirmationScreens"), REDIRECT);
        AnnotationNode at = (AnnotationNode) value(redirect, "at");
        assertEquals(MixinCommandCheckRetarget.NEW_POINT, value(at, "target"), "javac writes a single point this way");
        assertTrue(method(mixin, "dontOpenConfirmationScreens").desc.startsWith("(L" + BOX + ";"));
    }

    @Test
    void thePostRemapPipelineMovesItOnTheIndexedHost() throws Exception {
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(transformerFor(jar264()));
        ClassNode out = read(mixins.applyPostRemapRepairs(viaFabricPlusMixin(true)));

        assertEquals(List.of(LISTENER), MixinMaterialRuleRepair.targets(out), "the mixin stays on the listener, which 26.4 keeps");
        assertEquals(MixinCommandCheckRetarget.NEW_POINT, value(point(method(out, "dontOpenConfirmationScreens")), "target"));
    }

    @Test
    void leavesTheMixinAloneOn263() throws Exception {
        byte[] in = viaFabricPlusMixin(true);
        assertSame(in, MixinCommandCheckRetarget.apply(in, host263()));
    }

    // ---- stand-ins ---------------------------------------------------------------------------

    /** ViaFabricPlus 5.1.4's 1.21.5 redirect of the command check, whose shipped jar stores its point as a list of one. */
    private static byte[] viaFabricPlusMixin(boolean pointAsList) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS) {
            @Override
            protected String getCommonSuperClass(String first, String second) {
                return "java/lang/Object";
            }
        };
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_SUPER, MIXIN, null, "java/lang/Object", null);
        AnnotationVisitor mixin = cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        AnnotationVisitor targets = mixin.visitArray("value");
        targets.visit(null, Type.getObjectType(LISTENER));
        targets.visitEnd();
        mixin.visitEnd();
        cw.visitInnerClass(OLD, LISTENER, "CommandCheckResult", Opcodes.ACC_STATIC | Opcodes.ACC_FINAL | Opcodes.ACC_ENUM);

        String check = "(Ljava/lang/String;)L" + OLD + ";";
        MethodVisitor shadow = cw.visitMethod(Opcodes.ACC_PROTECTED | Opcodes.ACC_ABSTRACT, "verifyCommand", check, null, null);
        shadow.visitAnnotation("Lorg/spongepowered/asm/mixin/Shadow;", true).visitEnd();
        shadow.visitEnd();

        MethodVisitor handler = cw.visitMethod(Opcodes.ACC_PRIVATE, "dontOpenConfirmationScreens",
                "(L" + LISTENER + ";Ljava/lang/String;)L" + OLD + ";", null, null);
        AnnotationVisitor redirect = handler.visitAnnotation(REDIRECT, true);
        AnnotationVisitor method = redirect.visitArray("method");
        method.visit(null, "sendUnattendedCommand");
        method.visitEnd();
        AnnotationVisitor points = pointAsList ? redirect.visitArray("at") : null;
        AnnotationVisitor at = pointAsList ? points.visitAnnotation(null, "Lorg/spongepowered/asm/mixin/injection/At;")
                : redirect.visitAnnotation("at", "Lorg/spongepowered/asm/mixin/injection/At;");
        at.visit("value", "INVOKE");
        at.visit("target", "L" + LISTENER + ";verifyCommand" + check);
        at.visitEnd();
        if (points != null) points.visitEnd();
        redirect.visitEnd();
        Label issues = new Label();
        Label done = new Label();
        handler.visitVarInsn(Opcodes.ALOAD, 0);
        handler.visitVarInsn(Opcodes.ALOAD, 2);
        handler.visitMethodInsn(Opcodes.INVOKEVIRTUAL, MIXIN, "verifyCommand", check, false);
        handler.visitVarInsn(Opcodes.ASTORE, 3);
        handler.visitVarInsn(Opcodes.ALOAD, 3);
        handler.visitFieldInsn(Opcodes.GETSTATIC, OLD, "PARSE_ERRORS", "L" + OLD + ";");
        handler.visitJumpInsn(Opcodes.IF_ACMPNE, issues);
        handler.visitFieldInsn(Opcodes.GETSTATIC, OLD, "NO_ISSUES", "L" + OLD + ";");
        handler.visitJumpInsn(Opcodes.GOTO, done);
        handler.visitLabel(issues);
        handler.visitVarInsn(Opcodes.ALOAD, 3);
        handler.visitLabel(done);
        handler.visitInsn(Opcodes.ARETURN);
        handler.visitMaxs(0, 0);
        handler.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** 26.4: the box checks commands with the listener's two suggestion contexts. */
    private Path jar264() throws IOException {
        ClassWriter common = classWriter(COMMON, "java/lang/Object");
        common.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_NATIVE, "commandSuggestions", "()L" + BOX + ";", null, null).visitEnd();
        ClassWriter listener = classWriter(LISTENER, COMMON);
        for (String provider : MixinCommandCheckRetarget.PROVIDERS) {
            listener.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, provider, "L" + CLIENT_CONTEXT + ";", null, null).visitEnd();
        }
        ClassWriter box = classWriter(BOX, "java/lang/Object");
        box.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_NATIVE, "verifyCommand", MixinCommandCheckRetarget.BOX_CHECK, null, null).visitEnd();
        return writeJar("host264.jar", common, listener, box, classWriter(NEW, "java/lang/Enum"));
    }

    /** 26.3: the listener checks commands itself. */
    private FuzzyMethodResolver host263() throws IOException {
        ClassWriter listener = classWriter(LISTENER, "java/lang/Object");
        listener.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_NATIVE, "verifyCommand", "(Ljava/lang/String;)L" + OLD + ";", null, null)
                .visitEnd();
        return index("host263.jar", listener, classWriter(OLD, "java/lang/Enum"));
    }

    private FuzzyMethodResolver host264() throws IOException {
        FuzzyMethodResolver resolver = new FuzzyMethodResolver();
        resolver.indexJar(jar264());
        return resolver;
    }

    private FuzzyMethodResolver index(String name, ClassWriter... classes) throws IOException {
        FuzzyMethodResolver resolver = new FuzzyMethodResolver();
        resolver.indexJar(writeJar(name, classes));
        return resolver;
    }

    private Path writeJar(String name, ClassWriter... classes) throws IOException {
        Path jar = tempDir.resolve(name);
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            for (ClassWriter writer : classes) {
                byte[] bytes = writer.toByteArray();
                out.putNextEntry(new JarEntry(new ClassReader(bytes).getClassName() + ".class"));
                out.write(bytes);
                out.closeEntry();
            }
        }
        return jar;
    }

    /** A transformer of its own whose host index is this jar, as the CLI and the runtime build one. */
    private static com.retromod.core.RetromodTransformer transformerFor(Path jar) throws Exception {
        java.lang.reflect.Constructor<com.retromod.core.RetromodTransformer> constructor =
                com.retromod.core.RetromodTransformer.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        com.retromod.core.RetromodTransformer transformer = constructor.newInstance();
        transformer.initFuzzyResolver(jar);
        return transformer;
    }

    private static ClassWriter classWriter(String name, String superName) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, superName, null);
        return writer;
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(method -> method.name.equals(name)).findFirst()
                .orElseThrow(() -> new AssertionError("no " + name));
    }

    private static FieldNode field(ClassNode node, String name) {
        return node.fields.stream().filter(field -> field.name.equals(name)).findFirst()
                .orElseThrow(() -> new AssertionError("no field " + name));
    }

    private static AnnotationNode annotation(List<AnnotationNode> annotations, String desc) {
        return annotations == null ? null : annotations.stream().filter(a -> a.desc.equals(desc)).findFirst().orElse(null);
    }

    /** The redirect's only injection point, stored as a list of one as in the shipped jar. */
    private static AnnotationNode point(MethodNode handler) {
        List<?> points = (List<?>) value(MixinMaterialRuleRepair.annotation(handler, REDIRECT), "at");
        assertEquals(1, points.size());
        return (AnnotationNode) points.get(0);
    }

    private static Object value(AnnotationNode annotation, String key) {
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) return annotation.values.get(i + 1);
        }
        return null;
    }

    private static boolean loads(MethodNode method, int slot) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof VarInsnNode var && var.getOpcode() == Opcodes.ALOAD && var.var == slot) return true;
        }
        return false;
    }

    private static boolean stores(MethodNode method, int slot) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof VarInsnNode var && var.getOpcode() == Opcodes.ASTORE && var.var == slot) return true;
        }
        return false;
    }

    private static boolean readsConstantOf(MethodNode method, String owner) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof FieldInsnNode field && field.owner.equals(owner)) return true;
        }
        return false;
    }

    private static boolean calls(MethodNode method, String owner, String name) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(name)) return true;
        }
        return false;
    }
}
