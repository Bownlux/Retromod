/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.shim.common.embedded.LegacyLog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.File;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** A 1.20.1 mod's model-view stack and tesselator drawing, translated for 1.21.1, 1.21.11 and 1.20.4 shaped hosts and run on stand-ins. */
class LegacyImmediateDrawTest {

    private static final String RENDER_SYSTEM = "com/mojang/blaze3d/systems/RenderSystem";
    private static final String POSE_STACK = "com/mojang/blaze3d/vertex/PoseStack";
    private static final String TESSELATOR = LegacyImmediateBuilderBridge.TESSELATOR;
    private static final String BUILDER = LegacyImmediateBuilderBridge.BUILDER;
    private static final String UPLOADER = LegacyImmediateBuilderBridge.UPLOADER;
    private static final String MODE = "com/mojang/blaze3d/vertex/VertexFormat$Mode";
    private static final String FORMAT = "com/mojang/blaze3d/vertex/VertexFormat";
    private static final String CONSUMER = "com/mojang/blaze3d/vertex/VertexConsumer";
    private static final String OLD_MESH = LegacyImmediateBuilderBridge.OLD_MESH;
    private static final String MOD = "mod/Overlay";
    private static final String SOURCES = LegacyImmediateBuilderBridge.BUFFER_SOURCES;

    private enum Shape { V1_20_4, V1_21_1, V1_21_11 }

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;
    private final RetromodTransformer transformer = RetromodTransformer.getInstance();

    @BeforeEach
    void clear() {
        transformer.clearRedirectsForTesting();
    }

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("1.21.1: the old push, translate and apply move the game's model view, and the tesselator flow draws its vertices")
    void oldDrawingRunsOn1211(@TempDir Path dir) throws Exception {
        Map<String, byte[]> host = register(dir, Shape.V1_21_1, "1.21.1");
        byte[] out = transformer.transformClass(oldMod(false), MOD);
        List<String> calls = calls(out, "draw");
        assertTrue(calls.contains(LegacyRenderAccessBridge.MODEL_VIEW + ".stack()L" + POSE_STACK + ";"), calls.toString());
        assertTrue(calls.contains(LegacyRenderAccessBridge.MODEL_VIEW_UPLOAD + ".apply()V"), calls.toString());
        assertTrue(calls.contains(LegacyImmediateBuilderBridge.BUILDERS + ".getBuilder(L" + TESSELATOR + ";)L" + BUILDER + ";"), calls.toString());
        assertTrue(calls.contains(LegacyImmediateBuilderBridge.DRAWS + ".drawWithShader(" + LegacyImmediateBuilderBridge.MESH + ")V"), calls.toString());
        assertTrue(calls.contains(LegacyImmediateBuilderBridge.BUILDERS + ".immediate" + LegacyImmediateBuilderBridge.SOURCE_DESC), calls.toString());
        assertFalse(synthetic(LegacyImmediateBuilderBridge.ROOT + "LegacyBufferBuilder").methods.stream()
                .anyMatch(m -> m.name.equals("setLineWidth")), "1.21.1's builder has no line width, so that override is cut");

        Class<?> mod = load(host, out);
        mod.getMethod("draw").invoke(null);
        Class<?> renderSystem = mod.getClassLoader().loadClass("com.mojang.blaze3d.systems.RenderSystem");
        assertEquals(List.of(-10.0F, 0.0F), renderSystem.getField("UPLOADED").get(null),
                "the pushed translation reaches the game's matrix on apply, and the pop restores it");
        Class<?> uploader = mod.getClassLoader().loadClass("com.mojang.blaze3d.vertex.BufferUploader");
        assertEquals(List.of("QUADS position_color [1.0,0.0,0.0 color 255,0,0,255]", "QUADS position [0.0,1.0,0.0]"),
                uploader.getField("DRAWN").get(null), "the tesselator's builder and an own builder both draw");
        List<?> made = (List<?>) mod.getClassLoader().loadClass("net.minecraft.client.renderer.MultiBufferSource").getField("MADE").get(null);
        assertEquals(2, made.size());
        assertSame(made.get(0), made.get(1), "one old builder keeps one block of memory behind its buffer sources");
    }

