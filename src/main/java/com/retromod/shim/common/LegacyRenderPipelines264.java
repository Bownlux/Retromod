/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;

/** Rebuilds 26.3's render passes, compiled pipelines and pipeline constants on 26.4, which compiles per pass layout. */
public final class LegacyRenderPipelines264 {

    static final String PASSES = RebuiltApiClasses.ROOT + "minecraft/client/renderer/LegacyRenderPasses";
    static final String PIPELINES = RebuiltApiClasses.ROOT + "minecraft/client/renderer/LegacyRenderPipelines";
    static final String OIT_SET = RebuiltApiClasses.ROOT + "minecraft/client/renderer/oit/LegacyOitPipelineSet";
    static final String SNIPPETS = RebuiltApiClasses.ROOT + "minecraft/client/renderer/LegacyPipelineSnippets";
    static final String DESCRIPTORS = RebuiltApiClasses.ROOT + "minecraft/client/renderer/LegacyRenderPassDescriptors";

    static final String ENCODER = "com/mojang/renderpearl/api/commands/CommandEncoder";
    static final String RENDER_PASS = "com/mojang/renderpearl/api/commands/RenderPass";
    static final String RENDER_SYSTEM = "com/mojang/blaze3d/systems/RenderSystem";
    static final String HOST_PIPELINES = "net/minecraft/client/renderer/pipeline/RenderPipelines";
    static final String OLD_PIPELINES = "net/minecraft/client/renderer/RenderPipelines";
    static final String SETUP_BUILDER = "net/minecraft/client/renderer/rendertype/RenderSetup$RenderSetupBuilder";
    static final String COLOR_TARGET = "com/mojang/renderpearl/api/pipeline/ColorTargetState";
    static final String HOST_OIT_SET = "net/minecraft/client/renderer/oit/OitPipelineSet";

    static final String PIPELINE = "Lcom/mojang/blaze3d/pipeline/RenderPipeline;";
    static final String OLD_PIPELINE = "Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;";
    static final String COMPILED = "Lcom/mojang/renderpearl/api/pipeline/CompiledRenderPipeline;";
    static final String VIEW = "Lcom/mojang/renderpearl/api/textures/GpuTextureView;";
    static final String TEXTURE = "Lcom/mojang/renderpearl/api/textures/GpuTexture;";
    static final String GPU_BUFFER = "Lcom/mojang/renderpearl/api/buffers/GpuBuffer;";
    static final String SUPPLIER = "Ljava/util/function/Supplier;";
    static final String OPTIONAL = "Ljava/util/Optional;";
    static final String AREA = "L" + RENDER_PASS + "$RenderArea;";

