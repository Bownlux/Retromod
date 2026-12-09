/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.api.fabric;

import com.retromod.core.RetromodTransformer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Phantom Shapes registers on WorldRenderEvents.END and draws through VertexBuffer (#296). */
class LegacyLevelRenderBridgeTest {

    private static final String OLD_CONTEXT = "net/fabricmc/fabric/api/client/rendering/v1/WorldRenderContext";
    private static final String PROBE = "probe/ShapesClient";

    private RetromodTransformer transformer;

    @BeforeEach
    void register() {
        transformer = RetromodTransformer.getInstance();
        transformer.clearRedirectsForTesting();
        transformer.registerClassRedirect(OLD_CONTEXT, LegacyLevelRenderBridge.LEVEL_CONTEXT);
        LegacyLevelRenderBridge.register(transformer);
    }

    @AfterEach
    void clear() {
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    void endRegistrationReachesTheSyntheticHolderAndCallback() {
        MethodNode register = method(transformer.transformClass(fixture(), PROBE), "register");
        FieldInsnNode event = first(register, FieldInsnNode.class);
        InvokeDynamicInsnNode lambda = first(register, InvokeDynamicInsnNode.class);

        assertEquals(LegacyLevelRenderBridge.SYNTH, event.owner,
                "END must come from the holder that copies LevelRenderEvents.END_MAIN");
        assertEquals("()L" + LegacyLevelRenderBridge.SYNTH + "$End;", lambda.desc,
                "the mod's lambda must implement the bridged End callback");
    }

    @Test
    void endCallbackForwardsEndMainToTheOldMethod() {
        ClassNode callback = read(LegacyLevelRenderBridge.callbackBridge(LegacyLevelRenderBridge.SYNTH + "$End",
                LegacyLevelRenderBridge.LEVEL_EVENTS + "$EndMain", "onEnd", "endMain",
                LegacyLevelRenderBridge.LEVEL_CONTEXT));

        assertEquals(LegacyLevelRenderBridge.LEVEL_EVENTS + "$EndMain", callback.interfaces.get(0));
        MethodNode forward = callback.methods.stream().filter(m -> m.name.equals("endMain")).findFirst()
                .orElseThrow();
        MethodInsnNode call = first(forward, MethodInsnNode.class);
        assertEquals("onEnd", call.name, "Fabric calls endMain, which must reach the mod's onEnd");
    }

    @Test
    void contextCameraIsReadFromTheClientAndCastBack() {
        MethodNode camera = method(transformer.transformClass(fixture(), PROBE), "camera");
        MethodInsnNode call = first(camera, MethodInsnNode.class);

        assertEquals("com/retromod/polyfill/minecraft/LegacyWorldRenderContext", call.owner);
        assertEquals(Opcodes.INVOKESTATIC, call.getOpcode());
        assertTrue(call.getNext() instanceof TypeInsnNode cast && cast.desc.equals("net/minecraft/client/Camera"),
                "the helper returns Object, so the caller's Camera type must be restored");
    }

    @Test
    @DisplayName("Decocraft 3.0.7's old BEFORE_BLOCK_OUTLINE registration reaches the live event through a guarded bridge (#448)")
    void oldBlockOutlineReachesTheHostEvent() {
        String oldEvents = "net/fabricmc/fabric/api/client/rendering/v1/WorldRenderEvents";
        MethodNode register = method(transformer.transformClass(registration(oldEvents, "BEFORE_BLOCK_OUTLINE",
                "BeforeBlockOutline", "beforeBlockOutline", "(L" + OLD_CONTEXT + ";L" + LegacyLevelRenderBridge.HIT_RESULT + ";)Z"),
                "probe/Outline"), "register");

        assertEquals(LegacyLevelRenderBridge.SYNTH, first(register, FieldInsnNode.class).owner);
        assertEquals("()L" + LegacyLevelRenderBridge.SYNTH + "$BeforeBlockOutline;", first(register, InvokeDynamicInsnNode.class).desc);
        assertTrue(transformer.getSyntheticClasses().containsKey("com/retromod/polyfill/minecraft/LegacyWorldRenderContext"),
                "the bridge reads the hit result and its failure guard from the polyfill, which must ship");
    }

    @Test
    @DisplayName("The old outline callback answers the host's with the client's hit result and keeps the vanilla outline when its code fails to link")
    void blockOutlineBridgeForwardsAndGuards() {
        ClassNode bridge = read(LegacyLevelRenderBridge.blockOutlineBridge(LegacyLevelRenderBridge.SYNTH + "$BeforeBlockOutline"));
        MethodNode host = bridge.methods.stream().filter(m -> m.name.equals("beforeBlockOutline")
                && m.desc.contains(LegacyLevelRenderBridge.OUTLINE_STATE)).findFirst().orElseThrow();

        List<String> calls = new ArrayList<>();
        for (AbstractInsnNode insn : host.instructions) {
            if (insn instanceof MethodInsnNode call) calls.add(call.name);
        }
        assertEquals(List.of("isBroken", "hitResult", "beforeBlockOutline", "markBroken"), calls);
        assertEquals("java/lang/LinkageError", host.tryCatchBlocks.get(0).type,
                "a woken placement preview that fails to link must fall back to the vanilla outline, not crash the frame");
    }

    @Test
    @DisplayName("A 1.21.11 END_MAIN registration and its matrices() call reach the 26.1 level events and pose stack (#448)")
    void worldPackageEndMainReachesTheLevelEvents() {
        String world = "net/fabricmc/fabric/api/client/rendering/v1/world/";
        transformer.registerClassRedirect(world + "WorldRenderContext", LegacyLevelRenderBridge.LEVEL_CONTEXT);
        byte[] fixture = registration(world + "WorldRenderEvents", "END_MAIN", "EndMain", "endMain",
                "(L" + world + "WorldRenderContext;)V");
        ClassNode out = read(transformer.transformClass(fixture, "probe/Underlays"));
        MethodNode register = out.methods.stream().filter(m -> m.name.equals("register")).findFirst().orElseThrow();

        assertEquals(LegacyLevelRenderBridge.WORLD_SYNTH, first(register, FieldInsnNode.class).owner);
        assertEquals("()L" + LegacyLevelRenderBridge.LEVEL_EVENTS + "$EndMain;", first(register, InvokeDynamicInsnNode.class).desc,
                "a kept callback is the host's own interface");
        MethodInsnNode matrices = first(out.methods.stream().filter(m -> m.name.equals("draw")).findFirst().orElseThrow(),
                MethodInsnNode.class);
        assertEquals("poseStack", matrices.name);
    }

    @Test
    @DisplayName("A 1.21.11 BEFORE_ENTITIES callback becomes a bridge to the renamed AFTER_OPAQUE_TERRAIN")
    void worldPackageRenamedEventGetsABridge() {
        String world = "net/fabricmc/fabric/api/client/rendering/v1/world/";
        transformer.registerClassRedirect(world + "WorldRenderContext", LegacyLevelRenderBridge.LEVEL_CONTEXT);
        MethodNode register = method(transformer.transformClass(registration(world + "WorldRenderEvents", "BEFORE_ENTITIES",
                "BeforeEntities", "beforeEntities", "(L" + world + "WorldRenderContext;)V"), "probe/Entities"), "register");

        assertEquals("()L" + LegacyLevelRenderBridge.WORLD_SYNTH + "$BeforeEntities;", first(register, InvokeDynamicInsnNode.class).desc);
        ClassNode bridge = read(transformer.getSyntheticClasses().get(LegacyLevelRenderBridge.WORLD_SYNTH + "$BeforeEntities"));
        assertEquals(LegacyLevelRenderBridge.LEVEL_EVENTS + "$AfterOpaqueTerrain", bridge.interfaces.get(0));
    }

    @Test
    @DisplayName("On a 26.3-shaped host the extraction events come from LevelExtractionEvents, where 26.2 moved them")
    void extractionEventsFollowTheHostOn26_3() {
        String world = "net/fabricmc/fabric/api/client/rendering/v1/world/WorldRenderEvents";
        ClassLoader host = hostWith(LegacyLevelRenderBridge.EXTRACTION_EVENTS + "$EndExtraction");
        com.retromod.core.ClassResourceInspector.setOfflineHost(host);
        try {
            transformer.clearRedirectsForTesting();
            LegacyLevelRenderBridge.register(transformer);

            for (String callback : List.of("EndExtraction", "AfterBlockOutlineExtraction")) {
                assertEquals(LegacyLevelRenderBridge.EXTRACTION_EVENTS + "$" + callback,
                        transformer.getClassRedirects().get(world + "$" + callback), callback + " must name a callback 26.3 has");
            }
            String holder = new String(transformer.getSyntheticClasses().get(LegacyLevelRenderBridge.WORLD_SYNTH),
                    java.nio.charset.StandardCharsets.ISO_8859_1);
            assertTrue(holder.contains(LegacyLevelRenderBridge.EXTRACTION_EVENTS.replace('/', '.')),
                    "the holder must copy the extraction events from their 26.2 holder");
        } finally {
            com.retromod.core.ClassResourceInspector.setOfflineHost(null);
        }
    }

    @Test
    @DisplayName("On a 26.1-shaped host the extraction events stay on LevelRenderEvents")
    void extractionEventsStayOnLevelRenderEventsOn26_1() {
        com.retromod.core.ClassResourceInspector.setOfflineHost(hostWith(LegacyLevelRenderBridge.LEVEL_EVENTS + "$EndExtraction"));
        try {
            transformer.clearRedirectsForTesting();
            LegacyLevelRenderBridge.register(transformer);

            assertEquals(LegacyLevelRenderBridge.LEVEL_EVENTS + "$EndExtraction", transformer.getClassRedirects()
                    .get("net/fabricmc/fabric/api/client/rendering/v1/world/WorldRenderEvents$EndExtraction"));
        } finally {
            com.retromod.core.ClassResourceInspector.setOfflineHost(null);
        }
    }

    @Test
    @DisplayName("On a 26.4 host an old level context's chunk sections come from Fabric API's one context object, not the submit context")
    void levelContextSectionsReachThePolyfillOn26_4() {
        List<String> calls = sectionCallsOnHost("26.4", LegacyLevelRenderBridge.SUBMIT_CONTEXT);

        String polyfill = Opcodes.INVOKESTATIC + " com/retromod/polyfill/minecraft/LegacyWorldRenderContext.sectionsToRender"
                + "(Ljava/lang/Object;)Ljava/lang/Object; then net/minecraft/client/renderer/chunk/ChunkSectionsToRender";
        assertEquals(List.of(polyfill, polyfill), calls,
                "LevelSubmitContext has no sectionsToRender(), so the class redirect alone failed with NoSuchMethodError");
        assertTrue(transformer.getSyntheticClasses().containsKey("com/retromod/polyfill/minecraft/LegacyWorldRenderContext"),
                "the polyfill must ship with the mod that calls it");
    }

    @Test
    @DisplayName("On a 26.3 host an old level context keeps reading its own chunk sections")
    void levelContextSectionsStayOnTheContextOn26_3() {
        List<String> calls = sectionCallsOnHost("26.3", LegacyLevelRenderBridge.LEVEL_CONTEXT);

        String own = Opcodes.INVOKEINTERFACE + " " + LegacyLevelRenderBridge.LEVEL_CONTEXT + ".sectionsToRender"
                + LegacyLevelRenderBridge.SECTIONS + " then none";
        assertEquals(List.of(own, own), calls, "26.3's level context has the sections itself");
    }

    /** Each call in a fixture that reads a level context's sections by both old names, translated for one host. */
    private List<String> sectionCallsOnHost(String host, String hostClass) {
        String saved = com.retromod.core.RetromodVersion.TARGET_MC_VERSION;
        com.retromod.core.RetromodVersion.TARGET_MC_VERSION = host;
        com.retromod.core.ClassResourceInspector.setOfflineHost(hostWith(hostClass));
        try {
            transformer.clearRedirectsForTesting();
            LegacyLevelRenderBridge.register(transformer);
            byte[] out = transformer.transformClass(sectionsFixture(), "probe/Sections");
            List<String> calls = new ArrayList<>();
            for (String name : List.of("sectionsToRender", "sectionState")) {
                MethodInsnNode call = first(method(out, name), MethodInsnNode.class);
                String cast = call.getNext() instanceof TypeInsnNode type && type.getOpcode() == Opcodes.CHECKCAST ? type.desc : "none";
                calls.add(call.getOpcode() + " " + call.owner + "." + call.name + call.desc + " then " + cast);
            }
            return calls;
        } finally {
            com.retromod.core.RetromodVersion.TARGET_MC_VERSION = saved;
            com.retromod.core.ClassResourceInspector.setOfflineHost(null);
        }
    }

    /** A 26.1 to 26.3 mod reading {@code sectionsToRender()}, and a 1.21.9 mod reading {@code sectionState()}, on the level context. */
    private static byte[] sectionsFixture() {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "probe/Sections", null, "java/lang/Object", null);
        for (String name : List.of("sectionsToRender", "sectionState")) {
            MethodVisitor read = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, name,
                    "(L" + LegacyLevelRenderBridge.LEVEL_CONTEXT + ";)V", null, null);
            read.visitCode();
            read.visitVarInsn(Opcodes.ALOAD, 0);
            read.visitMethodInsn(Opcodes.INVOKEINTERFACE, LegacyLevelRenderBridge.LEVEL_CONTEXT, name,
                    LegacyLevelRenderBridge.SECTIONS, true);
            read.visitInsn(Opcodes.POP);
            read.visitInsn(Opcodes.RETURN);
            read.visitMaxs(1, 1);
            read.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** A host class loader that has one empty interface, so a probe for it answers yes. */
    private static ClassLoader hostWith(String internalName) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT, internalName, null,
                "java/lang/Object", null);
        cw.visitEnd();
        byte[] bytes = cw.toByteArray();
        return new ClassLoader(null) {
            @Override
            public java.io.InputStream getResourceAsStream(String name) {
                return name.equals(internalName + ".class") ? new java.io.ByteArrayInputStream(bytes) : null;
            }
        };
    }

    /** {@code holder.FIELD.register(lambda)} with the callback's own method, and a draw that calls matrices() on the context. */
    private static byte[] registration(String holder, String field, String callback, String method, String samDesc) {
        ClassWriter cw = new ClassWriter(0);
        String name = "probe/Registration";
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        MethodVisitor register = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "register", "()V", null, null);
        register.visitCode();
        register.visitFieldInsn(Opcodes.GETSTATIC, holder, field, "Lnet/fabricmc/fabric/api/event/Event;");
        register.visitInvokeDynamicInsn(method, "()L" + holder + "$" + callback + ";",
                new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory",
                        "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                                + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;"
                                + "Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;", false),
                Type.getMethodType(samDesc), new Handle(Opcodes.H_INVOKESTATIC, name, "handle", samDesc, false),
                Type.getMethodType(samDesc));
        register.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/fabricmc/fabric/api/event/Event", "register",
                "(Ljava/lang/Object;)V", false);
        register.visitInsn(Opcodes.RETURN);
        register.visitMaxs(2, 0);
        register.visitEnd();
        String context = Type.getMethodType(samDesc).getArgumentTypes()[0].getInternalName();
        MethodVisitor draw = cw.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "draw", "(L" + context + ";)V", null, null);
        draw.visitCode();
        draw.visitVarInsn(Opcodes.ALOAD, 0);
        draw.visitMethodInsn(Opcodes.INVOKEINTERFACE, context, "matrices", "()Lcom/mojang/blaze3d/vertex/PoseStack;", true);
        draw.visitInsn(Opcodes.POP);
        draw.visitInsn(Opcodes.RETURN);
        draw.visitMaxs(1, 1);
        draw.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    @Test
    void contextProfilerIsReadFromTheGame() {
        // #451: Shimmer's END_MAIN callback reads context.profiler(), which 26.1's context dropped, on every frame.
        MethodNode profiler = method(transformer.transformClass(fixture(), PROBE), "profiler");
        MethodInsnNode call = first(profiler, MethodInsnNode.class);

        assertEquals("com/retromod/polyfill/minecraft/LegacyWorldRenderContext", call.owner);
        assertEquals("profiler", call.name);
        assertTrue(call.getNext() instanceof TypeInsnNode cast
                        && cast.desc.equals("net/minecraft/util/profiling/ProfilerFiller"),
                "the helper returns Object, so the caller's ProfilerFiller type must be restored");
    }

    @Test
    @DisplayName("the 1.21.9 to 1.21.11 extraction context's view and cull projection matrices come from the camera on 26.x")
    void extractionContextMatricesReachTheRebuiltClass() {
        String world = "net/fabricmc/fabric/api/client/rendering/v1/world/WorldExtractionContext";
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "probe/Extraction", null, "java/lang/Object", null);
        MethodVisitor read = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "read", "(L" + world + ";)V", null, null);
        read.visitCode();
        for (String name : new String[]{"viewMatrix", "cullProjectionMatrix"}) {
            read.visitVarInsn(Opcodes.ALOAD, 0);
            read.visitMethodInsn(Opcodes.INVOKEINTERFACE, world, name, "()Lorg/joml/Matrix4fc;", true);
            read.visitInsn(Opcodes.POP);
        }
        read.visitInsn(Opcodes.RETURN);
        read.visitMaxs(1, 1);
        read.visitEnd();
        cw.visitEnd();

        MethodNode out = method(transformer.transformClass(cw.toByteArray(), "probe/Extraction"), "read");
        List<String> calls = new ArrayList<>();
        for (AbstractInsnNode insn : out.instructions) {
            if (insn instanceof MethodInsnNode call) calls.add(call.getOpcode() + " " + call.owner + "." + call.name + call.desc);
        }
        String helper = Opcodes.INVOKESTATIC + " " + LegacyLevelRenderBridge.CONTEXT_MATRICES;
        assertEquals(List.of(helper + ".viewMatrix(Ljava/lang/Object;)Lorg/joml/Matrix4fc;",
                helper + ".cullProjectionMatrix(Ljava/lang/Object;)Lorg/joml/Matrix4fc;"), calls,
                "26.x's extraction context has neither matrix, so the old calls failed with NoSuchMethodError");
        assertTrue(transformer.getSyntheticClasses().containsKey(LegacyLevelRenderBridge.CONTEXT_MATRICES),
                "the rebuilt class must ship with the mod that calls it");
    }

    @Test
    void vertexBufferUploadGoesToTheStandIn() {
        MethodNode upload = method(transformer.transformClass(fixture(), PROBE), "upload");
        MethodInsnNode call = first(upload, MethodInsnNode.class);

        assertEquals(LegacyLevelRenderBridge.VERTEX_BUFFER_POLYFILL, call.owner);
        assertEquals("(Ljava/lang/Object;)V", call.desc);
    }

    private static byte[] fixture() {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, PROBE, null, "java/lang/Object", null);
        String oldEvents = "net/fabricmc/fabric/api/client/rendering/v1/WorldRenderEvents";

        MethodVisitor register = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "register", "()V", null, null);
        register.visitCode();
        register.visitFieldInsn(Opcodes.GETSTATIC, oldEvents, "END", "Lnet/fabricmc/fabric/api/event/Event;");
        register.visitInvokeDynamicInsn("onEnd", "()L" + oldEvents + "$End;",
                new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory",
                        "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                                + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;"
                                + "Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;", false),
                Type.getMethodType("(L" + OLD_CONTEXT + ";)V"),
                new Handle(Opcodes.H_INVOKESTATIC, PROBE, "camera", "(L" + OLD_CONTEXT + ";)V", false),
                Type.getMethodType("(L" + OLD_CONTEXT + ";)V"));
        register.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/fabricmc/fabric/api/event/Event", "register",
                "(Ljava/lang/Object;)V", false);
        register.visitInsn(Opcodes.RETURN);
        register.visitMaxs(2, 0);
        register.visitEnd();

        MethodVisitor camera = cw.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "camera",
                "(L" + OLD_CONTEXT + ";)V", null, null);
        camera.visitCode();
        camera.visitVarInsn(Opcodes.ALOAD, 0);
        camera.visitMethodInsn(Opcodes.INVOKEINTERFACE, OLD_CONTEXT, "camera", "()Lnet/minecraft/client/Camera;", true);
        camera.visitInsn(Opcodes.POP);
        camera.visitInsn(Opcodes.RETURN);
        camera.visitMaxs(1, 1);
        camera.visitEnd();

        MethodVisitor profiler = cw.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "profiler",
                "(L" + OLD_CONTEXT + ";)V", null, null);
        profiler.visitCode();
        profiler.visitVarInsn(Opcodes.ALOAD, 0);
        profiler.visitMethodInsn(Opcodes.INVOKEINTERFACE, OLD_CONTEXT, "profiler",
                "()Lnet/minecraft/util/profiling/ProfilerFiller;", true);
        profiler.visitInsn(Opcodes.POP);
        profiler.visitInsn(Opcodes.RETURN);
        profiler.visitMaxs(1, 1);
        profiler.visitEnd();

        MethodVisitor upload = cw.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "upload",
                "(Lcom/mojang/blaze3d/vertex/VertexBuffer;Lcom/mojang/blaze3d/vertex/MeshData;)V", null, null);
        upload.visitCode();
        upload.visitVarInsn(Opcodes.ALOAD, 0);
        upload.visitVarInsn(Opcodes.ALOAD, 1);
        upload.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "com/mojang/blaze3d/vertex/VertexBuffer", "upload",
                "(Lcom/mojang/blaze3d/vertex/MeshData;)V", false);
        upload.visitInsn(Opcodes.RETURN);
        upload.visitMaxs(2, 2);
        upload.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(byte[] bytes, String name) {
        return read(bytes).methods.stream().filter(m -> m.name.equals(name)).findFirst()
                .orElseThrow(() -> new AssertionError("no method " + name));
    }

    private static <T extends AbstractInsnNode> T first(MethodNode method, Class<T> type) {
        for (AbstractInsnNode insn : method.instructions) {
            if (type.isInstance(insn)) return type.cast(insn);
        }
        throw new AssertionError("no " + type.getSimpleName() + " in " + method.name);
    }
}