    @Test
    @DisplayName("A method these calls now run that reaches a missing member skips itself after the first failure")
    void wokenDrawingSkipsItselfOnce(@TempDir Path dir) throws Exception {
        Map<String, byte[]> host = register(dir, Shape.V1_21_1, "1.21.1");
        Class<?> mod = load(host, transformer.transformClass(oldMod(false), MOD));
        Method broken = mod.getMethod("broken");
        broken.invoke(null);
        broken.invoke(null);
        assertEquals(1, mod.getField("brokenRuns").getInt(null), "the second call returns before it starts");
        mod.getMethod("loop").invoke(null);
        assertEquals(3, mod.getField("loops").getInt(null), "a method that starts at a branch target keeps its frame and runs");
    }

    @Test
    @DisplayName("A mixin handler gets the same calls and the same guard")
    void mixinHandler(@TempDir Path dir) throws Exception {
        register(dir, Shape.V1_21_1, "1.21.1");
        List<String> calls = calls(transformer.transformClass(oldMod(true), MOD), "draw");
        assertEquals(LegacyDrawGuard.SKIPS + ".skips(Ljava/lang/String;)Z", calls.get(0));
        assertTrue(calls.contains(LegacyRenderAccessBridge.MODEL_VIEW + ".stack()L" + POSE_STACK + ";"), calls.toString());
        assertTrue(calls.contains(LegacyImmediateBuilderBridge.BUILDERS + ".end(L" + BUILDER + ";)" + LegacyImmediateBuilderBridge.MESH), calls.toString());
    }

    @Test
    @DisplayName("1.21.11: no BufferUploader, so Tesselator.end() closes its mesh undrawn, and the model view stays in the old stack")
    void noUploaderOn12111(@TempDir Path dir) throws Exception {
        register(dir, Shape.V1_21_11, "1.21.11");
        List<String> calls = calls(transformer.transformClass(oldMod(false), MOD), "draw");
        assertTrue(calls.contains(LegacyImmediateBuilderBridge.BUILDERS + ".endUndrawn(L" + TESSELATOR + ";)V"), calls.toString());
        assertTrue(calls.contains(RENDER_SYSTEM + ".applyModelViewMatrix()V"), "nothing to write back through: " + calls);
        assertTrue(calls.contains(UPLOADER + ".drawWithShader(" + LegacyImmediateBuilderBridge.MESH + ")V"),
                "BufferUploader belongs to its own 1.21.11 bridge, which takes the renamed mesh: " + calls);
        assertFalse(transformer.getSyntheticClasses().containsKey(LegacyImmediateBuilderBridge.DRAWS));
        assertTrue(synthetic(LegacyImmediateBuilderBridge.ROOT + "LegacyBufferBuilder").methods.stream()
                .anyMatch(m -> m.name.equals("setLineWidth")), "1.21.11's builder has a line width");
    }

    @Test
    @DisplayName("26.1: the shared 26.1 class moves reach the tesselator flow, so a Fabric mod's old builder calls link too")
    void sharedClassMovesReachTheFlowOn261() {
        // Decocraft 3.0.7 draws its placement preview and particles this way; only the NeoForge and Forge chains registered it.
        RetromodVersion.TARGET_MC_VERSION = "26.1.2";
        Common_1_21_11_to_26_1_ClassMoves.register(transformer);

        List<String> calls = calls(transformer.transformClass(oldMod(false), MOD), "draw");

        assertTrue(calls.contains(LegacyImmediateBuilderBridge.BUILDERS + ".getBuilder(L" + TESSELATOR + ";)L" + BUILDER + ";"),
                calls.toString());
        assertTrue(calls.stream().noneMatch(call -> call.startsWith(TESSELATOR + ".getBuilder")), calls.toString());
    }

