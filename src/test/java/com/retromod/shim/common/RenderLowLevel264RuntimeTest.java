/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/** The rebuilt quad colors and the GUI state bridge behave on 26.4-shaped stand-ins as the 26.3 calls did. */
class RenderLowLevel264RuntimeTest {

    private static final String QUADS = "com/retromod/legacyapi/minecraft/client/renderer/LegacyQuadInstances";
    private static final String GUI_PIPELINES = "com/retromod/legacyapi/minecraft/client/gui/LegacyGuiPipelines";
    private static final String PIPELINE = "com/mojang/blaze3d/pipeline/RenderPipeline";
    private static final String BABY = "com/retromod/legacyapi/minecraft/client/model/LegacyBabyModelTransform";

    // 26.4-shaped stand-ins: one color and four brightnesses per quad, and a GUI state that answers a GuiPipeline.
    private static final Map<String, String> SOURCES = Map.ofEntries(
            Map.entry("net/minecraft/client/model/geom/PartPose.java", """
                    package net.minecraft.client.model.geom;
                    public record PartPose(float x, float y, float z, float scale) {
                        public PartPose translated(float dx, float dy, float dz) { return new PartPose(x + dx, y + dy, z + dz, scale); }
                        public PartPose scaled(float factor) { return new PartPose(x, y, z, scale * factor); }
                    }"""),
            Map.entry("net/minecraft/client/model/geom/builders/MeshTransformer.java", """
                    package net.minecraft.client.model.geom.builders;
                    public interface MeshTransformer { MeshDefinition apply(MeshDefinition mesh); }"""),
            Map.entry("net/minecraft/client/model/geom/builders/MeshDefinition.java", """
                    package net.minecraft.client.model.geom.builders;
                    public class MeshDefinition {
                        private final PartDefinition root = new PartDefinition(null);
                        public PartDefinition getRoot() { return root; }
                    }"""),
            Map.entry("net/minecraft/client/model/geom/builders/PartDefinition.java", """
                    package net.minecraft.client.model.geom.builders;
                    import net.minecraft.client.model.geom.PartPose;
                    import java.util.*;
                    import java.util.function.UnaryOperator;
                    public class PartDefinition {
                        public final PartPose pose;
                        private final Map<String, PartDefinition> children = new LinkedHashMap<>();
                        public PartDefinition(PartPose pose) { this.pose = pose; }
                        public PartDefinition addOrReplaceChild(String name, PartDefinition child) { children.put(name, child); return child; }
                        public Set<Map.Entry<String, PartDefinition>> getChildren() { return children.entrySet(); }
                        public PartDefinition transformed(UnaryOperator<PartPose> transform) {
                            PartDefinition moved = new PartDefinition(transform.apply(pose));
                            moved.children.putAll(children);
                            return moved;
                        }
                    }"""),
            Map.entry("com/mojang/blaze3d/vertex/QuadInstance.java", """
                    package com.mojang.blaze3d.vertex;
                    public class QuadInstance {
                        private final short[] brightness = {255, 255, 255, 255};
                        private int color = -1;
                        public int getColor() { return color; }
                        public void setColor(int color) { this.color = color; }
                        public short getBrightness(int vertex) { return brightness[vertex]; }
                        public void setBrightness(int vertex, short value) { brightness[vertex] = value; }
                        public void setBrightness(short value) { java.util.Arrays.fill(brightness, value); }
                        public void scaleBrightness(float factor) {
                            for (int i = 0; i < 4; i++) brightness[i] = (short) Math.clamp((long) (brightness[i] * factor), 0, 255);
                        }
                    }"""),
            Map.entry("com/mojang/blaze3d/pipeline/RenderPipeline.java", """
                    package com.mojang.blaze3d.pipeline;
                    public class RenderPipeline {}"""),
            Map.entry("net/minecraft/client/gui/GuiPipeline.java", """
                    package net.minecraft.client.gui;
                    import com.mojang.blaze3d.pipeline.RenderPipeline;
                    import java.util.function.Supplier;
                    public final class GuiPipeline {
                        public static final GuiPipeline DEFAULT = of(RenderPipeline::new);
                        public static final GuiPipeline INVERT = of(RenderPipeline::new);
                        public static final GuiPipeline TEXT_HIGHLIGHT = of(RenderPipeline::new);
                        public static final GuiPipeline TEXTURED = of(RenderPipeline::new);
                        public static final GuiPipeline TEXTURED_PREMULTIPLIED_ALPHA = of(RenderPipeline::new);
                        public static final GuiPipeline OPAQUE_TEXTURED_BACKGROUND = of(RenderPipeline::new);
                        public static final GuiPipeline NAUSEA_OVERLAY = of(RenderPipeline::new);
                        public static final GuiPipeline TEXT = of(RenderPipeline::new);
                        public static final GuiPipeline TEXT_GRAYSCALE = of(RenderPipeline::new);
                        private final Supplier<RenderPipeline> supplier;
                        private RenderPipeline cached;
                        private GuiPipeline(Supplier<RenderPipeline> supplier) { this.supplier = supplier; }
                        public static GuiPipeline of(Supplier<RenderPipeline> supplier) { return new GuiPipeline(supplier); }
                        public RenderPipeline pipeline() {
                            if (cached == null) cached = supplier.get();
                            return cached;
                        }
                    }"""),
            Map.entry("net/minecraft/client/renderer/state/gui/GuiElementRenderState.java", """
                    package net.minecraft.client.renderer.state.gui;
                    public interface GuiElementRenderState {
                        net.minecraft.client.gui.GuiPipeline pipeline();
                    }"""));

