/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.api.fabric;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;

import java.io.InputStream;

/**
 * Bridges 1.21.4-era Fabric world rendering, the {@code v1.WorldRenderEvents} API and the
 * {@code VertexBuffer} drawing that went with it, onto 26.1 and newer hosts.
 *
 * <p>Fabric API 26.1 replaced {@code WorldRenderEvents} with {@code LevelRenderEvents}, renaming
 * every event and its callback method. A plain class redirect left {@code END} and the
 * {@code End} callback unresolved, so a mod's client entrypoint died on its first registration
 * (#296, Phantom Shapes). A synthetic holder now copies the matching live events, and each old
 * callback interface extends its successor with a forwarding default. The mapping follows the
 * position in the frame:
 * <ul>
 *   <li>{@code START} and {@code AFTER_SETUP} to {@code START_MAIN}</li>
 *   <li>{@code BEFORE_ENTITIES} to {@code AFTER_OPAQUE_TERRAIN}</li>
 *   <li>{@code AFTER_ENTITIES} to {@code AFTER_SOLID_FEATURES}</li>
 *   <li>{@code AFTER_TRANSLUCENT} to {@code AFTER_TRANSLUCENT_FEATURES}</li>
 *   <li>{@code BEFORE_DEBUG_RENDER} to {@code BEFORE_GIZMOS}</li>
 *   <li>{@code LAST} and {@code END} to {@code END_MAIN}</li>
 * </ul>
 * {@code BEFORE_BLOCK_OUTLINE} goes to its namesake: the old callback took the client's hit result,
 * which the bridge reads from the client, and a callback whose code fails to link draws the vanilla
 * outline from then on. {@code BLOCK_OUTLINE} changed its contract and stays unmapped.
 *
 * <p>The 1.21.9 to 1.21.11 {@code v1.world.WorldRenderEvents} get the same treatment: events that
 * kept their name and contract go to their namesakes, the four renamed ones through bridges, and the
 * {@code World*Context} types and members take their {@code Level*} names.
 *
 * <p>Context accessors the new context dropped ({@code camera}, {@code frustum}, {@code world},
 * {@code tickCounter}, {@code profiler}) read the same values from the client. {@code VertexBuffer} and its shader
 * calls go to {@link com.retromod.polyfill.minecraft.LegacyVertexBuffer}.
 *
 * <p>Registered from the Fabric 1.21.11 to 26.1 shim, so it only runs on 26.1 and newer hosts.
 */
public final class LegacyLevelRenderBridge {

    private static final String FAPI = "net/fabricmc/fabric/api/client/rendering/v1/";
    static final String OLD_EVENTS = FAPI + "WorldRenderEvents";
    static final String LEVEL_EVENTS = FAPI + "level/LevelRenderEvents";
    static final String EXTRACTION_EVENTS = FAPI + "level/LevelExtractionEvents";
    static final String LEVEL_CONTEXT = FAPI + "level/LevelRenderContext";
    private static final String TERRAIN_CONTEXT = FAPI + "level/LevelTerrainRenderContext";
    private static final String EXTRACTION_CONTEXT = FAPI + "level/LevelExtractionContext";
    private static final String ABSTRACT_CONTEXT = FAPI + "level/AbstractLevelRenderContext";
    static final String SUBMIT_CONTEXT = FAPI + "level/LevelSubmitContext";
    static final String RENDER_PASS_CONTEXT = FAPI + "level/LevelRenderPassRenderContext";
    private static final String TRANSLUCENT_CONTEXT = FAPI + "level/LevelTranslucentRenderContext";
    static final String SYNTH = "com/retromod/generated/legacyevents/WorldRenderEvents";
    static final String WORLD_EVENTS = FAPI + "world/WorldRenderEvents";
    static final String WORLD_SYNTH = "com/retromod/generated/legacyevents/world/WorldRenderEvents";
    static final String HIT_RESULT = "net/minecraft/world/phys/HitResult";
    static final String OUTLINE_STATE = "net/minecraft/client/renderer/state/level/BlockOutlineRenderState";
    static final String SECTIONS = "()Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;";