    @Test
    @DisplayName("1.20.4 still has the old stack and builder, so nothing is registered and the calls stay as written")
    void untouchedOn1204(@TempDir Path dir) throws Exception {
        register(dir, Shape.V1_20_4, "1.20.4");
        byte[] original = oldMod(false);
        byte[] out = transformer.transformClass(original, MOD);
        assertEquals(calls(original, "draw"), calls(out, "draw"));
        for (String added : List.of(LegacyImmediateBuilderBridge.BUILDERS, LegacyRenderAccessBridge.MODEL_VIEW, LegacyDrawGuard.SKIPS)) {
            assertFalse(transformer.getSyntheticClasses().containsKey(added), added);
        }
    }

    // ---- registration and loading ----

    /** Compiles the stand-in host, then registers both bridges against it as the shims would. */
    private Map<String, byte[]> register(Path dir, Shape shape, String target) throws Exception {
        RetromodVersion.TARGET_MC_VERSION = target;
        Map<String, byte[]> host = compile(dir, sources(shape));
        Function<String, ClassNode> classes = name -> {
            byte[] bytes = host.get(name);
            if (bytes == null) return null;
            ClassNode node = new ClassNode();
            new ClassReader(bytes).accept(node, 0);
            return node;
        };
        LegacyImmediateBuilderBridge.register(transformer, classes);
        LegacyRenderAccessBridge.registerOldModelView(transformer, classes);
        return host;
    }