    @Test
    void oldPerVertexColorsReadBackAs26_3GaveThem(@TempDir Path dir) throws Exception {
        try (URLClassLoader loader = load(dir)) {
            Class<?> quadType = loader.loadClass("com.mojang.blaze3d.vertex.QuadInstance");
            Class<?> quads = loader.loadClass(QUADS.replace('/', '.'));
            Object quad = quadType.getConstructor().newInstance();

            quads.getMethod("setColor", quadType, int.class, int.class).invoke(null, quad, 2, 0xFF808080);
            assertEquals(0xFF808080, color(quads, quadType, quad, 2), "an ambient occlusion gray reads back as set");
            assertEquals(0xFFFFFFFF, color(quads, quadType, quad, 0), "the other vertices keep their own shade");

            quads.getMethod("multiplyColor", quadType, int.class).invoke(null, quad, 0xFF00FF00);
            assertEquals(0xFF008000, color(quads, quadType, quad, 2), "a tint multiplies every vertex, shade kept");

            quads.getMethod("scaleColor", quadType, float.class).invoke(null, quad, 0.5f);
            assertEquals(0xFF004000, color(quads, quadType, quad, 2), "a scale darkens every vertex");

            quads.getMethod("setColor", quadType, int.class).invoke(null, quad, 0xFF112233);
            assertEquals(0xFF112233, color(quads, quadType, quad, 2), "26.3's setColor(int) gave every vertex the color, shade reset");
        }
    }

    @Test
    void anOldGuiStateAnswers26_4WithAGuiPipelineForItsOwnPipeline(@TempDir Path dir) throws Exception {
        try (URLClassLoader loader = load(dir)) {
            Class<?> pipelineType = loader.loadClass(PIPELINE.replace('/', '.'));
            Class<?> stateType = loader.loadClass("net.minecraft.client.renderer.state.gui.GuiElementRenderState");
            Class<?> guiPipelineType = loader.loadClass("net.minecraft.client.gui.GuiPipeline");
            Class<?> oldState = loader.loadClass("mod.OldState");
            Method answer = stateType.getMethod("pipeline");

            Object own = pipelineType.getConstructor().newInstance();
            Object gui = answer.invoke(oldState.getConstructor(pipelineType).newInstance(own));
            assertSame(own, guiPipelineType.getMethod("pipeline").invoke(gui), "the GuiPipeline draws the state's own pipeline");
            assertSame(gui, answer.invoke(oldState.getConstructor(pipelineType).newInstance(own)),
                    "one wrapper per pipeline, so its sort key holds from frame to frame");

            Object textured = guiPipelineType.getField("TEXTURED").get(null);
            Object vanilla = guiPipelineType.getMethod("pipeline").invoke(textured);
            assertSame(textured, answer.invoke(oldState.getConstructor(pipelineType).newInstance(vanilla)),
                    "a vanilla GUI pipeline is answered with the host's own GuiPipeline");
        }
    }