    private static final String CONTEXT_POLYFILL = "com/retromod/polyfill/minecraft/LegacyWorldRenderContext";
    static final String CONTEXT_MATRICES = com.retromod.shim.common.RebuiltApiClasses.ROOT
            + "minecraft/client/LegacyLevelContextMatrices";
    static final String VERTEX_BUFFER_POLYFILL = "com/retromod/polyfill/minecraft/LegacyVertexBuffer";

    /** {old field, old callback, old method, new field, new callback, new method, new context, new context from 26.4}. */
    private static final String[][] EVENTS = {
        {"START", "Start", "onStart", "START_MAIN", "StartMain", "startMain", TERRAIN_CONTEXT, RENDER_PASS_CONTEXT},
        {"AFTER_SETUP", "AfterSetup", "afterSetup", "START_MAIN", "StartMain", "startMain", TERRAIN_CONTEXT, RENDER_PASS_CONTEXT},
        {"BEFORE_ENTITIES", "BeforeEntities", "beforeEntities",
            "AFTER_OPAQUE_TERRAIN", "AfterOpaqueTerrain", "afterOpaqueTerrain", TERRAIN_CONTEXT, RENDER_PASS_CONTEXT},
        {"AFTER_ENTITIES", "AfterEntities", "afterEntities",
            "AFTER_SOLID_FEATURES", "AfterSolidFeatures", "afterSolidFeatures", LEVEL_CONTEXT, RENDER_PASS_CONTEXT},
        {"AFTER_TRANSLUCENT", "AfterTranslucent", "afterTranslucent",
            "AFTER_TRANSLUCENT_FEATURES", "AfterTranslucentFeatures", "afterTranslucentFeatures", LEVEL_CONTEXT,
            TRANSLUCENT_CONTEXT},
        {"BEFORE_DEBUG_RENDER", "DebugRender", "beforeDebugRender",
            "BEFORE_GIZMOS", "BeforeGizmos", "beforeGizmos", LEVEL_CONTEXT, SUBMIT_CONTEXT},
        {"LAST", "Last", "onLast", "END_MAIN", "EndMain", "endMain", LEVEL_CONTEXT, RENDER_PASS_CONTEXT},
        {"END", "End", "onEnd", "END_MAIN", "EndMain", "endMain", LEVEL_CONTEXT, RENDER_PASS_CONTEXT},
    };

    /** The 1.21.9 to 1.21.11 events 26.1 renamed, in the same shape as {@link #EVENTS}. */
    private static final String[][] WORLD_RENAMED = {
        {"BEFORE_ENTITIES", "BeforeEntities", "beforeEntities",
            "AFTER_OPAQUE_TERRAIN", "AfterOpaqueTerrain", "afterOpaqueTerrain", TERRAIN_CONTEXT, RENDER_PASS_CONTEXT},
        {"AFTER_ENTITIES", "AfterEntities", "afterEntities",
            "AFTER_SOLID_FEATURES", "AfterSolidFeatures", "afterSolidFeatures", LEVEL_CONTEXT, RENDER_PASS_CONTEXT},
        {"BEFORE_DEBUG_RENDER", "DebugRender", "beforeDebugRender",
            "BEFORE_GIZMOS", "BeforeGizmos", "beforeGizmos", LEVEL_CONTEXT, SUBMIT_CONTEXT},
        {"BEFORE_TRANSLUCENT", "BeforeTranslucent", "beforeTranslucent",
            "BEFORE_TRANSLUCENT_TERRAIN", "BeforeTranslucentTerrain", "beforeTranslucentTerrain", LEVEL_CONTEXT,
            TRANSLUCENT_CONTEXT},
    };

