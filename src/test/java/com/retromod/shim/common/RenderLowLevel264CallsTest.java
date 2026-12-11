/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.BasicVerifier;
import org.objectweb.asm.tree.analysis.SimpleVerifier;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Calls a mod built for 26.3 makes into GUI render states, id mappers, quads, meshes, particles, fog and atlases reach 26.4's shapes. */
class RenderLowLevel264CallsTest {

    private static final String OLD_PIPELINE = "Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;";
    private static final String PIPELINE = "Lcom/mojang/blaze3d/pipeline/RenderPipeline;";
    private static final String STATES = LegacyGuiRenderStates264.STATES;
    private static final String GUI_STATE = LegacyGuiRenderStates264.STATE;
    private static final String GUI_PIPELINE = "Lnet/minecraft/client/gui/GuiPipeline;";
    private static final String TEXTURES = "Lnet/minecraft/client/gui/render/TextureSetup;";
    private static final String RECT = "Lnet/minecraft/client/gui/navigation/ScreenRectangle;";
    private static final String BLIT_ARGS = TEXTURES + "Lorg/joml/Matrix3x2f;IIIIFFFFI" + RECT;
    private static final String QUAD = LegacyVertex264.QUAD;
    private static final String MESH = LegacyVertex264.MESH;

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        ClassResourceInspector.setOfflineHost(null);
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.setModSourceVersion(null);
        t.clearRedirectsForTesting();
    }

    @Test
    void anOldBlitStateIsBuiltFromAGuiPipelineAndItsPipelineReadsBack() {
        RetromodTransformer t = registered();
        ClassNode mod = read(t.transformClass(guiStateCalls(), "probe/GuiStateCalls"));
        String helper = LegacyGuiRenderStates264.HELPER;

        assertTrue(calls(method(mod, "blit"), helper, "blit", "(" + PIPELINE + BLIT_ARGS + ")L" + STATES + "BlitRenderState;"),
                "26.4's blit state takes a GuiPipeline, which the helper makes from the old pipeline");
        assertFalse(constructs(method(mod, "blit"), STATES + "BlitRenderState"), "the old constructor call is gone");
        assertTrue(calls(method(mod, "read"), helper, "pipeline", "(L" + GUI_STATE + ";)" + PIPELINE),
                "the state answers a GuiPipeline now, whose render pipeline the old read gets");
        assertVerifies(t.getSyntheticClasses().get(helper));
    }

    @Test
    void aModsOwnGuiStateGetsTheGuiPipelineMethod26_4Calls() {
        RetromodTransformer t = registered();
        ClassNode state = read(t.transformClass(ownGuiState("probe/OwnState", OLD_PIPELINE, false), "probe/OwnState"));

        MethodNode bridge = method(state, "pipeline", "()" + GUI_PIPELINE);
        assertNotNull(bridge, "26.4's GUI renderer calls pipeline() for a GuiPipeline, which the old state lacked");
        assertTrue(calls(bridge, "probe/OwnState", "pipeline", "()" + PIPELINE), "the bridge asks the state's own pipeline");
        assertTrue(calls(bridge, LegacyGuiRenderStates264.GUI_PIPELINES, "of", "(" + PIPELINE + ")" + GUI_PIPELINE),
                "and wraps it the way the old GUI draw calls are wrapped");
        assertNotNull(method(state, "pipeline", "()" + PIPELINE), "the old method stays for the mod's own calls");
        assertVerifies(t.transformClass(ownGuiState("probe/OwnState", OLD_PIPELINE, false), "probe/OwnState"));
    }

    @Test
    void theGuiStateRepairLeavesMixinsAndOtherClassesAlone() {
        byte[] mixin = ownGuiState("probe/StateMixin", PIPELINE, true);
        assertArrayEquals(mixin, LegacyGuiRenderStates264.apply(mixin, name -> null), "a mixin merges into a state that has the method");
        byte[] state = ownGuiState("probe/OwnState", PIPELINE, false);
        assertFalse(java.util.Arrays.equals(state, LegacyGuiRenderStates264.apply(state, name -> null)), "the same class, not a mixin, is repaired");
        byte[] plain = guiStateCalls();
        assertArrayEquals(plain, LegacyGuiRenderStates264.apply(plain, name -> null));
    }

    @Test
    void aGuiStateWhoseIntermediaryParentImplementsTheInterfaceGetsTheBridge() {
        RetromodTransformer t = registered();
        // What the intermediary map does for a Fabric mod built for 1.21.6 to 1.21.11.
        t.registerClassRedirect("net/minecraft/class_11244", GUI_STATE);
        byte[] parent = abstractGuiState("probe/BaseState", "net/minecraft/class_11244");
        byte[] child = childGuiState("probe/ChildState", "probe/BaseState");

        byte[] repaired;
        try (RetromodTransformer.JarClassBytesScope ignored =
                t.pushJarClassBytesProvider(name -> name.equals("probe/BaseState") ? parent : null)) {
            repaired = LegacyGuiRenderStates264.apply(child);
        }
        assertNotNull(method(read(repaired), "pipeline", "()" + GUI_PIPELINE),
                "the parent's interface is read by the name the class pass gives it");
    }

    @Test
    void anAtlasBuiltTheOldWayPassesToTheOldRegisterOn26_4sHierarchy() {
        RetromodTransformer t = registered();
        t.setModSourceVersion("26.3");
        byte[] mod = t.transformClass(atlasRegistration(), "probe/AtlasRegistration");

        assertTrue(calls(method(read(mod), "register"), LegacyTextureCalls264.TEXTURES, "register", null),
                "26.4's texture manager has no register for an old texture");
        // 26.4's TextureAtlas extends Object, so a helper typed for an old texture would fail verification at class load.
        assertVerifiesWhereEveryClassExtendsObject(mod);
    }

    @Test
    void onlyAModBuiltBefore26_4ReadsTheOldTextureMap() {
        RetromodTransformer t = registered();
        t.setModSourceVersion("26.3");
        ClassNode old = read(t.transformClass(atlasRegistration(), "probe/AtlasRegistration"));
        assertTrue(calls(method(old, "paths"), LegacyTextureCalls264.TEXTURES, "byPath", null),
                "26.4's byPath holds texture entries, which an old mod casts to an old texture");

        t.setModSourceVersion("26.4");
        ClassNode current = read(t.transformClass(atlasRegistration(), "probe/AtlasRegistration"));
        assertFalse(calls(method(current, "paths"), LegacyTextureCalls264.TEXTURES, "byPath", null),
                "a mod built for 26.4 reads the host's own map");
    }

    @Test
    void oldIdMapperReadsGetAMapperOverTheClientRegistry() {
        RetromodTransformer t = registered();
        ClassNode mod = read(t.transformClass(idMapperReads(), "probe/IdMappers"));
        String helper = LegacyItemModelMappers264.HELPER;

        for (String[] mapper : LegacyItemModelMappers264.MAPPERS) {
            String name = mapper[1];
            assertTrue(calls(method(mod, name), helper, name, LegacyItemModelMappers264.MAPPER_GETTER),
                    "26.4 removed " + mapper[0] + ".ID_MAPPER for a client registry");
        }
        assertVerifies(t.getSyntheticClasses().get(helper));
    }

    @Test
    void oldPerVertexQuadColorsGoThroughTheBrightness26_4Keeps() {
        RetromodTransformer t = registered();
        t.setModSourceVersion("26.3");
        ClassNode mod = read(t.transformClass(quadCalls(), "probe/QuadCalls"));
        String helper = LegacyVertex264.QUADS_HELPER;
        String quad = "L" + QUAD + ";";

        assertTrue(calls(method(mod, "get"), helper, "getColor", "(" + quad + "I)I"));
        assertTrue(calls(method(mod, "shade"), helper, "setColor", "(" + quad + "II)V"));
        assertTrue(calls(method(mod, "tint"), helper, "multiplyColor", "(" + quad + "I)V"));
        assertTrue(calls(method(mod, "scale"), helper, "scaleColor", "(" + quad + "F)V"));
        assertTrue(calls(method(mod, "reset"), helper, "setColor", "(" + quad + "I)V"),
                "26.3's setColor(int) also reset each vertex's shade, which 26.4's does not");
        assertVerifies(t.getSyntheticClasses().get(helper));
    }

    @Test
    void aModBuiltFor26_4KeepsItsSetColor() {
        RetromodTransformer t = registered();
        t.setModSourceVersion("26.4");
        ClassNode mod = read(t.transformClass(quadCalls(), "probe/QuadCalls"));

        assertTrue(calls(method(mod, "reset"), QUAD, "setColor", "(I)V"), "a 26.4 mod means 26.4's setColor");
    }

    @Test
    void oldMeshSortsAndDrawStateFormatsReachTheRebuiltMeshes() {
        RetromodTransformer t = registered();
        t.setModSourceVersion("26.3");
        ClassNode mod = read(t.transformClass(meshCalls(), "probe/MeshCalls"));
        String helper = LegacyVertex264.MESH_HELPER;
        String drawState = "L" + LegacyVertex264.DRAW_STATE + ";";

        assertTrue(calls(method(mod, "sort"), helper, "sortQuads", null), "26.4's sort reads only terrain's per-face data");
        assertTrue(calls(method(mod, "build"), helper, "build", "(L" + LegacyVertex264.BUILDER + ";)L" + MESH + ";"),
                "the built mesh remembers the builder's format");
        assertTrue(calls(method(mod, "format"), helper, "format", "(" + drawState + ")" + LegacyVertex264.FORMAT),
                "26.4's draw state has no format");
        assertTrue(calls(method(mod, "state"), helper, "drawState", null), "26.4's draw state takes no format");
        assertVerifies(t.getSyntheticClasses().get(helper));
    }

    @Test
    void oldParticleLayersEquipmentLayersAndFogReachTheir26_4Shapes() {
        RetromodTransformer t = registered();
        ClassNode mod = read(t.transformClass(rendererCalls(), "probe/RendererCalls"));

        assertTrue(calls(method(mod, "layer"), LegacyRendererCalls264.PARTICLES, "layer", null),
                "26.4's layer takes a pipeline per transparency stage");
        assertTrue(calls(method(mod, "layerPipeline"), LegacyRendererCalls264.PARTICLES, "pipeline", null));
        MethodNode equipment = method(mod, "equipment");
        assertTrue(calls(equipment, LegacyRendererCalls264.EQUIPMENT, "renderLayers", null), "the host method keeps its name");
        assertTrue(endsWithPopBeforeReturn(equipment), "the count 26.4 returns is dropped for the old void call");
        assertTrue(calls(method(mod, "fog"), LegacyRendererCalls264.FOG, "setupFog", null),
                "26.4's setupFog takes the boss fog flag the old one read itself");
        assertVerifies(t.getSyntheticClasses().get(LegacyRendererCalls264.PARTICLES));
        assertVerifies(t.getSyntheticClasses().get(LegacyRendererCalls264.FOG));
    }

    @Test
    void oldMapSpearHandAndBabyModelCallsReachTheir26_4Shapes() {
        RetromodTransformer t = registered();
        ClassNode mod = read(t.transformClass(drawCalls(), "probe/DrawCalls"));

        assertTrue(calls(method(mod, "map"), "net/minecraft/client/renderer/MapRenderer", "submit", null), "26.4 renamed render to submit");
        assertTrue(calls(method(mod, "spear"), "net/minecraft/client/model/effects/SpearAnimations", "firstPersonAttack",
                "(FLcom/mojang/blaze3d/vertex/PoseStack;I)V"), "the arm 26.3 never read is dropped");
        assertTrue(calls(method(mod, "hand"), LegacyRendererCalls264.FIRST_PERSON, "renderMapHand", null),
                "the private submitMapHand is reached through the helper, since the mod widened the old name");
        assertTrue(constructs(method(mod, "baby"), LegacyRendererCalls264.BABY), "26.4 removed the baby transform");
        assertVerifies(t.getSyntheticClasses().get(LegacyRendererCalls264.FIRST_PERSON));
        assertVerifies(t.getSyntheticClasses().get(LegacyRendererCalls264.BABY));
    }

    @Test
    void oldAtlasAndTextureManagerReadsReachTheRebuiltTextures() {
        RetromodTransformer t = registered();
        ClassNode mod = read(t.transformClass(textureCalls(), "probe/TextureCalls"));
        String atlases = LegacyTextureCalls264.ATLASES;

        assertTrue(calls(method(mod, "view"), atlases, "getTextureView", null), "26.4's atlas is no longer a texture");
        assertTrue(calls(method(mod, "width"), atlases, "getWidth", null));
        assertTrue(calls(method(mod, "tick"), LegacyTextureCalls264.TEXTURES, "tick", null), "26.4's texture manager has no tick");
        assertTrue(calls(method(mod, "tickables"), LegacyTextureCalls264.TEXTURES, "tickableTextures", null));
        assertVerifies(t.getSyntheticClasses().get(atlases));
    }

    // ---- Mods written against 26.3 ----

    /** Builds a blit state the 26.3 way and reads a state's pipeline. */
    private static byte[] guiStateCalls() {
        ClassWriter cw = writer("probe/GuiStateCalls");
        MethodVisitor blit = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "blit", "()Ljava/lang/Object;", null, null);
        blit.visitCode();
        blit.visitTypeInsn(Opcodes.NEW, STATES + "BlitRenderState");
        blit.visitInsn(Opcodes.DUP);
        blit.visitInsn(Opcodes.ACONST_NULL);
        blit.visitInsn(Opcodes.ACONST_NULL);
        blit.visitInsn(Opcodes.ACONST_NULL);
        for (int i = 0; i < 4; i++) blit.visitInsn(Opcodes.ICONST_0);
        for (int i = 0; i < 4; i++) blit.visitInsn(Opcodes.FCONST_0);
        blit.visitInsn(Opcodes.ICONST_M1);
        blit.visitInsn(Opcodes.ACONST_NULL);
        blit.visitMethodInsn(Opcodes.INVOKESPECIAL, STATES + "BlitRenderState", "<init>", "(" + OLD_PIPELINE + BLIT_ARGS + ")V", false);
        blit.visitInsn(Opcodes.ARETURN);
        blit.visitMaxs(0, 0);
        blit.visitEnd();
        MethodVisitor read = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "read", "(L" + GUI_STATE + ";)Ljava/lang/Object;",
                null, null);
        read.visitCode();
        read.visitVarInsn(Opcodes.ALOAD, 0);
        read.visitMethodInsn(Opcodes.INVOKEINTERFACE, GUI_STATE, "pipeline", "()" + OLD_PIPELINE, true);
        read.visitInsn(Opcodes.ARETURN);
        read.visitMaxs(0, 0);
        read.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** A mod's own GUI render state, answering pipeline() with a RenderPipeline of the given name; optionally a mixin. */
    private static byte[] ownGuiState(String name, String pipelineType, boolean mixin) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", new String[] {GUI_STATE});
        if (mixin) cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false).visitEnd();
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        MethodVisitor pipeline = cw.visitMethod(Opcodes.ACC_PUBLIC, "pipeline", "()" + pipelineType, null, null);
        pipeline.visitCode();
        pipeline.visitInsn(Opcodes.ACONST_NULL);
        pipeline.visitInsn(Opcodes.ARETURN);
        pipeline.visitMaxs(0, 0);
        pipeline.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** Reads each 26.3 ID_MAPPER, as mods do through an access widener. */
    private static byte[] idMapperReads() {
        ClassWriter cw = writer("probe/IdMappers");
        for (String[] mapper : LegacyItemModelMappers264.MAPPERS) {
            MethodVisitor read = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, mapper[1], "()Ljava/lang/Object;", null, null);
            read.visitCode();
            read.visitFieldInsn(Opcodes.GETSTATIC, mapper[0], "ID_MAPPER", "Lnet/minecraft/util/ExtraCodecs$LateBoundIdMapper;");
            read.visitInsn(Opcodes.ARETURN);
            read.visitMaxs(0, 0);
            read.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** The 26.3 per-vertex color calls an ambient occlusion renderer makes. */
    private static byte[] quadCalls() {
        ClassWriter cw = writer("probe/QuadCalls");
        String quad = "L" + QUAD + ";";
        instanceCall(cw, "get", "(" + quad + ")I", QUAD, "getColor", "(I)I", Opcodes.ICONST_0, -1);
        instanceCall(cw, "shade", "(" + quad + ")V", QUAD, "setColor", "(II)V", Opcodes.ICONST_0, Opcodes.ICONST_M1);
        instanceCall(cw, "tint", "(" + quad + ")V", QUAD, "multiplyColor", "(I)V", Opcodes.ICONST_M1, -1);
        instanceCall(cw, "scale", "(" + quad + ")V", QUAD, "scaleColor", "(F)V", Opcodes.FCONST_1, -1);
        instanceCall(cw, "reset", "(" + quad + ")V", QUAD, "setColor", "(I)V", Opcodes.ICONST_M1, -1);
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** Sorts a mesh, builds one, and makes and reads a draw state with its format, the 26.3 way. */
    private static byte[] meshCalls() {
        ClassWriter cw = writer("probe/MeshCalls");
        String buffer = "Lcom/mojang/blaze3d/vertex/ByteBufferBuilder;";
        String sorting = "Lcom/mojang/blaze3d/vertex/VertexSorting;";
        MethodVisitor sort = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "sort", "(L" + MESH + ";" + buffer + sorting
                + ")Ljava/lang/Object;", null, null);
        sort.visitCode();
        sort.visitVarInsn(Opcodes.ALOAD, 0);
        sort.visitVarInsn(Opcodes.ALOAD, 1);
        sort.visitVarInsn(Opcodes.ALOAD, 2);
        sort.visitMethodInsn(Opcodes.INVOKEVIRTUAL, MESH, "sortQuads", "(" + buffer + sorting + ")L" + MESH + "$SortState;", false);
        sort.visitInsn(Opcodes.ARETURN);
        sort.visitMaxs(0, 0);
        sort.visitEnd();
        instanceCall(cw, "build", "(L" + LegacyVertex264.BUILDER + ";)Ljava/lang/Object;", LegacyVertex264.BUILDER, "build",
                "()L" + MESH + ";", -1, -1);
        String oldFormat = "Lcom/mojang/renderpearl/api/vertex/VertexFormat;";
        instanceCall(cw, "format", "(L" + LegacyVertex264.DRAW_STATE + ";)Ljava/lang/Object;", LegacyVertex264.DRAW_STATE, "format",
                "()" + oldFormat, -1, -1);
        String pearl = "Lcom/mojang/renderpearl/api/pipeline/";
        MethodVisitor state = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "state", "()Ljava/lang/Object;", null, null);
        state.visitCode();
        state.visitTypeInsn(Opcodes.NEW, LegacyVertex264.DRAW_STATE);
        state.visitInsn(Opcodes.DUP);
        state.visitInsn(Opcodes.ACONST_NULL);
        state.visitInsn(Opcodes.ICONST_4);
        state.visitInsn(Opcodes.ICONST_5);
        state.visitInsn(Opcodes.ACONST_NULL);
        state.visitInsn(Opcodes.ACONST_NULL);
        state.visitMethodInsn(Opcodes.INVOKESPECIAL, LegacyVertex264.DRAW_STATE, "<init>",
                "(" + oldFormat + "II" + pearl + "PrimitiveTopology;" + pearl + "IndexType;)V", false);
        state.visitInsn(Opcodes.ARETURN);
        state.visitMaxs(0, 0);
        state.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** A one-pipeline particle layer and its pipeline, an equipment layer draw, and a fog setup, the 26.3 way. */
    private static byte[] rendererCalls() {
        ClassWriter cw = writer("probe/RendererCalls");
        String layer = LegacyRendererCalls264.LAYER;
        MethodVisitor make = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "layer", "()Ljava/lang/Object;", null, null);
        make.visitCode();
        make.visitTypeInsn(Opcodes.NEW, layer);
        make.visitInsn(Opcodes.DUP);
        make.visitInsn(Opcodes.ICONST_1);
        make.visitInsn(Opcodes.ACONST_NULL);
        make.visitInsn(Opcodes.ACONST_NULL);
        make.visitMethodInsn(Opcodes.INVOKESPECIAL, layer, "<init>", "(ZLnet/minecraft/resources/Identifier;" + OLD_PIPELINE + ")V", false);
        make.visitInsn(Opcodes.ARETURN);
        make.visitMaxs(0, 0);
        make.visitEnd();
        instanceCall(cw, "layerPipeline", "(L" + layer + ";)Ljava/lang/Object;", layer, "pipeline", "()" + OLD_PIPELINE, -1, -1);
        String head = "Lnet/minecraft/client/resources/model/EquipmentClientInfo$LayerType;Lnet/minecraft/resources/ResourceKey;"
                + "Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lnet/minecraft/world/item/ItemStack;"
                + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;";
        MethodVisitor equipment = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "equipment",
                "(L" + LegacyRendererCalls264.EQUIPMENT + ";)V", null, null);
        equipment.visitCode();
        equipment.visitVarInsn(Opcodes.ALOAD, 0);
        for (int i = 0; i < 7; i++) equipment.visitInsn(Opcodes.ACONST_NULL);
        equipment.visitInsn(Opcodes.ICONST_0);
        equipment.visitInsn(Opcodes.ICONST_0);
        equipment.visitMethodInsn(Opcodes.INVOKEVIRTUAL, LegacyRendererCalls264.EQUIPMENT, "renderLayers", "(" + head + "II)V", false);
        equipment.visitInsn(Opcodes.RETURN);
        equipment.visitMaxs(0, 0);
        equipment.visitEnd();
        String fogArgs = "Lnet/minecraft/client/Camera;ILnet/minecraft/client/DeltaTracker;FLnet/minecraft/client/multiplayer/ClientLevel;";
        MethodVisitor fog = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "fog",
                "(L" + LegacyRendererCalls264.FOG_RENDERER + ";)Ljava/lang/Object;", null, null);
        fog.visitCode();
        fog.visitVarInsn(Opcodes.ALOAD, 0);
        fog.visitInsn(Opcodes.ACONST_NULL);
        fog.visitInsn(Opcodes.ICONST_0);
        fog.visitInsn(Opcodes.ACONST_NULL);
        fog.visitInsn(Opcodes.FCONST_0);
        fog.visitInsn(Opcodes.ACONST_NULL);
        fog.visitMethodInsn(Opcodes.INVOKEVIRTUAL, LegacyRendererCalls264.FOG_RENDERER, "setupFog",
                "(" + fogArgs + ")Lnet/minecraft/client/renderer/fog/FogData;", false);
        fog.visitInsn(Opcodes.ARETURN);
        fog.visitMaxs(0, 0);
        fog.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** A map draw, a spear attack with its arm, a first-person map hand, and a baby transform, the 26.3 way. */
    private static byte[] drawCalls() {
        ClassWriter cw = writer("probe/DrawCalls");
        String pose = "Lcom/mojang/blaze3d/vertex/PoseStack;";
        String collector = "Lnet/minecraft/client/renderer/SubmitNodeCollector;";
        String arm = "Lnet/minecraft/world/entity/HumanoidArm;";
        String player = "Lnet/minecraft/client/renderer/state/level/PlayerRenderState;";
        String map = "net/minecraft/client/renderer/MapRenderer";
        MethodVisitor draw = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "map", "(L" + map + ";)V", null, null);
        draw.visitCode();
        draw.visitVarInsn(Opcodes.ALOAD, 0);
        draw.visitInsn(Opcodes.ACONST_NULL);
        draw.visitInsn(Opcodes.ACONST_NULL);
        draw.visitInsn(Opcodes.ACONST_NULL);
        draw.visitInsn(Opcodes.ICONST_0);
        draw.visitInsn(Opcodes.ICONST_0);
        draw.visitMethodInsn(Opcodes.INVOKEVIRTUAL, map, "render", "(Lnet/minecraft/client/renderer/state/MapRenderState;" + pose
                + collector + "ZI)V", false);
        draw.visitInsn(Opcodes.RETURN);
        draw.visitMaxs(0, 0);
        draw.visitEnd();
        MethodVisitor spear = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "spear", "()V", null, null);
        spear.visitCode();
        spear.visitInsn(Opcodes.FCONST_0);
        spear.visitInsn(Opcodes.ACONST_NULL);
        spear.visitInsn(Opcodes.ICONST_0);
        spear.visitInsn(Opcodes.ACONST_NULL);
        spear.visitMethodInsn(Opcodes.INVOKESTATIC, "net/minecraft/client/model/effects/SpearAnimations", "firstPersonAttack",
                "(F" + pose + "I" + arm + ")V", false);
        spear.visitInsn(Opcodes.RETURN);
        spear.visitMaxs(0, 0);
        spear.visitEnd();
        String hands = "net/minecraft/client/renderer/FirstPersonHandsAndItemsRenderer";
        MethodVisitor hand = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "hand", "(L" + hands + ";)V", null, null);
        hand.visitCode();
        hand.visitVarInsn(Opcodes.ALOAD, 0);
        hand.visitInsn(Opcodes.ACONST_NULL);
        hand.visitInsn(Opcodes.ACONST_NULL);
        hand.visitInsn(Opcodes.ICONST_0);
        hand.visitInsn(Opcodes.ACONST_NULL);
        hand.visitInsn(Opcodes.ACONST_NULL);
        hand.visitMethodInsn(Opcodes.INVOKEVIRTUAL, hands, "renderMapHand", "(" + pose + collector + "I" + arm + player + ")V", false);
        hand.visitInsn(Opcodes.RETURN);
        hand.visitMaxs(0, 0);
        hand.visitEnd();
        String baby = "net/minecraft/client/model/BabyModelTransform";
        MethodVisitor make = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "baby", "()Ljava/lang/Object;", null, null);
        make.visitCode();
        make.visitTypeInsn(Opcodes.NEW, baby);
        make.visitInsn(Opcodes.DUP);
        make.visitInsn(Opcodes.ACONST_NULL);
        make.visitMethodInsn(Opcodes.INVOKESPECIAL, baby, "<init>", "(Ljava/util/Set;)V", false);
        make.visitInsn(Opcodes.ARETURN);
        make.visitMaxs(0, 0);
        make.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** Builds an atlas and registers it with the texture manager, and reads the manager's byPath, the 26.3 way. */
    private static byte[] atlasRegistration() {
        ClassWriter cw = writer("probe/AtlasRegistration");
        String atlas = "net/minecraft/client/renderer/texture/TextureAtlas";
        String manager = "net/minecraft/client/renderer/texture/TextureManager";
        String id = "Lnet/minecraft/resources/Identifier;";
        MethodVisitor register = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "register", "(L" + manager + ";" + id + ")V",
                null, null);
        register.visitCode();
        register.visitTypeInsn(Opcodes.NEW, atlas);
        register.visitInsn(Opcodes.DUP);
        register.visitVarInsn(Opcodes.ALOAD, 1);
        register.visitMethodInsn(Opcodes.INVOKESPECIAL, atlas, "<init>", "(" + id + ")V", false);
        register.visitVarInsn(Opcodes.ASTORE, 2);
        register.visitVarInsn(Opcodes.ALOAD, 0);
        register.visitVarInsn(Opcodes.ALOAD, 1);
        register.visitVarInsn(Opcodes.ALOAD, 2);
        // On 26.3 the atlas was an AbstractTexture, so it went straight to register.
        register.visitMethodInsn(Opcodes.INVOKEVIRTUAL, manager, "register",
                "(" + id + "Lnet/minecraft/client/renderer/texture/AbstractTexture;)V", false);
        register.visitInsn(Opcodes.RETURN);
        register.visitMaxs(0, 0);
        register.visitEnd();
        MethodVisitor paths = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "paths", "(L" + manager + ";)Ljava/util/Map;",
                null, null);
        paths.visitCode();
        paths.visitVarInsn(Opcodes.ALOAD, 0);
        paths.visitFieldInsn(Opcodes.GETFIELD, manager, "byPath", "Ljava/util/Map;");
        paths.visitInsn(Opcodes.ARETURN);
        paths.visitMaxs(0, 0);
        paths.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** An abstract GUI state that names the interface by {@code stateName}, as a mod's base class does. */
    private static byte[] abstractGuiState(String name, String stateName) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, name, null, "java/lang/Object", new String[] {stateName});
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** A state that extends {@code parent} and answers pipeline() with a RenderPipeline. */
    private static byte[] childGuiState(String name, String parent) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, parent, null);
        MethodVisitor pipeline = cw.visitMethod(Opcodes.ACC_PUBLIC, "pipeline", "()" + PIPELINE, null, null);
        pipeline.visitCode();
        pipeline.visitInsn(Opcodes.ACONST_NULL);
        pipeline.visitInsn(Opcodes.ARETURN);
        pipeline.visitMaxs(0, 0);
        pipeline.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** Reads an atlas's view and width, ticks the texture manager, and reads its tickable set, the 26.3 way. */
    private static byte[] textureCalls() {
        ClassWriter cw = writer("probe/TextureCalls");
        String atlas = "net/minecraft/client/renderer/texture/TextureAtlas";
        String manager = "net/minecraft/client/renderer/texture/TextureManager";
        instanceCall(cw, "view", "(L" + atlas + ";)Ljava/lang/Object;", atlas, "getTextureView",
                "()Lcom/mojang/renderpearl/api/textures/GpuTextureView;", -1, -1);
        instanceCall(cw, "width", "(L" + atlas + ";)I", atlas, "getWidth", "()I", -1, -1);
        instanceCall(cw, "tick", "(L" + manager + ";)V", manager, "tick", "()V", -1, -1);
        MethodVisitor tickables = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "tickables", "(L" + manager + ";)Ljava/lang/Object;",
                null, null);
        tickables.visitCode();
        tickables.visitVarInsn(Opcodes.ALOAD, 0);
        tickables.visitFieldInsn(Opcodes.GETFIELD, manager, "tickableTextures", "Ljava/util/Set;");
        tickables.visitInsn(Opcodes.ARETURN);
        tickables.visitMaxs(0, 0);
        tickables.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    // ---- Helpers ----

    private static RetromodTransformer registered() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.clearRedirectsForTesting();
        Mc26_3To26_4CoreMoves.register(t);
        return t;
    }

    private static ClassWriter writer(String name) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        return cw;
    }

    /** A static method that calls {@code owner.name(desc)} on its first argument with up to two constant arguments. */
    private static void instanceCall(ClassWriter cw, String method, String methodDesc, String owner, String name, String desc,
            int first, int second) {
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, method, methodDesc, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        if (first >= 0) mv.visitInsn(first);
        if (second >= 0) mv.visitInsn(second);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, owner, name, desc, false);
        String result = org.objectweb.asm.Type.getReturnType(methodDesc).getDescriptor();
        mv.visitInsn(result.equals("V") ? Opcodes.RETURN : result.equals("I") ? Opcodes.IRETURN : Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    // The basic verifier checks stack and local shapes without loading Minecraft classes, which are not on the test path.
    private static void assertVerifies(byte[] bytes) {
        ClassNode node = read(bytes);
        for (MethodNode method : node.methods) {
            try {
                new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
            } catch (AnalyzerException e) {
                throw new AssertionError(node.name + "." + method.name + method.desc + ": " + e.getMessage(), e);
            }
        }
    }

    // Checks each argument's class against its parameter where every class extends Object alone, as 26.4's TextureAtlas does.
    private static void assertVerifiesWhereEveryClassExtendsObject(byte[] bytes) {
        ClassNode node = read(bytes);
        for (MethodNode method : node.methods) {
            try {
                new Analyzer<>(new ObjectOnlyHierarchy()).analyze(node.name, method);
            } catch (AnalyzerException e) {
                throw new AssertionError(node.name + "." + method.name + method.desc + ": " + e.getMessage(), e);
            }
        }
    }

    /** A verifier that never loads a class: a class is assignable only to itself and to Object. */
    private static final class ObjectOnlyHierarchy extends SimpleVerifier {

        ObjectOnlyHierarchy() {
            super(Opcodes.ASM9, null, null, null, false);
        }

        @Override
        protected boolean isAssignableFrom(org.objectweb.asm.Type expected, org.objectweb.asm.Type actual) {
            return expected.equals(actual) || expected.getInternalName().equals("java/lang/Object");
        }

        @Override
        protected boolean isInterface(org.objectweb.asm.Type type) {
            return false;
        }

        @Override
        protected org.objectweb.asm.Type getSuperClass(org.objectweb.asm.Type type) {
            return org.objectweb.asm.Type.getObjectType("java/lang/Object");
        }

        @Override
        protected Class<?> getClass(org.objectweb.asm.Type type) {
            return Object.class;
        }
    }

    private static ClassNode read(byte[] bytes) {
        assertNotNull(bytes, "the class must be registered");
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name) {
        MethodNode found = node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElse(null);
        assertNotNull(found, name + " must exist");
        return found;
    }

    private static MethodNode method(ClassNode node, String name, String desc) {
        return node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(desc)).findFirst().orElse(null);
    }

    /** Whether the method calls {@code owner.name}, with {@code desc} unless it is null. */
    private static boolean calls(MethodNode method, String owner, String name, String desc) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(name)
                    && (desc == null || call.desc.equals(desc))) {
                return true;
            }
        }
        return false;
    }

    private static boolean constructs(MethodNode method, String type) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof TypeInsnNode alloc && alloc.getOpcode() == Opcodes.NEW && alloc.desc.equals(type)) return true;
        }
        return false;
    }

    // The last two real instructions, skipping labels and line numbers.
    private static boolean endsWithPopBeforeReturn(MethodNode method) {
        AbstractInsnNode last = previousReal(method.instructions.getLast());
        AbstractInsnNode before = last == null ? null : previousReal(last.getPrevious());
        return last != null && last.getOpcode() == Opcodes.RETURN && before != null && before.getOpcode() == Opcodes.POP;
    }

    private static AbstractInsnNode previousReal(AbstractInsnNode insn) {
        while (insn != null && insn.getOpcode() < 0) insn = insn.getPrevious();
        return insn;
    }
}