    @Test
    void anOldBabyTransformMovesTheHeadAndShrinksTheBodyAs26_3Did(@TempDir Path dir) throws Exception {
        try (URLClassLoader loader = load(dir)) {
            Class<?> pose = loader.loadClass("net.minecraft.client.model.geom.PartPose");
            Class<?> part = loader.loadClass("net.minecraft.client.model.geom.builders.PartDefinition");
            Class<?> mesh = loader.loadClass("net.minecraft.client.model.geom.builders.MeshDefinition");
            Object adult = mesh.getConstructor().newInstance();
            Object root = mesh.getMethod("getRoot").invoke(adult);
            Method add = part.getMethod("addOrReplaceChild", String.class, part);
            Object origin = pose.getConstructor(float.class, float.class, float.class, float.class).newInstance(0f, 0f, 0f, 1f);
            add.invoke(root, "head", part.getConstructor(pose).newInstance(origin));
            add.invoke(root, "body", part.getConstructor(pose).newInstance(origin));

            Object transform = loader.loadClass(BABY.replace('/', '.'))
                    .getConstructor(boolean.class, float.class, float.class, java.util.Set.class)
                    .newInstance(true, 4f, 1f, java.util.Set.of("head"));
            Object baby = transform.getClass().getMethod("apply", mesh).invoke(transform, adult);
            Object babyRoot = mesh.getMethod("getRoot").invoke(baby);
            Map<String, Object> parts = new java.util.HashMap<>();
            for (Object entry : (java.util.Set<?>) part.getMethod("getChildren").invoke(babyRoot)) {
                Map.Entry<?, ?> child = (Map.Entry<?, ?>) entry;
                parts.put((String) child.getKey(), part.getField("pose").get(child.getValue()));
            }
            assertEquals(pose.getConstructor(float.class, float.class, float.class, float.class).newInstance(0f, 4f, 1f, 0.75f),
                    parts.get("head"), "the head moves by its offsets and is drawn at 1.5 over the default head scale of 2");
            assertEquals(pose.getConstructor(float.class, float.class, float.class, float.class).newInstance(0f, 24f, 0f, 0.5f),
                    parts.get("body"), "the body drops by 24 and is halved");
        }
    }

    private static int color(Class<?> quads, Class<?> quadType, Object quad, int vertex) throws Exception {
        return (Integer) quads.getMethod("getColor", quadType, int.class).invoke(null, quad, vertex);
    }

    // A mod state written for 26.3: it implements the GUI state and answers pipeline() with its RenderPipeline.
    private static byte[] oldState() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "mod/OldState", null, "java/lang/Object",
                new String[] {LegacyGuiRenderStates264.STATE});
        cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "pipeline", "L" + PIPELINE + ";", null, null).visitEnd();
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(L" + PIPELINE + ";)V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitVarInsn(Opcodes.ALOAD, 1);
        init.visitFieldInsn(Opcodes.PUTFIELD, "mod/OldState", "pipeline", "L" + PIPELINE + ";");
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        MethodVisitor pipeline = cw.visitMethod(Opcodes.ACC_PUBLIC, "pipeline", "()L" + PIPELINE + ";", null, null);
        pipeline.visitCode();
        pipeline.visitVarInsn(Opcodes.ALOAD, 0);
        pipeline.visitFieldInsn(Opcodes.GETFIELD, "mod/OldState", "pipeline", "L" + PIPELINE + ";");
        pipeline.visitInsn(Opcodes.ARETURN);
        pipeline.visitMaxs(0, 0);
        pipeline.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    // Compiles the stand-ins and loads them with the rebuilt helpers and the repaired mod state in one loader.
    private static URLClassLoader load(Path dir) throws Exception {
        Path src = dir.resolve("src");
        Path out = dir.resolve("out");
        List<String> files = new ArrayList<>();
        for (Map.Entry<String, String> source : SOURCES.entrySet()) {
            Path file = src.resolve(source.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, source.getValue());
            files.add(file.toString());
        }
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "a JDK compiler");
        List<String> args = new ArrayList<>(List.of("-d", out.toString()));
        args.addAll(files);
        assertEquals(0, compiler.run(null, null, null, args.toArray(new String[0])), "stand-ins compile");
        for (String rebuilt : new String[] {QUADS, GUI_PIPELINES, BABY}) copyFromClasspath(rebuilt, out);
        Path state = out.resolve("mod/OldState.class");
        Files.createDirectories(state.getParent());
        Files.write(state, LegacyGuiRenderStates264.apply(oldState(), name -> null));
        return new URLClassLoader(new URL[] {out.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }

    private static void copyFromClasspath(String name, Path out) throws Exception {
        try (InputStream in = RenderLowLevel264RuntimeTest.class.getClassLoader().getResourceAsStream(name + ".class")) {
            assertNotNull(in, name + " is on the test classpath");
            Path copy = out.resolve(name + ".class");
            Files.createDirectories(copy.getParent());
            Files.copy(in, copy);
        }
    }
}