    /**
     * {field, callback, method, context, context from 26.4}: the 1.21.9 to 1.21.11 events whose name, callback and
     * arguments 26.1 kept. A context from 26.4 marks a callback Fabric API 26.4 calls with another context type.
     */
    private static final String[][] WORLD_KEPT = {
        {"START_MAIN", "StartMain", "startMain", TERRAIN_CONTEXT, RENDER_PASS_CONTEXT},
        {"BEFORE_BLOCK_OUTLINE", "BeforeBlockOutline", "beforeBlockOutline", LEVEL_CONTEXT, null},
        {"END_MAIN", "EndMain", "endMain", LEVEL_CONTEXT, RENDER_PASS_CONTEXT},
    };

    /** The kept extraction events, which 26.2 moved to their own holder with the same callbacks. */
    private static final String[][] WORLD_EXTRACTION = {
        {"END_EXTRACTION", "EndExtraction"},
        {"AFTER_BLOCK_OUTLINE_EXTRACTION", "AfterBlockOutlineExtraction"},
    };

    private LegacyLevelRenderBridge() {}

    public static void register(RetromodTransformer t) {
        // Fabric API 26.4 dropped LevelRenderContext; its submit context keeps the pose stack and node collector.
        if (hostSplitsLevelContext()) t.registerClassRedirect(LEVEL_CONTEXT, SUBMIT_CONTEXT);
        registerEvents(t);
        registerWorldEvents(t);
        registerContextAccessors(t);
        registerWorldContexts(t);
        registerVertexBuffer(t);
    }

    private static void registerEvents(RetromodTransformer t) {
        boolean split = hostSplitsLevelContext();
        String[][] holderFields = new String[EVENTS.length + 1][];
        for (int i = 0; i < EVENTS.length; i++) {
            String[] row = EVENTS[i];
            holderFields[i] = new String[]{row[0], LEVEL_EVENTS.replace('/', '.'), row[3]};
            String callback = SYNTH + "$" + row[1];
            t.registerSyntheticClass(callback,
                    callbackBridge(callback, LEVEL_EVENTS + "$" + row[4], row[2], row[5], split ? row[7] : row[6]));
            t.registerClassRedirect(OLD_EVENTS + "$" + row[1], callback);
        }
        // The old block outline callback took the hit result, which 26.x replaced with the outline's render state.
        holderFields[EVENTS.length] = new String[]{"BEFORE_BLOCK_OUTLINE", LEVEL_EVENTS.replace('/', '.'), "BEFORE_BLOCK_OUTLINE"};
        String outline = SYNTH + "$BeforeBlockOutline";
        embed(t, CONTEXT_POLYFILL);
        t.registerSyntheticClass(outline, blockOutlineBridge(outline));
        t.registerClassRedirect(OLD_EVENTS + "$BeforeBlockOutline", outline);
        t.registerSyntheticClass(SYNTH, SamBridgeSynthetics.eventHolder(SYNTH, holderFields));
        t.registerClassRedirect(OLD_EVENTS, SYNTH);
    }

