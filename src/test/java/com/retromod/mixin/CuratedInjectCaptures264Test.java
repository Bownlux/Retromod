/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.FuzzyMethodResolver;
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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An @Inject at 26.3's renderGroup call moves to 26.4's only when every local it captures by name is the same local there. */
class CuratedInjectCaptures264Test {

    private static final String SECTIONS = "net/minecraft/client/renderer/chunk/ChunkSectionsToRender";
    private static final String LEVEL_RENDERER = "net/minecraft/client/renderer/LevelRenderer";
    private static final String GROUP = "Lnet/minecraft/client/renderer/chunk/ChunkSectionLayerGroup;";
    private static final String PASS = "Lcom/mojang/renderpearl/api/commands/RenderPass;";
    private static final String FRAME = "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;";
    private static final String PROFILER = "Lnet/minecraft/util/profiling/ProfilerFiller;";
    private static final String FOG_TEXTURES = "L" + SECTIONS + "$ImprovedFogTextures;";
    private static final String RENDER_ARGS = GROUP + PASS
            + "Lcom/mojang/renderpearl/api/textures/GpuSampler;Lcom/mojang/renderpearl/api/textures/GpuTextureView;";
    private static final String OLD_RENDER_GROUP = "(" + RENDER_ARGS + "Z)V";
    private static final String NEW_RENDER_GROUP = "(" + RENDER_ARGS + FOG_TEXTURES + "ZZ)V";
    private static final String OLD_POINT = "L" + SECTIONS + ";renderGroup" + OLD_RENDER_GROUP;
    // 26.4's executeSolid takes the fog textures and a water mask flag, and keeps 26.3's local names.
    private static final String NEW_EXECUTE_SOLID = "(L" + SECTIONS + ";" + FOG_TEXTURES + FRAME + PASS + "Z)V";
    private static final String CALLBACK = "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;";
    private static final String LOCAL = "Lcom/llamalad7/mixinextras/sugar/Local;";
    private static final String LOCAL_REF = "Lcom/llamalad7/mixinextras/sugar/ref/LocalRef;";
    private static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String RENDER_STATE = "net/minecraft/client/renderer/state/level/LevelRenderState";

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("render-chest's depth copy after renderGroup moves to 26.4's call, its three named locals proven there")
    void namedCapturesProvenOnTheHostMoveThePoint() throws Exception {
        byte[] input = renderChestMixin(new String[]{"featureFrame", "renderPass", "profiler"}, PASS);

        MethodNode handler = handler(translator(hostWith(NEW_RENDER_GROUP, "featureFrame", "renderPass", "profiler"))
                .translate(input));

        assertEquals("L" + SECTIONS + ";renderGroup" + NEW_RENDER_GROUP, atTarget(handler));
        assertEquals("(" + CALLBACK + FRAME + LOCAL_REF + PROFILER + ")V", handler.desc, "an @Inject's handler keeps its layout");
    }

    @Test
    @DisplayName("A captured name the host method no longer has keeps the old point")
    void aMissingNameKeepsTheOldPoint() throws Exception {
        byte[] input = renderChestMixin(new String[]{"featureFrame", "renderPass", "profiler"}, PASS);

        byte[] output = translator(hostWith(NEW_RENDER_GROUP, "featureFrame", "solidPass", "profiler")).translate(input);

        assertEquals(OLD_POINT, atTarget(handler(output)), "the pass is named solidPass there, so the capture would fail");
    }

    @Test
    @DisplayName("A reference whose generic type is not the local's keeps the old point")
    void aRetypedLocalKeepsTheOldPoint() throws Exception {
        byte[] input = renderChestMixin(new String[]{"featureFrame", "renderPass", "profiler"}, "Ljava/lang/String;");

        byte[] output = translator(hostWith(NEW_RENDER_GROUP, "featureFrame", "renderPass", "profiler")).translate(input);

        assertEquals(OLD_POINT, atTarget(handler(output)));
    }

    @Test
    @DisplayName("A capture by type alone keeps the old point, since the host's locals are not compared with the mod's version")
    void aCaptureByTypeKeepsTheOldPoint() throws Exception {
        byte[] input = renderChestMixin(new String[]{"featureFrame", null, "profiler"}, PASS);

        byte[] output = translator(hostWith(NEW_RENDER_GROUP, "featureFrame", "renderPass", "profiler")).translate(input);

        assertEquals(OLD_POINT, atTarget(handler(output)));
    }

