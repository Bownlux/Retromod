/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.FuzzyMethodResolver;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.mixin.runtime.ChunkMapChunksBridge;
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
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.lang.reflect.Constructor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** An accessor or invoker whose game member the host lacks gets a body of its own, so its interface mixin still applies and a call returns. */
class MixinMissingAccessorFallbackTest {

    private static final String LEVEL_RENDERER = "net/minecraft/client/renderer/LevelRenderer";
    private static final String CHUNK_MAP = "net/minecraft/server/level/ChunkMap";
    private static final String ITEM_FRAME = "net/minecraft/world/entity/decoration/ItemFrame";
    private static final String FRUSTUM = "net/minecraft/client/renderer/culling/Frustum";
    private static final String CAMERA = "net/minecraft/client/Camera";
    private static final String GAME_RENDERER = "net/minecraft/client/renderer/GameRenderer";
    private static final String MINECRAFT = "net/minecraft/client/Minecraft";
    private static final String SECTIONS = "Lit/unimi/dsi/fastutil/objects/ObjectArrayList;";
    private static final String ACCESSOR = "Lorg/spongepowered/asm/mixin/gen/Accessor;";
    private static final String INVOKER = "Lorg/spongepowered/asm/mixin/gen/Invoker;";
    private static final String RENDERER_MIXIN = "com/example/mixin/accessor/AccessorMixinLevelRenderer";
    private static final String CHUNK_MAP_MIXIN = "com/example/mixin/accessor/AccessorMixinChunkMap";
    private static final String FRAME_MIXIN = "com/example/mixin/accessor/AccessorMixinItemFrame";
    private static final String FRUSTUM_BRIDGE = "com/retromod/mixin/runtime/CameraFrustumBridge";
    private static final String REPORT_BRIDGE = "com/retromod/mixin/runtime/MissingAccessorBridge";

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @TempDir
    Path dir;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
    }

    @Test
    @DisplayName("Lootr's renderer accessor on 26.3: the frustums read the camera, the gone set reports and returns empty, visibleSections stays")
    void replacesOnlyTheAccessorsTheHostLacks() throws Exception {
        ClassNode mixin = node(rendererAccessor());

        assertEquals(List.of(FRUSTUM_BRIDGE, REPORT_BRIDGE), MixinMissingAccessorFallback.apply(mixin, host(false)));

        MethodNode sections = method(mixin, "lootr$getVisibleSections");
        assertNotEquals(0, sections.access & Opcodes.ACC_ABSTRACT, "26.3 still has visibleSections, so Mixin binds it as written");
        assertNotNull(annotation(sections, ACCESSOR));
        for (String name : List.of("lootr$getCapturedFrustum", "lootr$getCullingFrustum", "lootr$getGlobalBlockEntities")) {
            MethodNode replaced = method(mixin, name);
            assertEquals(0, replaced.access & Opcodes.ACC_ABSTRACT, name + " needs a body, or its first call throws AbstractMethodError");
            assertNotEquals(0, replaced.access & Opcodes.ACC_SYNTHETIC,
                    "Mixin leaves synthetic methods out when it decides the interface is an accessor mixin");
            assertNull(annotation(replaced, ACCESSOR), "Mixin must stop looking for what " + name + " read");
        }
        assertEquals(FRUSTUM_BRIDGE + ".cullingFrustum", call(method(mixin, "lootr$getCullingFrustum")));
        assertEquals(REPORT_BRIDGE + ".report", call(method(mixin, "lootr$getGlobalBlockEntities")));
    }

    @Test
    @DisplayName("Accessors whose member type the host still declares are left exactly as they were")
    void leavesAccessorsTheHostCanBindAlone() throws Exception {
        ClassNode mixin = node(presentAccessor());

        assertEquals(List.of(), MixinMissingAccessorFallback.apply(mixin, host(true)),
                "1.21.11 keeps a Frustum field, and a refmap may name it, so the accessor is not judged gone");
        for (MethodNode accessor : mixin.methods) {
            assertNotEquals(0, accessor.access & Opcodes.ACC_ABSTRACT, accessor.name + " must stay for Mixin to generate");
            assertNotNull(annotation(accessor, ACCESSOR), accessor.name + " keeps its @Accessor");
        }
    }

    @Test
    @DisplayName("Mixins on a mod's own class, and any mixin when no host jar is indexed, are not judged")
    void unknownTargetsAreLeftAlone() throws Exception {
        assertEquals(List.of(), MixinMissingAccessorFallback.apply(node(rendererAccessor()), new FuzzyMethodResolver()));
        ClassNode own = node(accessorInterface(RENDERER_MIXIN, "com/example/OwnRenderer", cw ->
                accessor(cw, "lootr$getCapturedFrustum", "()L" + FRUSTUM + ";", "capturedFrustum", false)));
        assertEquals(List.of(), MixinMissingAccessorFallback.apply(own, host(false)));
    }

    @Test
    @DisplayName("A target that never got the accessors still answers: the camera's frustum, none captured, and an empty set")
    void theTargetAnswersThroughTheNewBodies() throws Exception {
        ClassNode mixin = node(rendererAccessor());
        MixinMissingAccessorFallback.apply(mixin, host(false));
        FakeGame game = new FakeGame(write(mixin));
        Object renderer = game.loadClass(LEVEL_RENDERER.replace('/', '.')).getConstructor().newInstance();
        Class<?> accessor = game.loadClass(RENDERER_MIXIN.replace('/', '.'));
        Object cull = game.loadClass(CAMERA.replace('/', '.')).getField("CULL").get(null);

        assertSame(cull, accessor.getMethod("lootr$getCullingFrustum").invoke(renderer),
                "Lootr reads the frustum the game culls with, which 26.1 moved to the camera");
        assertNull(accessor.getMethod("lootr$getCapturedFrustum").invoke(renderer), "nothing is captured");
        assertEquals(Set.of(), accessor.getMethod("lootr$getGlobalBlockEntities").invoke(renderer));
    }

    @Test
    @DisplayName("Lootr's ChunkMap.getChunks() invoker reads the loaded chunk holders, which the bridge returns read-only")
    void chunkMapInvokerListsTheLoadedChunks() throws Exception {
        ClassNode mixin = node(accessorInterface(CHUNK_MAP_MIXIN, CHUNK_MAP, cw ->
                accessor(cw, "lootr$getChunks", "()Ljava/lang/Iterable;", "getChunks", true)));

        assertEquals(List.of("com/retromod/mixin/runtime/ChunkMapChunksBridge"), MixinMissingAccessorFallback.apply(mixin, host(false)));
        assertEquals("com/retromod/mixin/runtime/ChunkMapChunksBridge.chunks", call(method(mixin, "lootr$getChunks")));
        assertNull(annotation(method(mixin, "lootr$getChunks"), INVOKER));

        Collection<?> chunks = (Collection<?>) ChunkMapChunksBridge.chunks(new FakeChunkMap());
        assertEquals(List.of("spawn", "village"), new ArrayList<>(chunks));
        assertThrows(UnsupportedOperationException.class, () -> chunks.clear(), "getChunks() returned a read-only view");
    }

    @Test
    @DisplayName("A static accessor and a void invoker with nothing to stand for them return null and do nothing")
    void staticAndVoidMembersGetEmptyBodies() throws Exception {
        ClassNode mixin = node(accessorInterface(FRAME_MIXIN, ITEM_FRAME, cw -> {
            accessor(cw, "lootr$getDataItem", "()Lnet/minecraft/network/syncher/EntityDataAccessor;", "DATA_ITEM", false, true);
            accessor(cw, "lootr$onItemChanged", "(Lnet/minecraft/world/item/ItemStack;)V", "onItemChanged", true);
        }));

        assertEquals(List.of(REPORT_BRIDGE), MixinMissingAccessorFallback.apply(mixin, host(false)));
        MethodNode data = method(mixin, "lootr$getDataItem");
        assertNotEquals(0, data.access & Opcodes.ACC_STATIC, "a static accessor stays static, since callers use invokestatic");
        Class<?> frame = new FakeGame(write(mixin)).loadClass(FRAME_MIXIN.replace('/', '.'));
        assertNull(frame.getMethod("lootr$getDataItem").invoke(null));
    }

    @Test
    @DisplayName("The post-remap repairs every transform path runs replace the accessor and register its bridges for embedding")
    void postRemapRepairsRunTheFallback() throws Exception {
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        RetromodTransformer transformer = indexedTransformer();

        ClassNode repaired = node(new MixinCompatibilityTransformer(transformer).applyPostRemapRepairs(rendererAccessor()));

        assertEquals(0, method(repaired, "lootr$getCapturedFrustum").access & Opcodes.ACC_ABSTRACT);
        Map<String, byte[]> embedded = transformer.getSyntheticClasses();
        assertTrue(embedded.containsKey(FRUSTUM_BRIDGE) && embedded.containsKey(REPORT_BRIDGE),
                "the new bodies call these bridges, so the embedder must copy them, got " + embedded.keySet());
        assertTrue(embedded.containsKey("com/retromod/shim/common/embedded/LegacyLog"), "the bridges log through LegacyLog");
    }

    /** Lootr 1.21.1's {@code AccessorMixinLevelRenderer}, as the class pass leaves it on 26.3. */
    private static byte[] rendererAccessor() {
        return accessorInterface(RENDERER_MIXIN, LEVEL_RENDERER, cw -> {
            accessor(cw, "lootr$getCapturedFrustum", "()L" + FRUSTUM + ";", "capturedFrustum", false);
            accessor(cw, "lootr$getCullingFrustum", "()L" + FRUSTUM + ";", "cullingFrustum", false);
            accessor(cw, "lootr$getVisibleSections", "()" + SECTIONS, "visibleSections", false);
            accessor(cw, "lootr$getGlobalBlockEntities", "()Ljava/util/Set;", "globalBlockEntities", false);
        });
    }

    private static byte[] presentAccessor() {
        return accessorInterface(RENDERER_MIXIN, LEVEL_RENDERER, cw -> {
            accessor(cw, "lootr$getCapturedFrustum", "()L" + FRUSTUM + ";", "capturedFrustum", false);
            accessor(cw, "lootr$getVisibleSections", "()" + SECTIONS, "visibleSections", false);
        });
    }

    /** {@code @Mixin(target) public interface Name { ... }} with the members {@code body} adds. */
    private static byte[] accessorInterface(String name, String target, java.util.function.Consumer<ClassWriter> body) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE, name, null, "java/lang/Object", null);
        AnnotationVisitor mixin = cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        AnnotationVisitor targets = mixin.visitArray("value");
        targets.visit(null, Type.getObjectType(target));
        targets.visitEnd();
        mixin.visitEnd();
        body.accept(cw);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void accessor(ClassWriter cw, String name, String desc, String member, boolean invoker) {
        accessor(cw, name, desc, member, invoker, false);
    }

    /** An abstract accessor, or a static one whose body throws as javac requires, annotated as Mixin reads it. */
    private static void accessor(ClassWriter cw, String name, String desc, String member, boolean invoker, boolean isStatic) {
        int access = Opcodes.ACC_PUBLIC | (isStatic ? Opcodes.ACC_STATIC : Opcodes.ACC_ABSTRACT);
        MethodVisitor mv = cw.visitMethod(access, name, desc, null, null);
        AnnotationVisitor annotation = mv.visitAnnotation(invoker ? INVOKER : ACCESSOR, true);
        annotation.visit("value", member);
        annotation.visitEnd();
        if (isStatic) {
            mv.visitCode();
            mv.visitTypeInsn(Opcodes.NEW, "java/lang/AssertionError");
            mv.visitInsn(Opcodes.DUP);
            mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/AssertionError", "<init>", "()V", false);
            mv.visitInsn(Opcodes.ATHROW);
            mv.visitMaxs(2, 0);
        }
        mv.visitEnd();
    }

    /** A 26.3-shaped host: LevelRenderer keeps visibleSections and, for an older host, a Frustum; ChunkMap and ItemFrame lost the members. */
    private Path hostJar(boolean frustumField) throws Exception {
        Path jar = dir.resolve("host-" + frustumField + ".jar");
        if (Files.exists(jar)) return jar;
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            ClassWriter renderer = hostClass(LEVEL_RENDERER);
            renderer.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "visibleSections", SECTIONS, null, null).visitEnd();
            if (frustumField) renderer.visitField(Opcodes.ACC_PRIVATE, "capturedFrustum", "L" + FRUSTUM + ";", null, null).visitEnd();
            write(out, renderer);
            ClassWriter chunks = hostClass(CHUNK_MAP);
            chunks.visitMethod(0, "allChunksWithAtLeastStatus", "(Lnet/minecraft/world/level/chunk/status/ChunkStatus;)Ljava/util/stream/Stream;",
                    null, null).visitEnd();
            write(out, chunks);
            ClassWriter frame = hostClass(ITEM_FRAME);
            frame.visitField(Opcodes.ACC_PRIVATE, "fixed", "Z", null, null).visitEnd();
            write(out, frame);
        }
        return jar;
    }

    private FuzzyMethodResolver host(boolean frustumField) throws Exception {
        FuzzyMethodResolver resolver = new FuzzyMethodResolver();
        resolver.indexJar(hostJar(frustumField));
        return resolver;
    }

    private RetromodTransformer indexedTransformer() throws Exception {
        Constructor<RetromodTransformer> constructor = RetromodTransformer.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        RetromodTransformer transformer = constructor.newInstance();
        transformer.initFuzzyResolver(hostJar(false));
        return transformer;
    }

    private static ClassWriter hostClass(String name) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        return cw;
    }

    private static void write(JarOutputStream out, ClassWriter cw) throws Exception {
        cw.visitEnd();
        byte[] bytes = cw.toByteArray();
        out.putNextEntry(new JarEntry(node(bytes).name + ".class"));
        out.write(bytes);
        out.closeEntry();
    }

    /** Stands in for ChunkMap: the loaded chunk holders sit in a private map named visibleChunkMap. */
    static final class FakeChunkMap {
        private final Map<Long, String> visibleChunkMap = new LinkedHashMap<>(Map.of(0L, "spawn"));

        FakeChunkMap() {
            visibleChunkMap.put(1L, "village");
        }
    }

    /**
     * A class loader holding the rewritten mixin interface, a LevelRenderer that implements it without any generated
     * accessor (as when Mixin cannot apply one), and a client whose game renderer's camera holds a culling frustum.
     */
    private static final class FakeGame extends ClassLoader {
        private final Map<String, byte[]> classes = new LinkedHashMap<>();

        FakeGame(byte[] mixin) {
            super(FakeGame.class.getClassLoader());
            String mixinName = node(mixin).name;
            classes.put(mixinName, mixin);
            classes.put(LEVEL_RENDERER, plainClass(LEVEL_RENDERER, mixinName));
            classes.put(FRUSTUM, plainClass(FRUSTUM, null));
            classes.put(CAMERA, camera());
            classes.put(GAME_RENDERER, gameRenderer());
            classes.put(MINECRAFT, minecraft());
            // Reflection reads every signature of a class, so the library and game types the mixins name must load.
            for (String type : List.of("it/unimi/dsi/fastutil/objects/ObjectArrayList", "net/minecraft/world/item/ItemStack",
                    "net/minecraft/network/syncher/EntityDataAccessor")) {
                classes.put(type, plainClass(type, null));
            }
        }

        @Override
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            byte[] bytes = classes.get(name.replace('.', '/'));
            if (bytes == null) throw new ClassNotFoundException(name);
            return defineClass(name, bytes, 0, bytes.length);
        }

        private static ClassWriter publicClass(String name, String implemented) {
            ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object",
                    implemented == null ? null : new String[] {implemented});
            MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();
            return cw;
        }

        private static byte[] plainClass(String name, String implemented) {
            ClassWriter cw = publicClass(name, implemented);
            cw.visitEnd();
            return cw.toByteArray();
        }

        /** {@code Camera { static final Frustum CULL = new Frustum(); getCullFrustum() { return CULL; } getCapturedFrustum() { return null; } }} */
        private static byte[] camera() {
            ClassWriter cw = publicClass(CAMERA, null);
            cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL, "CULL", "L" + FRUSTUM + ";", null, null).visitEnd();
            MethodVisitor clinit = cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
            clinit.visitCode();
            newInstance(clinit, FRUSTUM);
            clinit.visitFieldInsn(Opcodes.PUTSTATIC, CAMERA, "CULL", "L" + FRUSTUM + ";");
            clinit.visitInsn(Opcodes.RETURN);
            clinit.visitMaxs(0, 0);
            clinit.visitEnd();
            MethodVisitor cull = cw.visitMethod(Opcodes.ACC_PUBLIC, "getCullFrustum", "()L" + FRUSTUM + ";", null, null);
            cull.visitCode();
            cull.visitFieldInsn(Opcodes.GETSTATIC, CAMERA, "CULL", "L" + FRUSTUM + ";");
            cull.visitInsn(Opcodes.ARETURN);
            cull.visitMaxs(0, 0);
            cull.visitEnd();
            MethodVisitor captured = cw.visitMethod(Opcodes.ACC_PUBLIC, "getCapturedFrustum", "()L" + FRUSTUM + ";", null, null);
            captured.visitCode();
            captured.visitInsn(Opcodes.ACONST_NULL);
            captured.visitInsn(Opcodes.ARETURN);
            captured.visitMaxs(0, 0);
            captured.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        /** {@code GameRenderer { Camera mainCamera() { return new Camera(); } }}, as 26.2 and newer name it. */
        private static byte[] gameRenderer() {
            ClassWriter cw = publicClass(GAME_RENDERER, null);
            MethodVisitor camera = cw.visitMethod(Opcodes.ACC_PUBLIC, "mainCamera", "()L" + CAMERA + ";", null, null);
            camera.visitCode();
            newInstance(camera, CAMERA);
            camera.visitInsn(Opcodes.ARETURN);
            camera.visitMaxs(0, 0);
            camera.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        /** {@code Minecraft { static Minecraft getInstance(); final GameRenderer gameRenderer = new GameRenderer(); }} */
        private static byte[] minecraft() {
            ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, MINECRAFT, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "gameRenderer", "L" + GAME_RENDERER + ";", null, null).visitEnd();
            MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            newInstance(init, GAME_RENDERER);
            init.visitFieldInsn(Opcodes.PUTFIELD, MINECRAFT, "gameRenderer", "L" + GAME_RENDERER + ";");
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();
            MethodVisitor instance = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "getInstance", "()L" + MINECRAFT + ";", null, null);
            instance.visitCode();
            newInstance(instance, MINECRAFT);
            instance.visitInsn(Opcodes.ARETURN);
            instance.visitMaxs(0, 0);
            instance.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static void newInstance(MethodVisitor mv, String type) {
            mv.visitTypeInsn(Opcodes.NEW, type);
            mv.visitInsn(Opcodes.DUP);
            mv.visitMethodInsn(Opcodes.INVOKESPECIAL, type, "<init>", "()V", false);
        }
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
    }

    private static AnnotationNode annotation(MethodNode method, String desc) {
        if (method.visibleAnnotations == null) return null;
        return method.visibleAnnotations.stream().filter(a -> a.desc.equals(desc)).findFirst().orElse(null);
    }

    /** {@code owner.name} of the first call in a method body. */
    private static String call(MethodNode method) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call) return call.owner + "." + call.name;
        }
        return null;
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static byte[] write(ClassNode node) {
        ClassWriter cw = new ClassWriter(0);
        node.accept(cw);
        return cw.toByteArray();
    }
}