    /** The 1.21.9 to 1.21.11 world package: a holder of the live events, with bridges for the renamed ones. */
    private static void registerWorldEvents(RetromodTransformer t) {
        boolean split = hostSplitsLevelContext();
        String[][] holderFields = new String[WORLD_RENAMED.length + WORLD_KEPT.length + WORLD_EXTRACTION.length][];
        int i = 0;
        for (String[] row : WORLD_RENAMED) {
            holderFields[i++] = new String[]{row[0], LEVEL_EVENTS.replace('/', '.'), row[3]};
            String callback = WORLD_SYNTH + "$" + row[1];
            t.registerSyntheticClass(callback,
                    callbackBridge(callback, LEVEL_EVENTS + "$" + row[4], row[2], row[5], split ? row[7] : row[6]));
            t.registerClassRedirect(WORLD_EVENTS + "$" + row[1], callback);
        }
        // A kept callback is the host's own interface once its context types take their level names.
        for (String[] row : WORLD_KEPT) {
            holderFields[i++] = new String[]{row[0], LEVEL_EVENTS.replace('/', '.'), row[0]};
            String kept = LEVEL_EVENTS + "$" + row[1];
            // Fabric API 26.4 passes StartMain and EndMain a render pass context, so the old callback gets a bridge.
            if (split && row[4] != null) {
                String callback = WORLD_SYNTH + "$" + row[1];
                String oldContext = row[3].equals(LEVEL_CONTEXT) ? SUBMIT_CONTEXT : row[3];
                t.registerSyntheticClass(callback, callbackBridge(callback, kept, row[2], row[2], oldContext, row[4]));
                kept = callback;
            }
            t.registerClassRedirect(WORLD_EVENTS + "$" + row[1], kept);
        }
        String extraction = extractionEventsOwner();
        for (String[] row : WORLD_EXTRACTION) {
            holderFields[i++] = new String[]{row[0], extraction.replace('/', '.'), row[0]};
            t.registerClassRedirect(WORLD_EVENTS + "$" + row[1], extraction + "$" + row[1]);
        }
        t.registerSyntheticClass(WORLD_SYNTH, SamBridgeSynthetics.eventHolder(WORLD_SYNTH, holderFields));
        t.registerClassRedirect(WORLD_EVENTS, WORLD_SYNTH);
    }