    @Test
    @DisplayName("A proven handler whose body calls a member the host index lacks keeps the old point, as render-chest's does")
    void aBodyCallTheHostLacksKeepsTheOldPoint() throws Exception {
        // render-chest reads LevelRenderState.getDataOrDefault, which Fabric API adds through a mixin interface.
        byte[] input = renderChestMixin(new String[]{"featureFrame", "renderPass", "profiler"}, PASS, true);
        Map<String, byte[]> host = hostWith(NEW_RENDER_GROUP, "featureFrame", "renderPass", "profiler");
        ClassWriter state = new ClassWriter(0);
        state.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, RENDER_STATE, null, "java/lang/Object", null);
        state.visitEnd();
        host.put(RENDER_STATE, state.toByteArray());

        byte[] output = translator(host).translate(input);

        assertEquals(OLD_POINT, atTarget(handler(output)), "the wake-up guard cannot see the method, so the hook stays inert");
    }

    @Test
    @DisplayName("On a host that still has 26.3's renderGroup nothing changes")
    void the263HostLeavesItAlone() throws Exception {
        byte[] input = renderChestMixin(new String[]{"featureFrame", "renderPass", "profiler"}, PASS);

        assertArrayEquals(input, translator(hostWith(OLD_RENDER_GROUP, "featureFrame", "renderPass", "profiler")).translate(input));
    }

    // ---- fixtures ----

    private AutomaticMixinTranslator translator(Map<String, byte[]> host) throws Exception {
        Path jar = tempDir.resolve("host-" + host.hashCode() + ".jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            for (Map.Entry<String, byte[]> entry : host.entrySet()) {
                out.putNextEntry(new JarEntry(entry.getKey() + ".class"));
                out.write(entry.getValue());
                out.closeEntry();
            }
        }
        FuzzyMethodResolver resolver = new FuzzyMethodResolver();
        resolver.indexJar(jar);
        assertTrue(resolver.isIndexed());
        return new AutomaticMixinTranslator(resolver, name -> {
            byte[] bytes = host.get(name);
            if (bytes == null) return null;
            ClassNode node = new ClassNode();
            new ClassReader(bytes).accept(node, ClassReader.SKIP_FRAMES);
            return node;
        });
    }

    /** A host whose renderGroup has {@code renderGroupDesc} and whose executeSolid calls it, with these local names. */
    private static Map<String, byte[]> hostWith(String renderGroupDesc, String frameName, String passName, String profilerName) {
        Map<String, byte[]> classes = new HashMap<>();
        ClassWriter sections = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        sections.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, SECTIONS, null, "java/lang/Object", null);
        MethodVisitor renderGroup = sections.visitMethod(Opcodes.ACC_PUBLIC, "renderGroup", renderGroupDesc, null, null);
        renderGroup.visitCode();
        renderGroup.visitInsn(Opcodes.RETURN);
        renderGroup.visitMaxs(0, 0);
        renderGroup.visitEnd();
        sections.visitEnd();
        classes.put(SECTIONS, sections.toByteArray());

        boolean grown = renderGroupDesc.equals(NEW_RENDER_GROUP);
        String executeSolid = grown ? NEW_EXECUTE_SOLID : "(L" + SECTIONS + ";" + FRAME + PASS + ")V";
        int frame = grown ? 3 : 2, pass = grown ? 4 : 3, profiler = grown ? 6 : 4;
        ClassWriter level = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        level.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, LEVEL_RENDERER, null, "java/lang/Object", null);
        MethodVisitor solid = level.visitMethod(Opcodes.ACC_PRIVATE, "executeSolid", executeSolid, null, null);
        solid.visitCode();
        Label start = new Label(), stored = new Label(), end = new Label();
        solid.visitLabel(start);
        solid.visitInsn(Opcodes.ACONST_NULL);
        solid.visitVarInsn(Opcodes.ASTORE, profiler);
        solid.visitLabel(stored);
        // The draw: the sections, then each renderGroup argument as null or zero.
        solid.visitVarInsn(Opcodes.ALOAD, 1);
        for (Type arg : Type.getArgumentTypes(renderGroupDesc)) {
            solid.visitInsn(arg.getSort() == Type.BOOLEAN ? Opcodes.ICONST_0 : Opcodes.ACONST_NULL);
        }
        solid.visitMethodInsn(Opcodes.INVOKEVIRTUAL, SECTIONS, "renderGroup", renderGroupDesc, false);
        solid.visitInsn(Opcodes.NOP);
        solid.visitInsn(Opcodes.RETURN);
        solid.visitLabel(end);
        solid.visitLocalVariable("this", "L" + LEVEL_RENDERER + ";", null, start, end, 0);
        solid.visitLocalVariable(frameName, FRAME, null, start, end, frame);
        solid.visitLocalVariable(passName, PASS, null, start, end, pass);
        solid.visitLocalVariable(profilerName, PROFILER, null, stored, end, profiler);
        solid.visitMaxs(0, 0);
        solid.visitEnd();
        level.visitEnd();
        classes.put(LEVEL_RENDERER, level.toByteArray());
        return classes;
    }

    /** render-chest's shape: @Inject(AFTER) at renderGroup in executeSolid, with locals captured by name (null: by type). */
    private static byte[] renderChestMixin(String[] names, String passType) {
        return renderChestMixin(names, passType, false);
    }

    /** As above; {@code readsRenderState} makes the body read the level render state's data, as render-chest's does. */
    private static byte[] renderChestMixin(String[] names, String passType, boolean readsRenderState) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "test/mixin/LevelRendererMixin", null, "java/lang/Object", null);
        AnnotationVisitor mixin = writer.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        AnnotationVisitor targets = mixin.visitArray("value");
        targets.visit(null, Type.getObjectType(LEVEL_RENDERER));
        targets.visitEnd();
        mixin.visitEnd();
        String desc = "(" + CALLBACK + FRAME + LOCAL_REF + PROFILER + ")V";
        String signature = "(" + CALLBACK + FRAME + "Lcom/llamalad7/mixinextras/sugar/ref/LocalRef<" + passType + ">;" + PROFILER + ")V";
        MethodVisitor handler = writer.visitMethod(Opcodes.ACC_PRIVATE, "handler", desc, signature, null);
        AnnotationVisitor inject = handler.visitAnnotation(INJECT, true);
        AnnotationVisitor methods = inject.visitArray("method");
        methods.visit(null, "executeSolid");
        methods.visitEnd();
        AnnotationVisitor ats = inject.visitArray("at");
        AnnotationVisitor at = ats.visitAnnotation(null, "Lorg/spongepowered/asm/mixin/injection/At;");
        at.visit("value", "INVOKE");
        at.visit("target", OLD_POINT);
        at.visitEnum("shift", "Lorg/spongepowered/asm/mixin/injection/At$Shift;", "AFTER");
        at.visitEnd();
        ats.visitEnd();
        inject.visitEnd();
        handler.visitAnnotableParameterCount(4, false);
        for (int i = 0; i < names.length; i++) {
            AnnotationVisitor local = handler.visitParameterAnnotation(i + 1, LOCAL, false);
            if (names[i] != null) {
                AnnotationVisitor name = local.visitArray("name");
                name.visit(null, names[i]);
                name.visitEnd();
            }
            local.visitEnd();
        }
        handler.visitCode();
        if (readsRenderState) {
            handler.visitInsn(Opcodes.ACONST_NULL);
            handler.visitInsn(Opcodes.ACONST_NULL);
            handler.visitInsn(Opcodes.ACONST_NULL);
            handler.visitMethodInsn(Opcodes.INVOKEVIRTUAL, RENDER_STATE, "getDataOrDefault",
                    "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;", false);
            handler.visitInsn(Opcodes.POP);
        }
        handler.visitInsn(Opcodes.RETURN);
        handler.visitMaxs(0, 0);
        handler.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static MethodNode handler(byte[] mixin) {
        ClassNode node = new ClassNode();
        new ClassReader(mixin).accept(node, 0);
        return node.methods.stream().filter(method -> method.name.equals("handler")).findFirst().orElseThrow();
    }

    private static String atTarget(MethodNode handler) {
        AnnotationNode inject = handler.visibleAnnotations.stream().filter(a -> a.desc.equals(INJECT)).findFirst().orElseThrow();
        for (int i = 0; i + 1 < inject.values.size(); i += 2) {
            if (!"at".equals(inject.values.get(i))) continue;
            AnnotationNode at = (AnnotationNode) ((List<?>) inject.values.get(i + 1)).get(0);
            for (int j = 0; j + 1 < at.values.size(); j += 2) {
                if ("target".equals(at.values.get(j))) return (String) at.values.get(j + 1);
            }
        }
        throw new AssertionError("no @At target");
    }
}