    // The 26.3 pipeline constants 26.4 builds from a variant, each read through the rebuilt getter of the same meaning.
    static final String[][] PIPELINE_CONSTANTS = {
        {"VIGNETTE", "vignette"}, {"CROSSHAIR", "crosshair"}, {"MOJANG_LOGO", "mojangLogo"},
        {"ENTITY_SOLID", "entitySolid"}, {"ENTITY_SOLID_Z_OFFSET_FORWARD", "entitySolid"}, {"ENTITY_CUTOUT", "entityCutout"},
        {"ENTITY_CUTOUT_Z_OFFSET", "entityCutout"}, {"ENTITY_CUTOUT_CULL", "entityCutoutCull"},
        {"ENTITY_CUTOUT_DISSOLVE", "entityCutoutDissolve"}, {"ARMOR_CUTOUT_NO_CULL", "armorCutoutNoCull"},
        {"ARMOR_DECAL_CUTOUT_NO_CULL", "armorDecalCutoutNoCull"}, {"WOLF_ARMOR_CRACKS", "wolfArmorCracks"},
        {"END_CRYSTAL_BEAM", "endCrystalBeam"}, {"BANNER_PATTERN", "bannerPattern"}, {"ENTITY_TRANSLUCENT", "entityTranslucent"},
        {"ENTITY_TRANSLUCENT_CULL", "entityTranslucentCull"}, {"ENTITY_TRANSLUCENT_EMISSIVE", "entityTranslucentEmissive"},
        {"BREEZE_WIND", "breezeWind"}, {"EYES", "eyes"}, {"ENERGY_SWIRL", "energySwirl"}, {"ENTITY_SHADOW", "entityShadow"},
        {"SOLID_TERRAIN", "solidTerrain"}, {"CUTOUT_TERRAIN", "cutoutTerrain"}, {"TRANSLUCENT_TERRAIN", "translucentTerrain"},
        {"SOLID_BLOCK", "solidBlock"}, {"CUTOUT_BLOCK", "cutoutBlock"}, {"TRANSLUCENT_BLOCK", "translucentBlock"},
        {"ITEM_CUTOUT", "itemCutout"}, {"ITEM_TRANSLUCENT", "itemTranslucent"},
        {"TEXT", "text"}, {"TEXT_GRAYSCALE", "textGrayscale"}, {"TEXT_POLYGON_OFFSET", "textPolygonOffset"},
        {"TEXT_GRAYSCALE_POLYGON_OFFSET", "textGrayscalePolygonOffset"}, {"TEXT_SEE_THROUGH", "textSeeThrough"},
        {"TEXT_GRAYSCALE_SEE_THROUGH", "textGrayscaleSeeThrough"},
        {"LINES", "lines"}, {"LINES_TRANSLUCENT", "linesTranslucent"}, {"LINES_TRANSLUCENT_NO_DEPTH_WRITE", "linesTranslucentNoDepthWrite"},
        {"LINES_DEPTH_BIAS", "linesDepthBias"},
        {"OPAQUE_PARTICLE", "opaqueParticle"}, {"TRANSLUCENT_PARTICLE", "translucentParticle"}, {"WEATHER", "weather"},
        {"DEBUG_QUADS", "debugQuads"}, {"DEBUG_FILLED_BOX", "debugFilledBox"}, {"DEBUG_TRIANGLE_FAN", "debugTriangleFan"},
        {"DEBUG_POINTS", "debugPoints"},
        {"END_SKY", "endSky"}, {"STARS", "stars"}, {"CELESTIAL", "celestial"}, {"SUNRISE_SUNSET", "sunriseSunset"},
        {"CLOUDS", "clouds"}, {"FLAT_CLOUDS", "flatClouds"}, {"LIGHTNING", "lightning"}, {"DRAGON_RAYS", "dragonRays"},
        {"CRUMBLING", "crumbling"}, {"WORLD_BORDER", "worldBorder"}, {"BEACON_BEAM_OPAQUE", "beaconBeamOpaque"},
        {"BEACON_BEAM_TRANSLUCENT", "beaconBeamTranslucent"}, {"END_PORTAL", "endPortal"}, {"END_GATEWAY", "endGateway"},
        // 26.4 draws the high contrast outline with depth-biased lines instead of a separate outline pipeline.
        {"SECONDARY_BLOCK_OUTLINE", "linesDepthBias"},
    };

    // The 26.3 transparency sets, each the variant of its plain pipeline built for every stage.
    static final String[][] OIT_CONSTANTS = {
        {"OIT_ENTITY", "oitEntity"}, {"OIT_ENTITY_CULL", "oitEntityCull"}, {"OIT_ENTITY_EMISSIVE", "oitEntityEmissive"},
        {"OIT_EYES", "oitEyes"}, {"OIT_PARTICLE", "oitParticle"}, {"OIT_WEATHER", "oitWeather"}, {"OIT_TEXT", "oitText"},
        {"OIT_TEXT_POLYGON_OFFSET", "oitTextPolygonOffset"}, {"OIT_LINES_TRANSLUCENT", "oitLinesTranslucent"},
        {"OIT_LIGHTNING", "oitLightning"}, {"OIT_DEBUG_QUADS", "oitDebugQuads"}, {"OIT_BEACON_BEAM", "oitBeaconBeam"},
        {"OIT_ITEM", "oitItem"}, {"OIT_TRANSLUCENT_BLOCK", "oitTranslucentBlock"}, {"OIT_DEBUG_FILLED_BOX", "oitDebugQuads"},
        {"OIT_DEBUG_POINTS", "oitDebugPoints"}, {"OIT_DEBUG_TRIANGLE_FAN", "oitDebugTriangleFan"},
        {"OIT_TEXT_GRAYSCALE", "oitTextGrayscale"}, {"OIT_TEXT_GRAYSCALE_POLYGON_OFFSET", "oitTextGrayscalePolygonOffset"},
        {"OIT_BREEZE_WIND", "oitBreezeWind"}, {"OIT_ENERGY_SWIRL", "oitEnergySwirl"}, {"OIT_ENTITY_SHADOW", "oitEntityShadow"},
        {"OIT_CRUMBLING", "oitCrumbling"}, {"OIT_WORLD_BORDER", "oitWorldBorder"}, {"OIT_DRAGON_RAYS", "oitDragonRays"},
    };