    /** The class whose callbacks the extraction events take: 26.1 keeps them on LevelRenderEvents, 26.2 moved them. */
    static String extractionEventsOwner() {
        if (ClassResourceInspector.exists(LEVEL_EVENTS + "$EndExtraction")) return LEVEL_EVENTS;
        if (ClassResourceInspector.exists(EXTRACTION_EVENTS + "$EndExtraction")) return EXTRACTION_EVENTS;
        // Without the host's Fabric API to read, the host version decides.
        return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, "26.2") >= 0 ? EXTRACTION_EVENTS : LEVEL_EVENTS;
    }

    /** Whether the host's Fabric API split LevelRenderContext into a submit context and render pass contexts, as 26.4's did. */
    static boolean hostSplitsLevelContext() {
        if (ClassResourceInspector.exists(LEVEL_CONTEXT)) return false;
        if (ClassResourceInspector.exists(SUBMIT_CONTEXT)) return true;
        // Without the host's Fabric API to read, the host version decides.
        return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, "26.4") >= 0;
    }

    /** The context an old callback takes on this host: the full level context, or 26.4's submit context. */
    static String levelContext() {
        return hostSplitsLevelContext() ? SUBMIT_CONTEXT : LEVEL_CONTEXT;
    }

    /** An old callback taking the host's full level context; see the six-argument form. */
    static byte[] callbackBridge(String synth, String successor, String oldMethod, String newMethod,
            String newContext) {
        return callbackBridge(synth, successor, oldMethod, newMethod, levelContext(), newContext);
    }

    /**
     * An old callback interface extending its successor. The old method stays the single
     * abstract method, so a mod's lambda still links; the successor's method forwards to it,
     * casting its context to the old one, which Fabric API's single implementation also is.
     */
    static byte[] callbackBridge(String synth, String successor, String oldMethod, String newMethod,
            String oldContext, String newContext) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE,
                synth, null, "java/lang/Object", new String[]{successor});
        String oldDesc = "(L" + oldContext + ";)V";
        cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, oldMethod, oldDesc, null, null).visitEnd();
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, newMethod, "(L" + newContext + ";)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        if (!oldContext.equals(newContext)) mv.visitTypeInsn(Opcodes.CHECKCAST, oldContext);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, synth, oldMethod, oldDesc, true);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /**
     * The old block outline callback as a subinterface of the host's. Fabric calls the host method,
     * which asks the old one with the client's hit result. Old code that fails to link, such as an old
     * buffer call in a placement preview, is logged once and leaves the vanilla outline from then on.
     */
    static byte[] blockOutlineBridge(String synth) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        String successor = LEVEL_EVENTS + "$BeforeBlockOutline";
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE,
                synth, null, "java/lang/Object", new String[]{successor});
        // Fabric API 26.4 passes its submit context where earlier versions passed LevelRenderContext.
        String context = levelContext();
        String oldDesc = "(L" + context + ";L" + HIT_RESULT + ";)Z";
        cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "beforeBlockOutline", oldDesc, null, null).visitEnd();

        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "beforeBlockOutline",
                "(L" + context + ";L" + OUTLINE_STATE + ";)Z", null, null);
        mv.visitCode();
        org.objectweb.asm.Label start = new org.objectweb.asm.Label();
        org.objectweb.asm.Label end = new org.objectweb.asm.Label();
        org.objectweb.asm.Label failed = new org.objectweb.asm.Label();
        org.objectweb.asm.Label run = new org.objectweb.asm.Label();
        mv.visitTryCatchBlock(start, end, failed, "java/lang/LinkageError");
        // A callback that failed before is skipped, so the vanilla outline draws.
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, CONTEXT_POLYFILL, "isBroken", "(Ljava/lang/Object;)Z", false);
        mv.visitJumpInsn(Opcodes.IFEQ, run);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitLabel(run);
        mv.visitFrame(Opcodes.F_SAME, 0, null, 0, null);
        mv.visitLabel(start);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, CONTEXT_POLYFILL, "hitResult", "()Ljava/lang/Object;", false);
        mv.visitTypeInsn(Opcodes.CHECKCAST, HIT_RESULT);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, synth, "beforeBlockOutline", oldDesc, true);
        mv.visitLabel(end);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitLabel(failed);
        mv.visitFrame(Opcodes.F_SAME1, 0, null, 1, new Object[]{"java/lang/LinkageError"});
        mv.visitVarInsn(Opcodes.ASTORE, 3);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 3);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, CONTEXT_POLYFILL, "markBroken", "(Ljava/lang/Object;Ljava/lang/Throwable;)V", false);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void registerContextAccessors(RetromodTransformer t) {
        embed(t, CONTEXT_POLYFILL);
        t.registerMethodRedirect(LEVEL_CONTEXT, "matrixStack", "()Lcom/mojang/blaze3d/vertex/PoseStack;",
                LEVEL_CONTEXT, "poseStack", "()Lcom/mojang/blaze3d/vertex/PoseStack;");
        t.registerMethodRedirect(LEVEL_CONTEXT, "worldRenderer", "()Lnet/minecraft/client/renderer/LevelRenderer;",
                LEVEL_CONTEXT, "levelRenderer", "()Lnet/minecraft/client/renderer/LevelRenderer;");
        String[][] accessors = {
            {"camera", "()Lnet/minecraft/client/Camera;"},
            {"frustum", "()Lnet/minecraft/client/renderer/culling/Frustum;"},
            {"world", "()Lnet/minecraft/client/multiplayer/ClientLevel;"},
            {"tickCounter", "()Lnet/minecraft/client/DeltaTracker;"},
            {"profiler", "()Lnet/minecraft/util/profiling/ProfilerFiller;"},
        };
        for (String[] accessor : accessors) {
            // Receiver-as-first-argument shape: the transformer devirtualizes and casts back.
            t.registerMethodRedirect(LEVEL_CONTEXT, accessor[0], accessor[1],
                    CONTEXT_POLYFILL, accessor[0], "(Ljava/lang/Object;)Ljava/lang/Object;");
        }
    }

    /** The 1.21.9 to 1.21.11 {@code World*Context} types and the members 26.1 renamed or dropped. */
    private static void registerWorldContexts(RetromodTransformer t) {
        t.registerClassRedirect(FAPI + "world/WorldTerrainRenderContext", TERRAIN_CONTEXT);
        t.registerClassRedirect(FAPI + "world/WorldExtractionContext", EXTRACTION_CONTEXT);
        t.registerClassRedirect(FAPI + "world/AbstractWorldRenderContext", ABSTRACT_CONTEXT);
        String poseStack = "()Lcom/mojang/blaze3d/vertex/PoseStack;";
        t.registerMethodRedirect(LEVEL_CONTEXT, "matrices", poseStack, LEVEL_CONTEXT, "poseStack", poseStack);
        String collector = "()Lnet/minecraft/client/renderer/SubmitNodeCollector;";
        t.registerMethodRedirect(LEVEL_CONTEXT, "commandQueue", collector, LEVEL_CONTEXT, "submitNodeCollector", collector);
        // 26.1 named the buffer source bufferSource(); from 26.2 RenderBufferSynthetics answers consumers() with its stand-in.
        String buffers = "()Lnet/minecraft/client/renderer/MultiBufferSource;";
        t.registerMethodRedirect(LEVEL_CONTEXT, "consumers", buffers, LEVEL_CONTEXT, "bufferSource", buffers);
        // Members of the shared base are called through whichever context type the mod named.
        String levelRenderer = "()Lnet/minecraft/client/renderer/LevelRenderer;";
        String levelState = "()Lnet/minecraft/client/renderer/state/level/LevelRenderState;";
        for (String owner : new String[]{ABSTRACT_CONTEXT, TERRAIN_CONTEXT, EXTRACTION_CONTEXT, LEVEL_CONTEXT}) {
            if (!owner.equals(LEVEL_CONTEXT)) {
                t.registerMethodRedirect(owner, "worldRenderer", levelRenderer, owner, "levelRenderer", levelRenderer);
            }
            t.registerMethodRedirect(owner, "worldState", levelState, owner, "levelState", levelState);
        }
        t.registerMethodRedirect(TERRAIN_CONTEXT, "sectionState", SECTIONS, TERRAIN_CONTEXT, "sectionsToRender", SECTIONS);
        registerLevelSections(t);
        t.registerMethodRedirect(EXTRACTION_CONTEXT, "world", "()Lnet/minecraft/client/multiplayer/ClientLevel;",
                EXTRACTION_CONTEXT, "level", "()Lnet/minecraft/client/multiplayer/ClientLevel;");
        t.registerMethodRedirect(EXTRACTION_CONTEXT, "tickCounter", "()Lnet/minecraft/client/DeltaTracker;",
                EXTRACTION_CONTEXT, "deltaTracker", "()Lnet/minecraft/client/DeltaTracker;");
        t.registerMethodRedirect(EXTRACTION_CONTEXT, "frustum", "()Lnet/minecraft/client/renderer/culling/Frustum;",
                CONTEXT_POLYFILL, "frustum", "(Ljava/lang/Object;)Ljava/lang/Object;");
        t.registerMethodRedirect(EXTRACTION_CONTEXT, "blockOutlines", "()Z", CONTEXT_POLYFILL, "blockOutlines",
                "(Ljava/lang/Object;)Z");
        registerExtractionMatrices(t);
    }

    /** The level context's chunk sections, under its 1.21.9 name {@code sectionState()} and its 26.1 name {@code sectionsToRender()}. */
    private static void registerLevelSections(RetromodTransformer t) {
        if (!hostSplitsLevelContext()) {
            t.registerMethodRedirect(LEVEL_CONTEXT, "sectionState", SECTIONS, LEVEL_CONTEXT, "sectionsToRender", SECTIONS);
            return;
        }
        // Old level context calls reach 26.4's submit context, which has no sections. Every level event still passes
        // Fabric API's one context object, which has them, so the polyfill reads them from it.
        embed(t, CONTEXT_POLYFILL);
        for (String name : new String[]{"sectionState", "sectionsToRender"}) {
            t.registerMethodRedirect(LEVEL_CONTEXT, name, SECTIONS, CONTEXT_POLYFILL, "sectionsToRender",
                    "(Ljava/lang/Object;)Ljava/lang/Object;");
        }
    }

    /** The extraction context's {@code viewMatrix()} and {@code cullProjectionMatrix()}, which 26.1 dropped; the camera still has both. */
    static void registerExtractionMatrices(RetromodTransformer t) {
        String matrix = "()Lorg/joml/Matrix4fc;";
        ClassNode host = ClassResourceInspector.read(EXTRACTION_CONTEXT);
        if (host != null && host.methods.stream().anyMatch(m -> m.name.equals("viewMatrix") && m.desc.equals(matrix))) return;
        com.retromod.shim.common.RebuiltApiClasses.registerTree(t, CONTEXT_MATRICES);
        // The class redirect may reach a call before or after this lookup, so both owners are keyed.
        for (String owner : new String[]{FAPI + "world/WorldExtractionContext", EXTRACTION_CONTEXT}) {
            for (String name : new String[]{"viewMatrix", "cullProjectionMatrix"}) {
                t.registerMethodRedirect(owner, name, matrix, CONTEXT_MATRICES, name, "(Ljava/lang/Object;)Lorg/joml/Matrix4fc;", true);
            }
        }
    }

    private static void registerVertexBuffer(RetromodTransformer t) {
        String vbo = VERTEX_BUFFER_POLYFILL;
        for (String part : new String[]{"", "$Usage", "$Shader", "$CoreShaders", "$Draw"}) {
            embed(t, vbo + part);
        }
        t.registerClassRedirect("com/mojang/blaze3d/vertex/VertexBuffer", vbo);
        t.registerClassRedirect("com/mojang/blaze3d/buffers/BufferUsage", vbo + "$Usage");
        t.registerClassRedirect("net/minecraft/client/renderer/ShaderProgram", vbo + "$Shader");
        t.registerClassRedirect("net/minecraft/client/renderer/CoreShaders", vbo + "$CoreShaders");

        String mesh = "Lcom/mojang/blaze3d/vertex/MeshData;";
        t.registerMethodRedirect(vbo, "upload", "(" + mesh + ")V", vbo, "upload", "(Ljava/lang/Object;)V");
        for (String program : new String[]{"com/mojang/blaze3d/opengl/GlProgram",
                "net/minecraft/client/renderer/CompiledShaderProgram"}) {
            t.registerMethodRedirect(vbo, "drawWithShader",
                    "(Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;L" + program + ";)V",
                    vbo, "drawWithShader", "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V");
            t.registerMethodRedirect("com/mojang/blaze3d/systems/RenderSystem", "getShader",
                    "()L" + program + ";", vbo, "getShader", "()Ljava/lang/Object;");
            t.registerMethodRedirect("com/mojang/blaze3d/systems/RenderSystem", "setShader",
                    "(L" + vbo + "$Shader;)L" + program + ";", vbo, "setShader",
                    "(Ljava/lang/Object;)Ljava/lang/Object;");
            t.registerMethodRedirect("com/mojang/blaze3d/systems/RenderSystem", "setShader",
                    "(Lnet/minecraft/client/renderer/ShaderProgram;)L" + program + ";", vbo, "setShader",
                    "(Ljava/lang/Object;)Ljava/lang/Object;");
        }
        t.registerMethodRedirect("com/mojang/blaze3d/systems/RenderSystem", "getProjectionMatrix",
                "()Lorg/joml/Matrix4f;", vbo, "getProjectionMatrix", "()Ljava/lang/Object;");
    }

    /** Ships one of Retromod's own polyfill classes with the mods that reference it. */
    private static void embed(RetromodTransformer t, String internalName) {
        if (t.getSyntheticClasses().containsKey(internalName)) return;
        try (InputStream in = LegacyLevelRenderBridge.class.getClassLoader()
                .getResourceAsStream(internalName + ".class")) {
            if (in != null) t.registerSyntheticClass(internalName, in.readAllBytes());
        } catch (Exception e) {
            // Retromod's own jar always carries the class; a miss leaves the jar-resident copy.
        }
    }
}
