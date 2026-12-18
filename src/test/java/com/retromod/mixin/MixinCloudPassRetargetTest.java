/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.FuzzyMethodResolver;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.core.VersionShim;
import com.retromod.shim.ShimRegistry;
import org.junit.jupiter.api.AfterEach;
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
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.function.Consumer;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** 26.4 draws the transparency stages' clouds once in a cloud pass; Better Clouds' condition on 26.3's per-stage draw follows. */
class MixinCloudPassRetargetTest {

    private static final String LEVEL_RENDERER = MixinCloudPassRetarget.LEVEL_RENDERER;
    private static final String CLOUD_RENDERER = MixinCloudPassRetarget.CLOUD_RENDERER;
    private static final String MIXIN = "com/example/mixin/LevelRendererMixin";
    private static final String CLASSIC_POINT = MixinCloudPassRetarget.NEW_POINT;
    private static final String WRAP = "Lcom/llamalad7/mixinextras/injector/v2/WrapWithCondition;";
    private static final String OLD_HANDLER = MixinCloudPassRetarget.OLD_HANDLER;
    private static final String OLD_POINT = MixinCloudPassRetarget.OLD_POINT;
    private static final String AT = "Lorg/spongepowered/asm/mixin/injection/At;";
    private static final String REMOVED_CLASS = "net/minecraft/client/renderer/RemovedCloudOptions";
    private static final Path WORK = Path.of(System.getProperty("user.home"), "Development/Minecraft/RetroMod/.retromod-work");
    private static final Path CLIENT_264 = WORK.resolve("issuetest/v264/h264fab/client-26.4.jar");
    // The Fabric and NeoForge 1.15.1 jars carry the same bytes for this class.
    private static final Path BETTER_CLOUDS = WORK.resolve("survey/dl-fabric263x/better-clouds-1.15.1+26.3-fabric.jar");
    private static final String BETTER_CLOUDS_MIXIN = "com/qendolin/betterclouds/mixin/required/LevelRendererMixin";

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @TempDir
    Path dir;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
    }

    @Test
    @DisplayName("Better Clouds' condition on 26.3's transparency-stage draw moves onto 26.4's cloud pass and keeps its answer")
    void conditionMovesOntoTheCloudPass() throws Throwable {
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(transformer(true));

        byte[] out = mixins.applyPostRemapRepairs(betterCloudsMixin());
        ClassNode node = read(out);

        MethodNode oit = method(node, "renderVanillaOitClouds");
        assertEquals(MixinCloudPassRetarget.NEW_HANDLER, oit.desc, "the handler takes 26.4's draw arguments");
        assertEquals(List.of(MixinCloudPassRetarget.CLOUD_PASS + "(Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;)V"),
                strings(oit, "method"));
        assertEquals(List.of(CLASSIC_POINT), strings(oit, "target"));
        assertTrue(point(oit) instanceof List<?>, "the point stays a list of one, as the jar wrote it");
        assertEquals(4, oit.maxLocals, "this, the renderer, the status and the pass");
        // The classic-transparency wrap already pointed at a call 26.4 kept.
        assertEquals(List.of("executeClassicTransparency"), strings(method(node, "renderVanillaClouds"), "method"));

        // The moved handler still answers "draw vanilla clouds" exactly when Better Clouds is not replacing them.
        Class<?> mixin = new StandIns(out).loadClass(MIXIN.replace('/', '.'));
        Object instance = mixin.getConstructor().newInstance();
        Method handler = mixin.getDeclaredMethod("renderVanillaOitClouds", parameterTypes(mixin.getClassLoader()));
        handler.setAccessible(true);
        assertEquals(true, handler.invoke(instance, null, null, null));
        mixin.getDeclaredField("replace").setBoolean(instance, true);
        assertEquals(false, handler.invoke(instance, null, null, null));
    }

    @Test
    @DisplayName("A condition that reads the stage, or does more than answer, keeps its old point")
    void handlersThatNeedTheStageStay() throws Exception {
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(transformer(true));

        ClassNode node = read(mixins.applyPostRemapRepairs(stageReadingMixin()));

        for (String name : List.of("readsStage", "callsOut")) {
            MethodNode handler = method(node, name);
            assertEquals(List.of(OLD_POINT), strings(handler, "target"), name + " keeps the old point");
            assertEquals(OLD_HANDLER, handler.desc, name + " keeps its layout");
        }
    }

    @Test
    @DisplayName("On 26.3, where CloudRenderer.renderOit still exists, nothing changes")
    void olderHostIsLeftAlone() throws Exception {
        byte[] original = betterCloudsMixin();
        assertSame(original, MixinCloudPassRetarget.apply(original, transformer(false).getFuzzyResolver()));
        // The whole pipeline keeps the condition on the draw the 26.3 host still makes.
        MethodNode oit = method(read(new MixinCompatibilityTransformer(transformer(false)).applyPostRemapRepairs(original)),
                "renderVanillaOitClouds");
        assertEquals(List.of(OLD_POINT), strings(oit, "target"));
        assertEquals(OLD_HANDLER, oit.desc);
    }

    @Test
    @DisplayName("A mixin whose code names a class or member 26.4 lacks keeps its condition on the old draw")
    void codeThatCannotLinkKeepsTheOldPoint() throws Exception {
        RetromodTransformer transformer = transformer(true);
        FuzzyMethodResolver host = transformer.getFuzzyResolver();
        MixinLinkCheck links = new MixinLinkCheck(host, Map.of(), name -> null);
        // The moved handler reads a client class the host does not have, or another method of the mixin calls renderOit.
        byte[] readsRemovedClass = betterCloudsMixin(Body.READS_REMOVED_CLASS, true, cw -> { });
        byte[] callsOldDraw = betterCloudsMixin(Body.NOT_REPLACED, true, MixinCloudPassRetargetTest::callsOldDraw);

        for (byte[] stale : List.of(readsRemovedClass, callsOldDraw)) {
            assertSame(stale, MixinCloudPassRetarget.apply(stale, host, links), "the guard keeps the original bytes");
            MethodNode oit = method(read(new MixinCompatibilityTransformer(transformer).applyPostRemapRepairs(stale)),
                    "renderVanillaOitClouds");
            assertEquals(List.of(OLD_POINT), strings(oit, "target"), "the whole pipeline keeps the old point");
            assertEquals(OLD_HANDLER, oit.desc);
        }
        // The same check lets the corpus shape move.
        MethodNode moved = method(read(MixinCloudPassRetarget.apply(betterCloudsMixin(), host, links)), "renderVanillaOitClouds");
        assertEquals(MixinCloudPassRetarget.NEW_HANDLER, moved.desc);
    }

    @Test
    @DisplayName("A point stored as one @At, not a list of one, moves the same way and keeps its form")
    void singleAtMovesToo() throws Exception {
        byte[] single = betterCloudsMixin(Body.NOT_REPLACED, false, cw -> { });

        MethodNode oit = method(read(MixinCloudPassRetarget.apply(single, transformer(true).getFuzzyResolver())),
                "renderVanillaOitClouds");

        assertEquals(MixinCloudPassRetarget.NEW_HANDLER, oit.desc);
        assertEquals(List.of(MixinCloudPassRetarget.CLOUD_PASS + MixinCloudPassRetarget.CLOUD_PASS_DESC), strings(oit, "method"));
        assertEquals(List.of(CLASSIC_POINT), strings(oit, "target"));
        assertTrue(point(oit) instanceof AnnotationNode, "the point stays one annotation, as the jar wrote it");
    }

    @Test
    @DisplayName("Better Clouds 1.15.1's own mixin, translated from 26.3 for the real 26.4 client, conditions the cloud pass")
    void betterCloudsOwnMixinMovesOnTheReal264Client() throws Exception {
        assumeTrue(Files.isRegularFile(CLIENT_264) && Files.isRegularFile(BETTER_CLOUDS),
                "needs the local 26.4 client and the 26.3 Fabric corpus");
        byte[] original;
        try (ZipFile jar = new ZipFile(BETTER_CLOUDS.toFile())) {
            original = jar.getInputStream(jar.getEntry(BETTER_CLOUDS_MIXIN + ".class")).readAllBytes();
        }
        RetromodTransformer transformer = fabricStepFrom263(CLIENT_264);
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(transformer);
        byte[] out;
        try {
            // The order the CLI and the Fabric runtime use for a mixin class.
            out = mixins.applyPostRemapRepairs(
                    transformer.transformClass(mixins.transformMixinClass(original), BETTER_CLOUDS_MIXIN + ".class"));
        } finally {
            // Runs the reset hooks the step's registrations left, so no static gate outlives this test.
            transformer.clearRedirectsForTesting();
        }

        MethodNode oit = method(read(out), "renderVanillaOitClouds");
        assertEquals(MixinCloudPassRetarget.NEW_HANDLER, oit.desc, "the handler takes 26.4's draw arguments");
        assertEquals(List.of(MixinCloudPassRetarget.CLOUD_PASS + MixinCloudPassRetarget.CLOUD_PASS_DESC), strings(oit, "method"));
        assertEquals(List.of(CLASSIC_POINT), strings(oit, "target"));
        assertTrue(point(oit) instanceof List<?>, "Better Clouds stores its point as a list of one");
        assertEquals(4, oit.maxLocals);
        assertEquals(List.of("executeClassicTransparency"), strings(method(read(out), "renderVanillaClouds"), "method"));
    }

    private RetromodTransformer transformer(boolean host264) throws Exception {
        RetromodTransformer transformer = freshTransformer();
        transformer.initFuzzyResolver(hostJar(host264));
        return transformer;
    }

    /** A transformer on the given client with the steps a 26.3 Fabric mod takes to 26.4, as the CLI registers them. */
    private static RetromodTransformer fabricStepFrom263(Path client) throws Exception {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        RetromodTransformer transformer = freshTransformer();
        transformer.initFuzzyResolver(client);
        ShimRegistry registry = new ShimRegistry();
        ServiceLoader.load(VersionShim.class).forEach(registry::register);
        for (VersionShim shim : registry.findShimChain("fabric", "26.3", "26.4")) shim.registerRedirects(transformer);
        transformer.setModSourceVersion("26.3");
        return transformer;
    }

    // Not the shared instance, whose resolver keeps the first jar it indexes.
    private static RetromodTransformer freshTransformer() throws Exception {
        java.lang.reflect.Constructor<RetromodTransformer> constructor = RetromodTransformer.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        return constructor.newInstance();
    }

    /** The client classes the repair reads, in 26.3's shape (renderOit) or 26.4's (the cloud pass). */
    private Path hostJar(boolean host264) throws Exception {
        Path jar = dir.resolve(host264 ? "client-26.4.jar" : "client-26.3.jar");
        Map<String, byte[]> classes = new HashMap<>();
        classes.put(CLOUD_RENDERER, hostClass(CLOUD_RENDERER, host264
                ? Map.of("render", MixinCloudPassRetarget.DRAW)
                : Map.of("render", MixinCloudPassRetarget.DRAW, "renderOit", "(" + MixinCloudPassRetarget.OIT_ARGUMENTS + ")V")));
        Map<String, String> levelMethods = new HashMap<>(Map.of("executeClassicTransparency", "()V", "executeOit", "()V"));
        if (host264) levelMethods.put(MixinCloudPassRetarget.CLOUD_PASS, MixinCloudPassRetarget.CLOUD_PASS_DESC);
        classes.put(LEVEL_RENDERER, hostClass(LEVEL_RENDERER, levelMethods));
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            for (Map.Entry<String, byte[]> entry : classes.entrySet()) {
                out.putNextEntry(new JarEntry(entry.getKey() + ".class"));
                out.write(entry.getValue());
                out.closeEntry();
            }
        }
        return jar;
    }

    private static byte[] hostClass(String name, Map<String, String> methods) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        methods.forEach((method, desc) -> cw.visitMethod(Opcodes.ACC_PUBLIC, method, desc, null, null).visitEnd());
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** Better Clouds 1.15.1's two vanilla cloud conditions: one per drawing path, each answering "not replaced". */
    private static byte[] betterCloudsMixin() {
        return betterCloudsMixin(Body.NOT_REPLACED, true, cw -> { });
    }

    /** The same mixin with {@code oitBody} in the per-stage condition, its point as a list or one {@code @At}, plus {@code extra}. */
    private static byte[] betterCloudsMixin(Body oitBody, boolean atAsList, Consumer<ClassWriter> extra) {
        ClassWriter cw = mixinClass();
        cw.visitField(Opcodes.ACC_PUBLIC, "replace", "Z", null, null).visitEnd();
        condition(cw, "renderVanillaClouds", MixinCloudPassRetarget.NEW_HANDLER, "executeClassicTransparency", CLASSIC_POINT,
                Body.NOT_REPLACED, true);
        condition(cw, "renderVanillaOitClouds", OLD_HANDLER, "executeOit", OLD_POINT, oitBody, atAsList);
        extra.accept(cw);
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** Conditions the move must refuse: one reads the stage it is asked about, one calls out on every ask. */
    private static byte[] stageReadingMixin() {
        ClassWriter cw = mixinClass();
        cw.visitField(Opcodes.ACC_PUBLIC, "replace", "Z", null, null).visitEnd();
        condition(cw, "readsStage", OLD_HANDLER, "executeOit", OLD_POINT, Body.READS_STAGE, true);
        condition(cw, "callsOut", OLD_HANDLER, "executeOit", OLD_POINT, Body.CALLS_OUT, true);
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** A helper of the mixin that makes 26.3's per-stage draw itself, which 26.4 removed. */
    private static void callsOldDraw(ClassWriter cw) {
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, "drawStage", OLD_HANDLER.replace(")Z", ")V"), null, null);
        mv.visitCode();
        for (int slot = 1; slot <= 5; slot++) mv.visitVarInsn(Opcodes.ALOAD, slot);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, CLOUD_RENDERER, "renderOit",
                "(" + MixinCloudPassRetarget.OIT_ARGUMENTS + ")V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static ClassWriter mixinClass() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, MIXIN, null, "java/lang/Object", null);
        AnnotationVisitor mixin = cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        AnnotationVisitor value = mixin.visitArray("value");
        value.visit(null, Type.getObjectType(LEVEL_RENDERER));
        value.visitEnd();
        mixin.visitEnd();
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        return cw;
    }

    private enum Body { NOT_REPLACED, READS_STAGE, CALLS_OUT, READS_REMOVED_CLASS }

    /** A {@code @WrapWithCondition} written as javac and Loom write Better Clouds' handler, with its stack map frames. */
    private static void condition(ClassWriter cw, String name, String desc, String method, String target, Body body,
            boolean atAsList) {
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, name, desc, null, null);
        AnnotationVisitor wrap = mv.visitAnnotation(WRAP, true);
        AnnotationVisitor methods = wrap.visitArray("method");
        methods.visit(null, method);
        methods.visitEnd();
        // javac writes the point as a list of one; other tools may store the one @At on its own.
        AnnotationVisitor ats = atAsList ? wrap.visitArray("at") : null;
        AnnotationVisitor at = atAsList ? ats.visitAnnotation(null, AT) : wrap.visitAnnotation("at", AT);
        at.visit("value", "INVOKE");
        at.visit("target", target);
        at.visitEnd();
        if (ats != null) ats.visitEnd();
        wrap.visitEnd();
        mv.visitCode();
        if (body == Body.READS_STAGE) {
            mv.visitVarInsn(Opcodes.ALOAD, 3);
            mv.visitInsn(Opcodes.POP);
        } else if (body == Body.CALLS_OUT) {
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Thread", "yield", "()V", false);
        } else if (body == Body.READS_REMOVED_CLASS) {
            mv.visitFieldInsn(Opcodes.GETSTATIC, REMOVED_CLASS, "HIDDEN", "Z");
            mv.visitInsn(Opcodes.POP);
        }
        // return !this.replace;
        Label replaced = new Label();
        Label done = new Label();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, MIXIN, "replace", "Z");
        mv.visitJumpInsn(Opcodes.IFNE, replaced);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitJumpInsn(Opcodes.GOTO, done);
        mv.visitLabel(replaced);
        mv.visitFrame(Opcodes.F_SAME, 0, null, 0, null);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitLabel(done);
        mv.visitFrame(Opcodes.F_SAME1, 0, null, 1, new Object[] {Opcodes.INTEGER});
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static Class<?>[] parameterTypes(ClassLoader loader) throws ClassNotFoundException {
        List<Class<?>> types = new ArrayList<>();
        for (Type type : Type.getArgumentTypes(MixinCloudPassRetarget.NEW_HANDLER)) {
            types.add(Class.forName(type.getClassName(), false, loader));
        }
        return types.toArray(new Class<?>[0]);
    }

    /** The rewritten mixin over empty stand-ins for the client types its handler names, so the JVM verifies it. */
    private static final class StandIns extends ClassLoader {
        private final Map<String, byte[]> classes = new HashMap<>();

        StandIns(byte[] mixin) {
            super(MixinCloudPassRetargetTest.class.getClassLoader());
            classes.put(MIXIN.replace('/', '.'), mixin);
            for (String name : List.of(CLOUD_RENDERER, MixinCloudPassRetarget.CLOUD_STATUS, MixinCloudPassRetarget.RENDER_PASS)) {
                classes.put(name.replace('/', '.'), hostClass(name, Map.of()));
            }
        }

        @Override
        protected synchronized Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            Class<?> loaded = findLoadedClass(name);
            if (loaded != null) return loaded;
            byte[] bytes = classes.get(name);
            return bytes == null ? super.loadClass(name, resolve) : defineClass(name, bytes, 0, bytes.length);
        }
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst()
                .orElseThrow(() -> new AssertionError("no " + name));
    }

    private static Object point(MethodNode method) {
        AnnotationNode wrap = method.visibleAnnotations.get(0);
        for (int i = 0; i + 1 < wrap.values.size(); i += 2) {
            if ("at".equals(wrap.values.get(i))) return wrap.values.get(i + 1);
        }
        return null;
    }

    /** Every string value under {@code key} in the method's annotations, at any depth, in order. */
    private static List<String> strings(MethodNode method, String key) {
        List<String> found = new ArrayList<>();
        for (AnnotationNode annotation : method.visibleAnnotations) collect(annotation, key, found);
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