    private ClassNode synthetic(String name) {
        byte[] bytes = transformer.getSyntheticClasses().get(name);
        assertNotNull(bytes, name + " is added to the mod");
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    /** The translated mod class beside the stand-ins, the classes added to the mod and Retromod's log helper. */
    private Class<?> load(Map<String, byte[]> host, byte[] mod) throws Exception {
        Map<String, byte[]> classes = new HashMap<>(host);
        classes.putAll(transformer.getSyntheticClasses());
        String log = LegacyLog.class.getName().replace('.', '/');
        try (InputStream in = LegacyLog.class.getResourceAsStream("/" + log + ".class")) {
            classes.put(log, in.readAllBytes());
        }
        classes.put(MOD, mod);
        ClassLoader loader = new ClassLoader(ClassLoader.getPlatformClassLoader()) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                byte[] bytes = classes.get(name.replace('.', '/'));
                if (bytes == null) throw new ClassNotFoundException(name);
                return defineClass(name, bytes, 0, bytes.length);
            }
        };
        // Initializing the class runs the JVM verifier over the guard's frames.
        return Class.forName(MOD.replace('/', '.'), true, loader);
    }

    private static List<String> calls(byte[] bytes, String method) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        MethodNode found = node.methods.stream().filter(m -> m.name.equals(method)).findFirst().orElseThrow();
        List<String> calls = new ArrayList<>();
        for (AbstractInsnNode insn : found.instructions) {
            if (insn instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name + call.desc);
        }
        return calls;
    }

    // ---- the old mod ----

    /** A 1.20.1 mod's overlay code, written with the names it has once its SRG names are decoded. */
    private static byte[] oldMod(boolean mixin) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS) {
            @Override
            protected String getCommonSuperClass(String first, String second) {
                return "java/lang/Object";
            }
        };
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, MOD, null, "java/lang/Object", null);
        if (mixin) {
            AnnotationVisitor annotation = cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
            AnnotationVisitor targets = annotation.visitArray("value");
            targets.visit(null, Type.getObjectType("net/minecraft/client/renderer/GameRenderer"));
            targets.visitEnd();
            annotation.visitEnd();
        }
        for (String counter : List.of("brokenRuns", "loops")) cw.visitField(ACC_PUBLIC | ACC_STATIC, counter, "I", null, null).visitEnd();

        MethodVisitor draw = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "draw", "()V", null, null);
        draw.visitCode();
        draw.visitMethodInsn(INVOKESTATIC, RENDER_SYSTEM, "getModelViewStack", "()L" + POSE_STACK + ";", false);
        draw.visitVarInsn(ASTORE, 0);
        draw.visitVarInsn(ALOAD, 0);
        draw.visitMethodInsn(INVOKEVIRTUAL, POSE_STACK, "pushPose", "()V", false);
        draw.visitVarInsn(ALOAD, 0);
        draw.visitInsn(FCONST_0);
        draw.visitInsn(FCONST_0);
        draw.visitLdcInsn(-10.0F);
        draw.visitMethodInsn(INVOKEVIRTUAL, POSE_STACK, "translate", "(FFF)V", false);
        draw.visitMethodInsn(INVOKESTATIC, RENDER_SYSTEM, "applyModelViewMatrix", "()V", false);
        // The tesselator's builder: begin, one red vertex, end, draw.
        draw.visitMethodInsn(INVOKESTATIC, TESSELATOR, "getInstance", "()L" + TESSELATOR + ";", false);
        draw.visitMethodInsn(INVOKEVIRTUAL, TESSELATOR, "getBuilder", "()L" + BUILDER + ";", false);
        draw.visitVarInsn(ASTORE, 1);
        begin(draw, "POSITION_COLOR");
        draw.visitVarInsn(ALOAD, 1);
        draw.visitInsn(FCONST_1);
        draw.visitInsn(FCONST_0);
        draw.visitInsn(FCONST_0);
        draw.visitMethodInsn(INVOKEVIRTUAL, BUILDER, "addVertex", "(FFF)L" + CONSUMER + ";", false);
        draw.visitIntInsn(SIPUSH, 255);
        draw.visitInsn(ICONST_0);
        draw.visitInsn(ICONST_0);
        draw.visitIntInsn(SIPUSH, 255);
        draw.visitMethodInsn(INVOKEINTERFACE, CONSUMER, "setColor", "(IIII)L" + CONSUMER + ";", true);
        draw.visitInsn(POP);
        endAndDraw(draw);
        // An own builder of the old capacity form, drawn the same way.
        draw.visitTypeInsn(NEW, BUILDER);
        draw.visitInsn(DUP);
        draw.visitIntInsn(BIPUSH, 64);
        draw.visitMethodInsn(INVOKESPECIAL, BUILDER, "<init>", "(I)V", false);
        draw.visitVarInsn(ASTORE, 1);
        begin(draw, "POSITION");
        draw.visitVarInsn(ALOAD, 1);
        draw.visitInsn(FCONST_0);
        draw.visitInsn(FCONST_1);
        draw.visitInsn(FCONST_0);
        draw.visitMethodInsn(INVOKEVIRTUAL, BUILDER, "addVertex", "(FFF)L" + CONSUMER + ";", false);
        draw.visitInsn(POP);
        endAndDraw(draw);
        // Two buffer sources from one old builder share the memory kept for it.
        for (int i = 0; i < 2; i++) {
            draw.visitVarInsn(ALOAD, 1);
            draw.visitMethodInsn(INVOKESTATIC, SOURCES, "immediate", LegacyImmediateBuilderBridge.SOURCE_DESC, true);
            draw.visitInsn(POP);
        }
        // The tesselator's own end, with nothing begun since, draws nothing.
        draw.visitMethodInsn(INVOKESTATIC, TESSELATOR, "getInstance", "()L" + TESSELATOR + ";", false);
        draw.visitInsn(DUP);
        draw.visitMethodInsn(INVOKEVIRTUAL, TESSELATOR, "getBuilder", "()L" + BUILDER + ";", false);
        draw.visitFieldInsn(GETSTATIC, MODE, "QUADS", "L" + MODE + ";");
        draw.visitFieldInsn(GETSTATIC, "com/mojang/blaze3d/vertex/DefaultVertexFormat", "POSITION", "L" + FORMAT + ";");
        draw.visitMethodInsn(INVOKEVIRTUAL, BUILDER, "begin", "(L" + MODE + ";L" + FORMAT + ";)V", false);
        draw.visitMethodInsn(INVOKEVIRTUAL, TESSELATOR, "end", "()V", false);
        draw.visitVarInsn(ALOAD, 0);
        draw.visitMethodInsn(INVOKEVIRTUAL, POSE_STACK, "popPose", "()V", false);
        draw.visitMethodInsn(INVOKESTATIC, RENDER_SYSTEM, "applyModelViewMatrix", "()V", false);
        draw.visitInsn(RETURN);
        draw.visitMaxs(0, 0);
        draw.visitEnd();

        // Counts its runs, takes the old stack, then calls a class no host has.
        MethodVisitor broken = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "broken", "()V", null, null);
        broken.visitCode();
        increment(broken, "brokenRuns");
        broken.visitMethodInsn(INVOKESTATIC, RENDER_SYSTEM, "getModelViewStack", "()L" + POSE_STACK + ";", false);
        broken.visitInsn(POP);
        broken.visitMethodInsn(INVOKESTATIC, "mod/GoneFromTheHost", "call", "()V", false);
        broken.visitInsn(RETURN);
        broken.visitMaxs(0, 0);
        broken.visitEnd();

        // Starts at a loop's branch target, which carries the method's first frame.
        MethodVisitor loop = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "loop", "()V", null, null);
        loop.visitCode();
        Label again = new Label();
        loop.visitLabel(again);
        increment(loop, "loops");
        loop.visitFieldInsn(GETSTATIC, MOD, "loops", "I");
        loop.visitInsn(ICONST_3);
        loop.visitJumpInsn(IF_ICMPLT, again);
        loop.visitMethodInsn(INVOKESTATIC, RENDER_SYSTEM, "getModelViewStack", "()L" + POSE_STACK + ";", false);
        loop.visitInsn(POP);
        loop.visitInsn(RETURN);
        loop.visitMaxs(0, 0);
        loop.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void begin(MethodVisitor mv, String format) {
        mv.visitVarInsn(ALOAD, 1);
        mv.visitFieldInsn(GETSTATIC, MODE, "QUADS", "L" + MODE + ";");
        mv.visitFieldInsn(GETSTATIC, "com/mojang/blaze3d/vertex/DefaultVertexFormat", format, "L" + FORMAT + ";");
        mv.visitMethodInsn(INVOKEVIRTUAL, BUILDER, "begin", "(L" + MODE + ";L" + FORMAT + ";)V", false);
    }

    private static void endAndDraw(MethodVisitor mv) {
        mv.visitVarInsn(ALOAD, 1);
        mv.visitMethodInsn(INVOKEVIRTUAL, BUILDER, "end", "()" + OLD_MESH, false);
        mv.visitMethodInsn(INVOKESTATIC, UPLOADER, "drawWithShader", "(" + OLD_MESH + ")V", false);
    }

    private static void increment(MethodVisitor mv, String field) {
        mv.visitFieldInsn(GETSTATIC, MOD, field, "I");
        mv.visitInsn(ICONST_1);
        mv.visitInsn(IADD);
        mv.visitFieldInsn(PUTSTATIC, MOD, field, "I");
    }

    // ---- the stand-in hosts ----

    private static Map<String, String> sources(Shape shape) {
        Map<String, String> sources = new HashMap<>();
        boolean modern = shape != Shape.V1_20_4;
        boolean uploads = shape != Shape.V1_21_11;
        sources.put("net/minecraft/core/registries/BuiltInRegistries.java", "package net.minecraft.core.registries; public final class BuiltInRegistries {}");
        sources.put("org/joml/Matrix4fc.java", "package org.joml; public interface Matrix4fc { float z(); }");
        sources.put("org/joml/Matrix4f.java", """
                package org.joml;
                public class Matrix4f implements Matrix4fc {
                    public float z;
                    public float z() { return z; }
                    public Matrix4f set(Matrix4fc other) { z = other.z(); return this; }
                }""");
        sources.put("org/joml/Matrix4fStack.java", "package org.joml; public class Matrix4fStack extends Matrix4f {}");
        sources.put("com/mojang/blaze3d/vertex/PoseStack.java", """
                package com.mojang.blaze3d.vertex;
                public class PoseStack {
                    private final java.util.ArrayList<Pose> poses = new java.util.ArrayList<>(java.util.List.of(new Pose()));
                    public void pushPose() { Pose next = new Pose(); next.pose().set(last().pose()); poses.add(next); }
                    public void popPose() { poses.remove(poses.size() - 1); }
                    public Pose last() { return poses.get(poses.size() - 1); }
                    public void translate(float x, float y, float z) { last().pose().z += z; }
                    public static final class Pose {
                        private final org.joml.Matrix4f pose = new org.joml.Matrix4f();
                        public org.joml.Matrix4f pose() { return pose; }
                    }
                }""");
        // 1.20.5 made the model-view stack a Matrix4fStack; 1.21.2 dropped the upload call.
        String stack = modern ? "public static org.joml.Matrix4fStack getModelViewStack() { return MODEL_VIEW; }"
                : "public static com.mojang.blaze3d.vertex.PoseStack getModelViewStack() { return null; }";
        String upload = uploads ? "public static void applyModelViewMatrix() { UPLOADED.add(MODEL_VIEW.z); }" : "";
        sources.put("com/mojang/blaze3d/systems/RenderSystem.java", """
                package com.mojang.blaze3d.systems;
                public final class RenderSystem {
                    public static final org.joml.Matrix4fStack MODEL_VIEW = new org.joml.Matrix4fStack();
                    public static final java.util.List<Float> UPLOADED = new java.util.ArrayList<>();
                    public static boolean isOnRenderThread() { return true; }
                    %s
                    %s
                }""".formatted(stack, upload));
        sources.put("com/mojang/blaze3d/vertex/VertexFormat.java", """
                package com.mojang.blaze3d.vertex;
                public class VertexFormat {
                    public enum Mode { QUADS }
                    private final String name;
                    public VertexFormat(String name) { this.name = name; }
                    @Override public String toString() { return name; }
                }""");
        sources.put("com/mojang/blaze3d/vertex/DefaultVertexFormat.java", """
                package com.mojang.blaze3d.vertex;
                public final class DefaultVertexFormat {
                    public static final VertexFormat POSITION = new VertexFormat("position");
                    public static final VertexFormat POSITION_COLOR = new VertexFormat("position_color");
                }""");
        sources.put("com/mojang/blaze3d/vertex/VertexConsumer.java", """
                package com.mojang.blaze3d.vertex;
                public interface VertexConsumer {
                    VertexConsumer addVertex(float x, float y, float z);
                    VertexConsumer setColor(int red, int green, int blue, int alpha);
                    VertexConsumer setUv(float u, float v);
                    VertexConsumer setUv1(int u, int v);
                    VertexConsumer setUv2(int u, int v);
                    VertexConsumer setNormal(float x, float y, float z);
                }""");
        sources.put("com/mojang/blaze3d/vertex/ByteBufferBuilder.java",
                "package com.mojang.blaze3d.vertex; public class ByteBufferBuilder { public ByteBufferBuilder(int capacity) {} public void close() {} }");
        sources.put("com/mojang/blaze3d/vertex/MeshData.java", """
                package com.mojang.blaze3d.vertex;
                public class MeshData implements AutoCloseable {
                    private final String text;
                    public MeshData(String text) { this.text = text; }
                    public void close() {}
                    @Override public String toString() { return text; }
                }""");
        if (modern) {
            sources.put("net/minecraft/client/renderer/MultiBufferSource.java", """
                    package net.minecraft.client.renderer;
                    public interface MultiBufferSource {
                        java.util.List<Object> MADE = new java.util.ArrayList<>();
                        static BufferSource immediate(com.mojang.blaze3d.vertex.ByteBufferBuilder buffer) { MADE.add(buffer); return new BufferSource(); }
                        class BufferSource implements MultiBufferSource {}
                    }""");
        }
        String lineWidth = shape == Shape.V1_21_11 ? "public VertexConsumer setLineWidth(float width) { return this; }" : "";
        sources.put("com/mojang/blaze3d/vertex/BufferBuilder.java", """
                package com.mojang.blaze3d.vertex;
                public class BufferBuilder implements VertexConsumer {
                    private final VertexFormat.Mode mode;
                    private final VertexFormat format;
                    private final java.util.List<String> vertices = new java.util.ArrayList<>();
                    public BufferBuilder(ByteBufferBuilder buffer, VertexFormat.Mode mode, VertexFormat format) { this.mode = mode; this.format = format; }
                    public MeshData build() { return vertices.isEmpty() ? null : new MeshData(mode + " " + format + " " + vertices); }
                    public MeshData buildOrThrow() { return build(); }
                    public VertexConsumer addVertex(float x, float y, float z) { vertices.add(x + "," + y + "," + z); return this; }
                    public VertexConsumer setColor(int red, int green, int blue, int alpha) { last(" color " + red + "," + green + "," + blue + "," + alpha); return this; }
                    public VertexConsumer setColor(int argb) { return setColor(argb >> 16 & 255, argb >> 8 & 255, argb & 255, argb >>> 24); }
                    public VertexConsumer setUv(float u, float v) { return this; }
                    public VertexConsumer setUv1(int u, int v) { return this; }
                    public VertexConsumer setOverlay(int overlay) { return this; }
                    public VertexConsumer setUv2(int u, int v) { return this; }
                    public VertexConsumer setLight(int light) { return this; }
                    public VertexConsumer setNormal(float x, float y, float z) { return this; }
                    public void addVertex(float x, float y, float z, int argb, float u, float v, int overlay, int light, float nx, float ny, float nz) { addVertex(x, y, z); }
                    %s
                    private void last(String part) { vertices.set(vertices.size() - 1, vertices.get(vertices.size() - 1) + part); }
                }""".formatted(lineWidth));
        String tesselatorBuilder = modern
                ? "public BufferBuilder begin(VertexFormat.Mode mode, VertexFormat format) { return new BufferBuilder(new ByteBufferBuilder(0), mode, format); }"
                : "public BufferBuilder getBuilder() { return null; }";
        sources.put("com/mojang/blaze3d/vertex/Tesselator.java", """
                package com.mojang.blaze3d.vertex;
                public class Tesselator {
                    private static final Tesselator INSTANCE = new Tesselator(0);
                    public Tesselator(int capacity) {}
                    public static Tesselator getInstance() { return INSTANCE; }
                    %s
                    public void clear() {}
                }""".formatted(tesselatorBuilder));
        if (uploads) {
            sources.put("com/mojang/blaze3d/vertex/BufferUploader.java", """
                    package com.mojang.blaze3d.vertex;
                    public class BufferUploader {
                        public static final java.util.List<String> DRAWN = new java.util.ArrayList<>();
                        public static void drawWithShader(MeshData mesh) { DRAWN.add(mesh.toString()); }
                        public static void draw(MeshData mesh) { DRAWN.add(mesh.toString()); }
                    }""");
        }
        return sources;
    }

    private static Map<String, byte[]> compile(Path work, Map<String, String> sources) throws Exception {
        Path src = work.resolve("src");
        Path out = work.resolve("out");
        Files.createDirectories(out);
        List<String> args = new ArrayList<>(List.of("-d", out.toString(), "--release", "17", "-proc:none"));
        for (Map.Entry<String, String> source : sources.entrySet()) {
            Path file = src.resolve(source.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, source.getValue());
            args.add(file.toString());
        }
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "the test needs a JDK to compile the host stand-ins");
        assertEquals(0, compiler.run(null, null, null, args.toArray(new String[0])), "the host stand-ins must compile");
        Map<String, byte[]> classes = new HashMap<>();
        try (Stream<Path> files = Files.walk(out)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".class")).toList()) {
                String name = out.relativize(file).toString().replace(File.separatorChar, '/');
                classes.put(name.substring(0, name.length() - ".class".length()), Files.readAllBytes(file));
            }
        }
        return classes;
    }
}