    // 26.3's shared snippets, which mods widened to build their own pipelines on.
    static final String[][] SNIPPET_CONSTANTS = {
        {"MATRICES_FOG_LIGHT_DIR_SNIPPET", "matricesFogLightDir"}, {"POST_PROCESSING_SNIPPET", "postProcessing"},
        {"ENTITY_NO_LIGHTMAP_SNIPPET", "entityNoLightmap"}, {"ENTITY_SNIPPET", "entity"}, {"ENTITY_EMISSIVE_SNIPPET", "entityEmissive"},
        {"EYES_SNIPPET", "eyes"}, {"ENERGY_SWIRL_SNIPPET", "energySwirl"}, {"OIT_ENTITY_SNIPPET", "oitEntity"},
        {"LINES_SNIPPET", "lines"}, {"OIT_LINES_SNIPPET", "oitLines"}, {"PARTICLE_SNIPPET", "particle"},
        {"OIT_PARTICLE_SNIPPET", "oitParticle"}, {"WORLD_TEXT_SNIPPET", "worldText"}, {"GUI_SNIPPET", "gui"},
        {"GUI_TEXTURED_SNIPPET", "guiTextured"}, {"DEBUG_FILLED_SNIPPET", "debugFilled"}, {"OIT_DEBUG_FILLED_SNIPPET", "oitDebugFilled"},
        {"GENERIC_BLOCKS_SNIPPET", "genericBlocks"}, {"TERRAIN_SNIPPET", "terrain"}, {"BEACON_BEAM_SNIPPET", "beaconBeam"},
    };

    private LegacyRenderPipelines264() {}

    /** Registers on 26.4 hosts from the 26.3 to 26.4 layer, for mods and for Retromod's own rebuilt classes. */
    public static void register(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, PASSES);
        RebuiltApiClasses.registerTree(t, PIPELINES);
        RebuiltApiClasses.registerTree(t, OIT_SET);
        RebuiltApiClasses.registerTree(t, SNIPPETS);
        RebuiltApiClasses.registerTree(t, DESCRIPTORS);
        // A buffer-source stand-in built for 26.2 still names the topology class 26.3 moved into renderpearl.
        t.registerClassRedirect("com/mojang/blaze3d/PrimitiveTopology", "com/mojang/renderpearl/api/pipeline/PrimitiveTopology");
        registerRenderPasses(t);
        registerPassDescriptors(t);
        registerCompiledPipelines(t);
        registerEncoderCalls(t);
        registerColorTargets(t);
        registerPipelineRegistry(t);
        registerOitSets(t);
        registerRenderTypeReads(t);
        registerPipelineObjects(t);
        registerDrawLists(t);
    }

    // A 26.3 pass took its layout from its textures; 26.4 asks for it, so the helper builds it from their formats.
    private static void registerRenderPasses(RetromodTransformer t) {
        String color = SUPPLIER + VIEW + OPTIONAL;
        String depth = color + VIEW + "Ljava/util/OptionalDouble;";
        String pass = "L" + RENDER_PASS + ";";
        for (String args : new String[] {color, depth, depth + AREA}) {
            t.registerMethodRedirect(ENCODER, "createRenderPass", "(" + args + ")" + pass, PASSES, "createRenderPass",
                    "(L" + ENCODER + ";" + args + ")" + pass, true);
        }
        // A pipeline compiled before the pass is known is compiled when a pass sets it, for that pass's subpass.
        t.registerMethodRedirect(RENDER_PASS, "setPipeline", "(" + COMPILED + ")V", PASSES, "setPipeline",
                "(" + pass + COMPILED + ")V", true);
    }

    // A 26.3 descriptor builder collected attachments before any layout; 26.4's takes the layout first.
    private static void registerPassDescriptors(RetromodTransformer t) {
        String descriptor = "com/mojang/renderpearl/api/commands/RenderPassDescriptor";
        String builder = "L" + descriptor + "$Builder;";
        t.registerMethodRedirect(descriptor, "builder", "(" + SUPPLIER + ")" + builder, DESCRIPTORS, "builder",
                "(" + SUPPLIER + ")" + builder);
        String[][] calls = {
            {"withColorAttachment", VIEW}, {"withColorAttachment", VIEW + OPTIONAL}, {"withUnusedColorAttachment", ""},
            {"withDepthAttachment", VIEW}, {"withDepthAttachment", VIEW + "Ljava/util/OptionalDouble;"}, {"withRenderArea", AREA},
        };
        for (String[] call : calls) {
            t.registerMethodRedirect(descriptor + "$Builder", call[0], "(" + call[1] + ")" + builder, DESCRIPTORS, call[0],
                    "(" + builder + call[1] + ")" + builder, true);
        }
        // 26.4 has build() too; the helper hands a builder it did not make to the host's own.
        t.registerMethodRedirect(descriptor + "$Builder", "build", "()L" + descriptor + ";", DESCRIPTORS, "build",
                "(" + builder + ")L" + descriptor + ";", true);
    }

    private static void registerCompiledPipelines(RetromodTransformer t) {
        String cache = "com/mojang/blaze3d/pipeline/PipelineCache";
        for (String pipeline : new String[] {OLD_PIPELINE, PIPELINE}) {
            for (String name : new String[] {"getCompiledPipeline", "getCompiledPipelineNullable"}) {
                t.registerMethodRedirect(RENDER_SYSTEM, name, "(" + pipeline + ")" + COMPILED, PASSES, name,
                        "(" + PIPELINE + ")" + COMPILED);
            }
            t.registerMethodRedirect(cache, "get", "(" + pipeline + ")" + COMPILED, PASSES, "get",
                    "(L" + cache + ";" + PIPELINE + ")" + COMPILED, true);
        }
        // A 26.3 cache was made from the device; 26.4's comes from the game's pipeline builder.
        String device = "Lcom/mojang/renderpearl/api/device/GpuDevice;";
        for (String source : new String[] {"com/mojang/renderpearl/api/pipeline/ShaderSource", "com/mojang/blaze3d/pipeline/ShaderSource"}) {
            t.registerConstructorRedirect(cache, "(" + device + "L" + source + ";)V", PASSES, "pipelineCache",
                    "(Ljava/lang/Object;Lcom/mojang/blaze3d/pipeline/ShaderSource;)L" + cache + ";");
        }
    }

    // A 26.3 draw named its own buffers; 26.4 sets them on the pass, so the rebuilt draw list binds them per draw.
    private static void registerDrawLists(RetromodTransformer t) {
        String draw = RENDER_PASS + "$Draw";
        String head = "(I" + GPU_BUFFER + GPU_BUFFER + "Lcom/mojang/renderpearl/api/pipeline/IndexType;III";
        for (String tail : new String[] {"", "Ljava/util/function/BiConsumer;"}) {
            t.registerConstructorRedirect(draw, head + tail + ")V", PASSES, "draw", head + tail + ")L" + draw + ";");
        }
        String list = "(Ljava/util/Collection;" + GPU_BUFFER + "Lcom/mojang/renderpearl/api/pipeline/IndexType;"
                + "Ljava/util/Collection;Ljava/lang/Object;)V";
        t.registerMethodRedirect(RENDER_PASS, "drawMultipleIndexed", list, PASSES, "drawMultipleIndexed",
                "(L" + RENDER_PASS + ";" + list.substring(1), true);
    }

    private static void registerEncoderCalls(RetromodTransformer t) {
        // A copy's completion callback is a fenced task on 26.4.
        String copy = TEXTURE + GPU_BUFFER + "JLjava/lang/Runnable;I";
        for (String args : new String[] {copy, copy + "IIII"}) {
            t.registerMethodRedirect(ENCODER, "copyTextureToBuffer", "(" + args + ")V", PASSES, "copyTextureToBuffer",
                    "(L" + ENCODER + ";" + args + ")V", true);
        }
        String image = "Lcom/mojang/blaze3d/platform/NativeImage;";
        t.registerMethodRedirect(ENCODER, "writeToTexture", "(" + TEXTURE + image + "IIII)V", PASSES, "writeToTexture",
                "(L" + ENCODER + ";" + TEXTURE + image + "IIII)V", true);
        String shaderType = "com/mojang/renderpearl/api/pipeline/ShaderType";
        String converter = "Lnet/minecraft/resources/FileToIdConverter;";
        t.registerMethodRedirect(shaderType, "idConverter", "()" + converter, PASSES, "idConverter",
                "(L" + shaderType + ";)" + converter, true);
        t.registerMethodRedirect("com/mojang/renderpearl/api/device/DeviceLimits", "maxColorAttachments", "()I", PASSES,
                "maxColorAttachments", "(Ljava/lang/Object;)I", true);
        // 26.4 has no scissor for render type draws; the old calls keep a state of their own.
        t.registerMethodRedirect(RENDER_SYSTEM, "enableScissorForRenderTypeDraws", "(IIII)V", PASSES,
                "enableScissorForRenderTypeDraws", "(IIII)V");
        t.registerMethodRedirect(RENDER_SYSTEM, "disableScissorForRenderTypeDraws", "()V", PASSES,
                "disableScissorForRenderTypeDraws", "()V");
        for (String scissor : new String[] {"com/mojang/blaze3d/systems/ScissorState", "com/mojang/renderpearl/util/ScissorState"}) {
            t.registerMethodRedirect(RENDER_SYSTEM, "getScissorStateForRenderTypeDraws", "()L" + scissor + ";", PASSES,
                    "getScissorStateForRenderTypeDraws", "()Lcom/mojang/renderpearl/util/ScissorState;");
        }
    }

    // A color target names its format in 26.3; 26.4 takes the format from the pass layout.
    private static void registerColorTargets(RetromodTransformer t) {
        String format = "Lcom/mojang/renderpearl/api/GpuFormat;";
        String state = "L" + COLOR_TARGET + ";";
        t.registerConstructorRedirect(COLOR_TARGET, "(" + OPTIONAL + format + "I)V", PIPELINES, "colorTargetState",
                "(" + OPTIONAL + format + "I)" + state);
        t.registerMethodRedirect(COLOR_TARGET, "format", "()" + format, PIPELINES, "format", "(" + state + ")" + format, true);
    }

    // RenderPipelines lost its registration list and most constants; old reads go through the rebuilt getters.
    private static void registerPipelineRegistry(RetromodTransformer t) {
        for (String owner : new String[] {OLD_PIPELINES, HOST_PIPELINES}) {
            for (String pipeline : new String[] {OLD_PIPELINE, PIPELINE}) {
                for (String name : new String[] {"register", "registerOptional"}) {
                    t.registerMethodRedirect(owner, name, "(" + pipeline + ")" + pipeline, PIPELINES, name,
                            "(" + PIPELINE + ")" + PIPELINE);
                }
            }
            for (String set : new String[] {HOST_OIT_SET, OIT_SET}) {
                t.registerMethodRedirect(owner, "register", "(L" + set + ";)L" + set + ";", PIPELINES, "register",
                        "(L" + OIT_SET + ";)L" + OIT_SET + ";");
            }
            for (String[] constant : PIPELINE_CONSTANTS) {
                t.registerStandInStaticFieldBridge(owner, constant[0], PIPELINES, constant[1], "()" + PIPELINE);
            }
            for (String[] constant : OIT_CONSTANTS) {
                t.registerStandInStaticFieldBridge(owner, constant[0], PIPELINES, constant[1], "()L" + OIT_SET + ";");
            }
            for (String[] constant : SNIPPET_CONSTANTS) {
                t.registerStandInStaticFieldBridge(owner, constant[0], SNIPPETS, constant[1],
                        "()Lcom/mojang/blaze3d/pipeline/RenderPipeline$Snippet;");
            }
        }
    }

    // 26.4 asks a render setup or particle layer for a pipeline per transparency stage; an old set answers those stages.
    private static void registerOitSets(RetromodTransformer t) {
        t.registerClassRedirect(HOST_OIT_SET, OIT_SET);
        t.registerClassRedirect(HOST_OIT_SET + "$Builder", OIT_SET + "$Builder");
        String builder = "L" + SETUP_BUILDER + ";";
        String layer = "net/minecraft/client/particle/SingleQuadParticle$Layer";
        String id = "Lnet/minecraft/resources/Identifier;";
        for (String set : new String[] {HOST_OIT_SET, OIT_SET}) {
            t.registerMethodRedirect(SETUP_BUILDER, "setOitPipelines", "(L" + set + ";)" + builder, PIPELINES, "setOitPipelines",
                    "(" + builder + "L" + OIT_SET + ";)" + builder, true);
            for (String pipeline : new String[] {OLD_PIPELINE, PIPELINE}) {
                t.registerConstructorRedirect(layer, "(Z" + id + pipeline + "L" + set + ";)V", PIPELINES, "particleLayer",
                        "(Z" + id + PIPELINE + "L" + OIT_SET + ";)L" + layer + ";");
            }
        }
    }

    // The pipeline object lost its builder copy, its sort key, and the sort key argument of its constructor.
    private static void registerPipelineObjects(RetromodTransformer t) {
        String builder = "Lcom/mojang/blaze3d/pipeline/RenderPipeline$Builder;";
        for (String owner : new String[] {"com/mojang/renderpearl/api/pipeline/RenderPipeline", "com/mojang/blaze3d/pipeline/RenderPipeline"}) {
            t.registerMethodRedirect(owner, "toBuilder", "()L" + owner + "$Builder;", PIPELINES, "toBuilder", "(" + PIPELINE + ")" + builder, true);
            t.registerMethodRedirect(owner, "getSortKey", "()I", PIPELINES, "getSortKey", "(" + PIPELINE + ")I", true);
        }
        // A subclass's super call passes 26.3's sort key last; 26.4 numbers nothing, so the key is dropped.
        String pearl = "Lcom/mojang/renderpearl/api/pipeline/";
        String head = "(Lnet/minecraft/resources/Identifier;Ljava/util/Map;Lnet/minecraft/client/renderer/ShaderDefines;"
                + "Ljava/util/Collection;[" + pearl + "ColorTargetState;" + pearl + "DepthStencilState;" + pearl + "PolygonMode;Z[";
        String tail = pearl + "PrimitiveTopology;I";
        String newDesc = head + "Lcom/mojang/blaze3d/vertex/VertexFormat;" + tail + ")V";
        for (String format : new String[] {"Lcom/mojang/renderpearl/api/vertex/VertexFormat;", "Lcom/mojang/blaze3d/vertex/VertexFormat;"}) {
            t.registerSuperConstructorAdapter("com/mojang/blaze3d/pipeline/RenderPipeline", head + format + tail + "I)V", newDesc,
                    mv -> mv.visitInsn(org.objectweb.asm.Opcodes.POP));
        }
        // 26.4 replaced the high contrast secondary outline with depth-biased lines.
        String renderTypes = "net/minecraft/client/renderer/rendertype/RenderTypes";
        String renderType = "()Lnet/minecraft/client/renderer/rendertype/RenderType;";
        t.registerMethodRedirect(renderTypes, "secondaryBlockOutline", renderType, renderTypes, "linesDepthBias", renderType);
        t.registerStandInStaticFieldBridge(renderTypes, "SECONDARY_BLOCK_OUTLINE", renderTypes, "linesDepthBias", renderType);
    }

    private static void registerRenderTypeReads(RetromodTransformer t) {
        String renderType = "net/minecraft/client/renderer/rendertype/RenderType";
        String setup = "net/minecraft/client/renderer/rendertype/RenderSetup";
        for (String pipeline : new String[] {OLD_PIPELINE, PIPELINE}) {
            t.registerMethodRedirect(renderType, "pipeline", "()" + pipeline, PIPELINES, "pipeline",
                    "(L" + renderType + ";)" + PIPELINE, true);
            t.registerExactTypedFieldStaticBridge(setup, "pipeline", pipeline, PIPELINES, "pipeline",
                    "(L" + setup + ";)" + PIPELINE, null, null);
        }
    }
}
