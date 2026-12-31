/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;

/** Maps the vanilla classes and members 26.3 moved or renamed, for every loader. */
public final class Mc26_2To26_3CoreMoves {

    private Mc26_2To26_3CoreMoves() {}

    /** Registers every move, through each loader's own shim since ShimRegistry searches per loader. */
    public static void register(RetromodTransformer t) {
        registerPushReactionRenames(t);
        // Axis, VertexConsumer, NarrationElementOutput and the advancement listener gained abstract methods; old classes and
        // Axis lambdas get them.
        LegacyAddedAbstractMethods.register(t, "26.3");
        LegacyResourceSelectorBridge.register(t);
        // Every biome now spawns creatures with the same fixed probability.
        LegacyCreatureProbabilityBridge.register(t);
        // ContextMap.Builder hid its constructor and renamed its methods.
        LegacyContextMapBuilderBridge.register(t);
        // The class moves come from the 26.2 and 26.3-snapshot-10 client jars. Each old name is in
        // 26.2 and not 26.3, each new name the reverse, and each pairing is proven by an identical
        // simple name, a unique structural match, or shared members, never by a similar name alone.
        // A move restores linkage, not behavior: a class whose members changed still needs a
        // member redirect or a bridge.
        registerRenderLibraryRepackage(t);
        registerVanillaMoves(t);
        registerTagRenames(t);
        registerAuthlibMoves(t);
        registerSdlInputBridges(t);
        registerGlfwPolls(t);
        registerRemovedToolBases(t);
        // SignItem and BedItem went the same way; rebuilt, a mod's signs and beds still place.
        LegacyRemovedBlockItems.register(t);
        // A sign block entity's default text is the shared empty text now.
        LegacySignTextBridge.register(t);
        // BlockPos.withinManhattan with a reach per axis became withinBoxByManhattanDistance.
        LegacyBlockPosRanges263.register(t);
        // TryFindWaterGoal was removed; old water mobs get a rebuilt goal of the same shape.
        LegacyTryFindWaterGoalBridge.register(t);
        // DirtPathBlock became PathBlock, which also names the block a path turns back into.
        LegacyReplacedBlockBridge.register(t, LegacyReplacedBlockBridge.DIRT_PATH);
        // FlowerBedBlock's constructor became protected and takes a shape height.
        LegacyFlowerBedBlockBridge.register(t);
        // A block's playerDestroy takes the server level and player; old overrides and super calls follow it.
        LegacyBlockOverridesAdapter.registerPlayerDestroy(t);
        // 26.3 also deleted much of the worldgen configuration system (FeatureConfiguration,
        // ConfiguredFeature, SurfaceRules, BlockStateProviderType, PlacementModifierType). A deleted
        // class has no move target, so it gets a bridge or needs a real port.
        LegacyFeatureBridge.register(t);
        LegacyPlacementModifierBridge.register(t);
        LegacyBlockStateProviderBridge.register(t);
        // BlockStateProvider.CODEC now decodes a holder; old codecs that build providers read DIRECT_CODEC.
        LegacyStateProviderCodecAdapter.register(t);
        // The noise sampler, biome lookups and configured features 26.3 reshaped.
        LegacyWorldgenMembersBridge.register263(t);
        // Custom render types built from state shards, resolved onto 26.3 pipelines.
        LegacyRenderTypeBridge.register(t);
        // Structure placements became an interface keyed by codec, and their type was removed.
        LegacyStructurePlacementBridge.register(t);
        // Biome lookup goes through createResolver; an old head handler on the removed lookup needs a wrapper to run in.
        com.retromod.mixin.MixinBiomeResolverRepair.registerClasses(t);
        // Structure lookups take chunk and block coordinates one by one.
        Legacy1201MemberBridge.registerStructureLookups(t);
        // StructurePieceAccessor was deleted; old piece code adds and finds pieces on the builder.
        LegacyStructurePieceAccessorBridge.register(t);
        // TreeGrower takes weighted lists of tree features instead of optional configured feature keys.
        LegacyTreeGrowerConstructorBridge.register(t);
        // The carving engine is gone; old carver classes become carver types that carve nothing.
        LegacyCarverBridge.register(t);
        // TreeFeature, LakeFeature and their configurations became final records; old subclasses get rebuilt bases.
        LegacyVanillaFeatureBridge.register(t);
        // RegistrySetBuilder's bootstrap callback became SingleRegistryBootstrap, and add lost its lifecycle.
        LegacyRegistryBootstrapBridge.register(t);
        // JigsawBlockInfo now holds a position and a state, not a block info.
        LegacyJigsawBlockInfoBridge.register(t);
        // KeyDispatchDataCodec went too; mods built for any version up to 26.2 name it. Material
        // rules, conditions and density functions now return a map codec from codec().
        LegacyKeyDispatchCodecBridge.registerRemovedClass(t);
        LegacyKeyDispatchCodecBridge.registerAccessorBridges(t);
        // Density functions now compile into samplers; old ones keep compute, mapAll and their nested types.
        Legacy263DensityFunctionBridge.register(t);
        // Members and systems 26.3 reshaped: block codecs, model submission, swings, armor trims,
        // inventory and player members, and command sources.
        LegacyBlockCodecBridge.register(t);
        LegacyModelSubmitBridge.register(t);
        LegacySwingBridge.register(t);
        LegacyArmorTrimBridge.register(t);
        Legacy263MemberBridge.register(t);
        // Word wrapping's height, component patch entries, the sign screen's side and text, item layer quads, quad
        // materials and the entity type constructor.
        LegacyReshapedMembers263.register(t);
        // Entity.invulnerableTime went private, calculateViewVector static, and the mineshaft piece generator took the builder.
        LegacyClosedMembers263.register(t);
        LegacyCommandSourceBridge.register(t);
        // BlockPos lost its Vec3i constructor; the coordinates still go to the int one.
        LegacyBlockPosBridge.register(t);
        // Block properties' view-blocking predicate now also receives a box, which an old one ignores.
        LegacyViewBlockingBridge.register(t);
        // emissiveRendering (26.2) and hasPostProcess (26.1) lost their StatePredicate setters too.
        LegacyStatePredicateBridge.register(t);
        // Block.spawnDestroyParticles with a player became spawnDestroyByEntityParticles.
        LegacyDestroyParticlesBridge.register(t);
        registerConsumeEffectConstructors(t);
        // 26.3 made the axe, hoe and shovel sounds holders. The 1.20.5 shims register this bridge
        // too, but a mod built for 1.21.2 to 26.2 never passes through them.
        LegacyHolderConstantBridge.register(t);
        // 26.3 deleted PotionBrewing for minecraft:brewing recipes; old readers get it rebuilt over them.
        LegacyPotionBrewingApi.register(t);
        // 26.3 moved compost chances from ComposterBlock's table into the compostable item component.
        LegacyComposterBridge.register(t);
        // ContextAwarePredicate became a holder of a loot condition, so old triggers read and test that.
        LegacyContextAwarePredicateBridge.register(t);
        // FriendlyByteBuf lost its collection, map, id list, time, key, and hit result helpers.
        LegacyFriendlyByteBufApi.register(t);
        // Villager.FOOD_POINTS became the villager_food component, which any mod up to 26.2 can name.
        LegacyAnimalFoodBridge.register(t);
        // Pack suppliers now open metadata and a stream of packs; old ones answer through openPrimary and openFull.
        LegacyPackSupplierAdapter.register(t);
        // Bonemeal methods take a source now; old overrides answer through the new ones, and old calls pass one.
        LegacyBonemealOverrideAdapter.register(t);
        // The chat listener moved to Gui, the tooltip took a title flag, a tag slot display holds a holder set, a recipe map
        // is built from a lookup, and the JSON folder reader went into the reload listener.
        LegacyMovedMembers263.register(t);
    }

    /**
     * 26.3 gave {@code TeleportRandomlyConsumeEffect} a directional-particles flag and dropped the
     * one-argument constructor. An old call passes {@code true}, the value 26.3's no-argument
     * constructor uses and its codec reads for data that omits the flag.
     */
    static void registerConsumeEffectConstructors(RetromodTransformer t) {
        t.registerSuperConstructorAdapter(
                "net/minecraft/world/item/consume_effects/TeleportRandomlyConsumeEffect", "(F)V", "(FZ)V",
                mv -> mv.visitInsn(org.objectweb.asm.Opcodes.ICONST_1));
    }

    /** {@code com/mojang/blaze3d} became {@code com/mojang/renderpearl} (182 classes). */
    private static void registerRenderLibraryRepackage(RetromodTransformer t) {
        // Subpackages were reorganized, not moved whole, so each class is listed instead of a
        // prefix rewrite. PoseStack, VertexConsumer, BufferBuilder, and ByteBufferBuilder stayed
        // put. The repackage also carries API drift that a class name alone does not describe.
        t.registerClassRedirect("com/mojang/blaze3d/GpuDeviceLossException",
                "com/mojang/renderpearl/api/device/GpuDeviceLossException");
        t.registerClassRedirect("com/mojang/blaze3d/GpuFormat",
                "com/mojang/renderpearl/api/GpuFormat");
        t.registerClassRedirect("com/mojang/blaze3d/GpuFormat$ComponentType",
                "com/mojang/renderpearl/api/GpuFormat$ComponentType");
        t.registerClassRedirect("com/mojang/blaze3d/GpuOutOfMemoryException",
                "com/mojang/renderpearl/api/device/GpuOutOfMemoryException");
        t.registerClassRedirect("com/mojang/blaze3d/IndexType",
                "com/mojang/renderpearl/api/pipeline/IndexType");
        t.registerClassRedirect("com/mojang/blaze3d/PrimitiveTopology",
                "com/mojang/renderpearl/api/pipeline/PrimitiveTopology");
        t.registerClassRedirect("com/mojang/blaze3d/buffers/GpuBuffer",
                "com/mojang/renderpearl/api/buffers/GpuBuffer");
        t.registerClassRedirect("com/mojang/blaze3d/buffers/GpuBuffer$Usage",
                "com/mojang/renderpearl/api/buffers/GpuBuffer$Usage");
        t.registerClassRedirect("com/mojang/blaze3d/buffers/GpuBufferSlice",
                "com/mojang/renderpearl/api/buffers/GpuBufferSlice");
        t.registerClassRedirect("com/mojang/blaze3d/buffers/GpuBufferSlice$MappedView",
                "com/mojang/renderpearl/api/buffers/GpuBufferSlice$MappedView");
        t.registerClassRedirect("com/mojang/blaze3d/buffers/GpuFence",
                "com/mojang/renderpearl/api/commands/GpuFence");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/BufferStorage",
                "com/mojang/renderpearl/backend/opengl/BufferStorage");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/BufferStorage$Immutable",
                "com/mojang/renderpearl/backend/opengl/BufferStorage$Immutable");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/BufferStorage$Mutable",
                "com/mojang/renderpearl/backend/opengl/BufferStorage$Mutable");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/DirectStateAccess",
                "com/mojang/renderpearl/backend/opengl/DirectStateAccess");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/DirectStateAccess$Core",
                "com/mojang/renderpearl/backend/opengl/DirectStateAccess$Core");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/DirectStateAccess$Emulated",
                "com/mojang/renderpearl/backend/opengl/DirectStateAccess$Emulated");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/FrameBufferAttachment",
                "com/mojang/renderpearl/backend/opengl/FrameBufferAttachment");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/FrameBufferCache",
                "com/mojang/renderpearl/backend/opengl/FrameBufferCache");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/FrameBufferCache$CacheKey",
                "com/mojang/renderpearl/backend/opengl/FrameBufferCache$CacheKey");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlBackend",
                "com/mojang/renderpearl/backend/opengl/GlBackend");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlBuffer",
                "com/mojang/renderpearl/backend/opengl/GlBuffer");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlBuffer$Direct",
                "com/mojang/renderpearl/backend/opengl/GlBuffer$Direct");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlBuffer$Direct$1",
                "com/mojang/renderpearl/backend/opengl/GlBuffer$Direct$1");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlCommandEncoder",
                "com/mojang/renderpearl/backend/opengl/GlCommandEncoder");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlConst",
                "com/mojang/renderpearl/backend/opengl/GlConst");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlConst$1",
                "com/mojang/renderpearl/backend/opengl/GlConst$1");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlDebug",
                "com/mojang/renderpearl/backend/opengl/GlDebug");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlDebug$LogEntry",
                "com/mojang/renderpearl/backend/opengl/GlDebug$LogEntry");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlDebugLabel",
                "com/mojang/renderpearl/backend/opengl/GlDebugLabel");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlDebugLabel$Core",
                "com/mojang/renderpearl/backend/opengl/GlDebugLabel$Core");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlDebugLabel$Empty",
                "com/mojang/renderpearl/backend/opengl/GlDebugLabel$Empty");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlDebugLabel$Ext",
                "com/mojang/renderpearl/backend/opengl/GlDebugLabel$Ext");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlDevice",
                "com/mojang/renderpearl/backend/opengl/GlDevice");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlFence",
                "com/mojang/renderpearl/backend/opengl/GlFence");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlHeuristics",
                "com/mojang/renderpearl/backend/opengl/GlHeuristics");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlProgram",
                "com/mojang/renderpearl/backend/opengl/GlProgram");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlProgram$1",
                "com/mojang/renderpearl/backend/opengl/GlProgram$1");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlQueryPool",
                "com/mojang/renderpearl/backend/opengl/GlQueryPool");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlRenderPass",
                "com/mojang/renderpearl/backend/opengl/GlRenderPass");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlRenderPipeline",
                "com/mojang/renderpearl/backend/opengl/GlRenderPipeline");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlSampler",
                "com/mojang/renderpearl/backend/opengl/GlSampler");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlSampler$1",
                "com/mojang/renderpearl/backend/opengl/GlSampler$1");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlShaderModule",
                "com/mojang/renderpearl/backend/opengl/GlShaderModule");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlStateManager",
                "com/mojang/renderpearl/backend/opengl/GlStateManager");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlStateManager$BlendState",
                "com/mojang/renderpearl/backend/opengl/GlStateManager$BlendState");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlStateManager$BooleanState",
                "com/mojang/renderpearl/backend/opengl/GlStateManager$BooleanState");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlStateManager$ColorLogicState",
                "com/mojang/renderpearl/backend/opengl/GlStateManager$ColorLogicState");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlStateManager$CullState",
                "com/mojang/renderpearl/backend/opengl/GlStateManager$CullState");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlStateManager$DepthState",
                "com/mojang/renderpearl/backend/opengl/GlStateManager$DepthState");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlStateManager$PolygonOffsetState",
                "com/mojang/renderpearl/backend/opengl/GlStateManager$PolygonOffsetState");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlStateManager$ScissorState",
                "com/mojang/renderpearl/backend/opengl/GlStateManager$ScissorState");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlStateManager$TextureState",
                "com/mojang/renderpearl/backend/opengl/GlStateManager$TextureState");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlSurface",
                "com/mojang/renderpearl/backend/opengl/GlSurface");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlTexture",
                "com/mojang/renderpearl/backend/opengl/GlTexture");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlTextureView",
                "com/mojang/renderpearl/backend/opengl/GlTextureView");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlTransientMemory",
                "com/mojang/renderpearl/backend/opengl/GlTransientMemory");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlTransientMemory$Fallback",
                "com/mojang/renderpearl/backend/opengl/GlTransientMemory$Fallback");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlTransientMemory$Fallback$GlAllocation",
                "com/mojang/renderpearl/backend/opengl/GlTransientMemory$Fallback$GlAllocation");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlTransientMemory$PersistentMapping",
                "com/mojang/renderpearl/backend/opengl/GlTransientMemory$PersistentMapping");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlTransientMemory$PersistentMapping$GlAllocation",
                "com/mojang/renderpearl/backend/opengl/GlTransientMemory$PersistentMapping$GlAllocation");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlTransientMemory$PersistentMapping$Rotation",
                "com/mojang/renderpearl/backend/opengl/GlTransientMemory$PersistentMapping$Rotation");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlTransientMemory$TransientGpuBuffer",
                "com/mojang/renderpearl/backend/opengl/GlTransientMemory$TransientGpuBuffer");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/GlUtil",
                "com/mojang/renderpearl/backend/opengl/GlUtil");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/Uniform",
                "com/mojang/renderpearl/backend/opengl/Uniform");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/Uniform$Sampler",
                "com/mojang/renderpearl/backend/opengl/Uniform$Sampler");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/Uniform$Ubo",
                "com/mojang/renderpearl/backend/opengl/Uniform$Ubo");
        t.registerClassRedirect("com/mojang/blaze3d/opengl/Uniform$Utb",
                "com/mojang/renderpearl/backend/opengl/Uniform$Utb");
        t.registerClassRedirect("com/mojang/blaze3d/pipeline/BindGroupLayout",
                "com/mojang/renderpearl/api/pipeline/BindGroupLayout");
        t.registerClassRedirect("com/mojang/blaze3d/pipeline/BindGroupLayout$Builder",
                "com/mojang/renderpearl/api/pipeline/BindGroupLayout$Builder");
        t.registerClassRedirect("com/mojang/blaze3d/pipeline/BindGroupLayout$UniformDescription",
                "com/mojang/renderpearl/api/pipeline/BindGroupLayout$UniformDescription");
        t.registerClassRedirect("com/mojang/blaze3d/pipeline/BlendEquation",
                "com/mojang/renderpearl/api/pipeline/BlendEquation");
        t.registerClassRedirect("com/mojang/blaze3d/pipeline/BlendFunction",
                "com/mojang/renderpearl/api/pipeline/BlendFunction");
        t.registerClassRedirect("com/mojang/blaze3d/pipeline/ColorTargetState",
                "com/mojang/renderpearl/api/pipeline/ColorTargetState");
        t.registerClassRedirect("com/mojang/blaze3d/pipeline/ColorTargetState$WriteMask",
                "com/mojang/renderpearl/api/pipeline/ColorTargetState$WriteMask");
        t.registerClassRedirect("com/mojang/blaze3d/pipeline/CompiledRenderPipeline",
                "com/mojang/renderpearl/api/pipeline/CompiledRenderPipeline");
        t.registerClassRedirect("com/mojang/blaze3d/pipeline/DepthStencilState",
                "com/mojang/renderpearl/api/pipeline/DepthStencilState");
        t.registerClassRedirect("com/mojang/blaze3d/pipeline/RenderPipeline",
                "com/mojang/renderpearl/api/pipeline/RenderPipeline");
        t.registerClassRedirect("com/mojang/blaze3d/pipeline/RenderPipeline$Builder",
                "com/mojang/renderpearl/api/pipeline/RenderPipeline$Builder");
        t.registerClassRedirect("com/mojang/blaze3d/pipeline/RenderPipeline$Snippet",
                "com/mojang/renderpearl/api/pipeline/RenderPipeline$Snippet");
        t.registerClassRedirect("com/mojang/blaze3d/platform/BlendFactor",
                "com/mojang/renderpearl/api/pipeline/BlendFactor");
        t.registerClassRedirect("com/mojang/blaze3d/platform/BlendOp",
                "com/mojang/renderpearl/api/pipeline/BlendOp");
        t.registerClassRedirect("com/mojang/blaze3d/platform/CompareOp",
                "com/mojang/renderpearl/api/pipeline/CompareOp");
        t.registerClassRedirect("com/mojang/blaze3d/platform/PolygonMode",
                "com/mojang/renderpearl/api/pipeline/PolygonMode");
        t.registerClassRedirect("com/mojang/blaze3d/shaders/GpuDebugOptions",
                "com/mojang/renderpearl/api/device/GpuDebugOptions");
        t.registerClassRedirect("com/mojang/blaze3d/shaders/ShaderSource",
                "com/mojang/renderpearl/api/pipeline/ShaderSource");
        t.registerClassRedirect("com/mojang/blaze3d/shaders/ShaderType",
                "com/mojang/renderpearl/api/pipeline/ShaderType");
        t.registerClassRedirect("com/mojang/blaze3d/shaders/UniformType",
                "com/mojang/renderpearl/api/pipeline/UniformType");
        t.registerClassRedirect("com/mojang/blaze3d/systems/BackendCreationException",
                "com/mojang/renderpearl/api/device/BackendCreationException");
        t.registerClassRedirect("com/mojang/blaze3d/systems/BackendCreationException$Reason",
                "com/mojang/renderpearl/api/device/BackendCreationException$Reason");
        t.registerClassRedirect("com/mojang/blaze3d/systems/CommandEncoder",
                "com/mojang/renderpearl/api/commands/CommandEncoder");
        t.registerClassRedirect("com/mojang/blaze3d/systems/CommandEncoderBackend",
                "com/mojang/renderpearl/backend/api/CommandEncoderBackend");
        t.registerClassRedirect("com/mojang/blaze3d/systems/DeviceFeatures",
                "com/mojang/renderpearl/api/device/DeviceFeatures");
        t.registerClassRedirect("com/mojang/blaze3d/systems/DeviceInfo",
                "com/mojang/renderpearl/api/device/DeviceInfo");
        t.registerClassRedirect("com/mojang/blaze3d/systems/DeviceLimits",
                "com/mojang/renderpearl/api/device/DeviceLimits");
        t.registerClassRedirect("com/mojang/blaze3d/systems/DeviceType",
                "com/mojang/renderpearl/api/device/DeviceType");
        t.registerClassRedirect("com/mojang/blaze3d/systems/GpuBackend",
                "com/mojang/renderpearl/api/device/GpuBackend");
        t.registerClassRedirect("com/mojang/blaze3d/systems/GpuDevice",
                "com/mojang/renderpearl/api/device/GpuDevice");
        t.registerClassRedirect("com/mojang/blaze3d/systems/GpuDeviceBackend",
                "com/mojang/renderpearl/backend/api/GpuDeviceBackend");
        t.registerClassRedirect("com/mojang/blaze3d/systems/GpuQuery",
                "com/mojang/renderpearl/api/commands/GpuQuery");
        t.registerClassRedirect("com/mojang/blaze3d/systems/GpuQueryPool",
                "com/mojang/renderpearl/api/commands/GpuQueryPool");
        t.registerClassRedirect("com/mojang/blaze3d/systems/GpuSurface",
                "com/mojang/renderpearl/api/device/GpuSurface");
        t.registerClassRedirect("com/mojang/blaze3d/systems/GpuSurface$Configuration",
                "com/mojang/renderpearl/api/device/GpuSurface$Configuration");
        t.registerClassRedirect("com/mojang/blaze3d/systems/GpuSurface$PresentMode",
                "com/mojang/renderpearl/api/device/GpuSurface$PresentMode");
        t.registerClassRedirect("com/mojang/blaze3d/systems/GpuSurfaceBackend",
                "com/mojang/renderpearl/backend/api/GpuSurfaceBackend");
        t.registerClassRedirect("com/mojang/blaze3d/systems/HintsAndWorkarounds",
                "com/mojang/renderpearl/api/device/HintsAndWorkarounds");
        t.registerClassRedirect("com/mojang/blaze3d/systems/RenderPass",
                "com/mojang/renderpearl/api/commands/RenderPass");
        t.registerClassRedirect("com/mojang/blaze3d/systems/RenderPass$Draw",
                "com/mojang/renderpearl/api/commands/RenderPass$Draw");
        t.registerClassRedirect("com/mojang/blaze3d/systems/RenderPass$RenderArea",
                "com/mojang/renderpearl/api/commands/RenderPass$RenderArea");
        t.registerClassRedirect("com/mojang/blaze3d/systems/RenderPass$UniformUploader",
                "com/mojang/renderpearl/api/commands/RenderPass$UniformUploader");
        t.registerClassRedirect("com/mojang/blaze3d/systems/RenderPassBackend",
                "com/mojang/renderpearl/backend/api/RenderPassBackend");
        t.registerClassRedirect("com/mojang/blaze3d/systems/RenderPassDescriptor",
                "com/mojang/renderpearl/api/commands/RenderPassDescriptor");
        t.registerClassRedirect("com/mojang/blaze3d/systems/RenderPassDescriptor$Attachment",
                "com/mojang/renderpearl/api/commands/RenderPassDescriptor$Attachment");
        t.registerClassRedirect("com/mojang/blaze3d/systems/SurfaceException",
                "com/mojang/renderpearl/api/device/SurfaceException");
        t.registerClassRedirect("com/mojang/blaze3d/systems/TracyGpuProfiler",
                "com/mojang/renderpearl/frontend/TracyGpuProfiler");
        t.registerClassRedirect("com/mojang/blaze3d/systems/TransientMemory",
                "com/mojang/renderpearl/api/buffers/TransientMemory");
        t.registerClassRedirect("com/mojang/blaze3d/textures/AddressMode",
                "com/mojang/renderpearl/api/textures/AddressMode");
        t.registerClassRedirect("com/mojang/blaze3d/textures/FilterMode",
                "com/mojang/renderpearl/api/textures/FilterMode");
        t.registerClassRedirect("com/mojang/blaze3d/textures/GpuSampler",
                "com/mojang/renderpearl/api/textures/GpuSampler");
        t.registerClassRedirect("com/mojang/blaze3d/textures/GpuTexture",
                "com/mojang/renderpearl/api/textures/GpuTexture");
        t.registerClassRedirect("com/mojang/blaze3d/textures/GpuTexture$Usage",
                "com/mojang/renderpearl/api/textures/GpuTexture$Usage");
        t.registerClassRedirect("com/mojang/blaze3d/textures/GpuTextureView",
                "com/mojang/renderpearl/api/textures/GpuTextureView");
        t.registerClassRedirect("com/mojang/blaze3d/util/TransientBlockAllocator",
                "com/mojang/renderpearl/backend/util/TransientBlockAllocator");
        t.registerClassRedirect("com/mojang/blaze3d/util/TransientBlockAllocator$Allocation",
                "com/mojang/renderpearl/backend/util/TransientBlockAllocator$Allocation");
        t.registerClassRedirect("com/mojang/blaze3d/util/TransientBlockAllocator$Allocator",
                "com/mojang/renderpearl/backend/util/TransientBlockAllocator$Allocator");
        t.registerClassRedirect("com/mojang/blaze3d/util/TransientBlockAllocator$Allocator$1",
                "com/mojang/renderpearl/backend/util/TransientBlockAllocator$Allocator$1");
        t.registerClassRedirect("com/mojang/blaze3d/vertex/VertexFormat",
                "com/mojang/renderpearl/api/vertex/VertexFormat");
        t.registerClassRedirect("com/mojang/blaze3d/vertex/VertexFormat$Builder",
                "com/mojang/renderpearl/api/vertex/VertexFormat$Builder");
        t.registerClassRedirect("com/mojang/blaze3d/vertex/VertexFormatElement",
                "com/mojang/renderpearl/api/vertex/VertexFormatElement");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/Destroyable",
                "com/mojang/renderpearl/backend/vulkan/Destroyable");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/DestructionQueue",
                "com/mojang/renderpearl/backend/vulkan/DestructionQueue");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/DestructionQueue$Destroyer",
                "com/mojang/renderpearl/backend/vulkan/DestructionQueue$Destroyer");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/VulkanBackend",
                "com/mojang/renderpearl/backend/vulkan/VulkanBackend");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/VulkanCommandEncoder",
                "com/mojang/renderpearl/backend/vulkan/VulkanCommandEncoder");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/VulkanCommandEncoder$1",
                "com/mojang/renderpearl/backend/vulkan/VulkanCommandEncoder$1");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/VulkanCommandPool",
                "com/mojang/renderpearl/backend/vulkan/VulkanCommandPool");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/VulkanConst",
                "com/mojang/renderpearl/backend/vulkan/VulkanConst");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/VulkanConst$1",
                "com/mojang/renderpearl/backend/vulkan/VulkanConst$1");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/VulkanDebug",
                "com/mojang/renderpearl/backend/vulkan/VulkanDebug");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/VulkanDebug$Disabled",
                "com/mojang/renderpearl/backend/vulkan/VulkanDebug$Disabled");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/VulkanDebug$Enabled",
                "com/mojang/renderpearl/backend/vulkan/VulkanDebug$Enabled");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/VulkanDevice",
                "com/mojang/renderpearl/backend/vulkan/VulkanDevice");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/VulkanGpuBuffer",
                "com/mojang/renderpearl/backend/vulkan/VulkanGpuBuffer");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/VulkanGpuBuffer$Direct",
                "com/mojang/renderpearl/backend/vulkan/VulkanGpuBuffer$Direct");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/VulkanGpuBuffer$Direct$1",
                "com/mojang/renderpearl/backend/vulkan/VulkanGpuBuffer$Direct$1");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/VulkanGpuSampler",
                "com/mojang/renderpearl/backend/vulkan/VulkanGpuSampler");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/VulkanGpuSurface",
                "com/mojang/renderpearl/backend/vulkan/VulkanGpuSurface");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/VulkanGpuTexture",
                "com/mojang/renderpearl/backend/vulkan/VulkanGpuTexture");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/VulkanGpuTextureView",
                "com/mojang/renderpearl/backend/vulkan/VulkanGpuTextureView");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/VulkanInstance",
                "com/mojang/renderpearl/backend/vulkan/VulkanInstance");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/VulkanPhysicalDevice",
                "com/mojang/renderpearl/backend/vulkan/VulkanPhysicalDevice");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/VulkanQueryPool",
                "com/mojang/renderpearl/backend/vulkan/VulkanQueryPool");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/VulkanQueue",
                "com/mojang/renderpearl/backend/vulkan/VulkanQueue");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/VulkanQueue$Submission",
                "com/mojang/renderpearl/backend/vulkan/VulkanQueue$Submission");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/VulkanQueue$Submission$SemaphoreOp",
                "com/mojang/renderpearl/backend/vulkan/VulkanQueue$Submission$SemaphoreOp");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/VulkanQueue$Submission$SubmitStage",
                "com/mojang/renderpearl/backend/vulkan/VulkanQueue$Submission$SubmitStage");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/VulkanRenderPass",
                "com/mojang/renderpearl/backend/vulkan/VulkanRenderPass");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/VulkanRenderPass$1",
                "com/mojang/renderpearl/backend/vulkan/VulkanRenderPass$1");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/VulkanRenderPipeline",
                "com/mojang/renderpearl/backend/vulkan/VulkanRenderPipeline");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/VulkanTransientMemory",
                "com/mojang/renderpearl/backend/vulkan/VulkanTransientMemory");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/VulkanTransientMemory$TransientGpuBuffer",
                "com/mojang/renderpearl/backend/vulkan/VulkanTransientMemory$TransientGpuBuffer");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/VulkanTransientMemory$VulkanAllocation",
                "com/mojang/renderpearl/backend/vulkan/VulkanTransientMemory$VulkanAllocation");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/VulkanUtils",
                "com/mojang/renderpearl/backend/vulkan/VulkanUtils");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/VulkanUtils$DeviceUUID",
                "com/mojang/renderpearl/backend/vulkan/VulkanUtils$DeviceUUID");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/checkpoints/AbstractCheckpointStorage",
                "com/mojang/renderpearl/backend/vulkan/checkpoints/AbstractCheckpointStorage");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/checkpoints/AbstractCheckpointStorage$Checkpoint",
                "com/mojang/renderpearl/backend/vulkan/checkpoints/AbstractCheckpointStorage$Checkpoint");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/checkpoints/AbstractCheckpointStorage$Frame",
                "com/mojang/renderpearl/backend/vulkan/checkpoints/AbstractCheckpointStorage$Frame");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/checkpoints/AmdCheckpointExtension",
                "com/mojang/renderpearl/backend/vulkan/checkpoints/AmdCheckpointExtension");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/checkpoints/AmdCheckpointExtension$AmdCheckpointStorage",
                "com/mojang/renderpearl/backend/vulkan/checkpoints/AmdCheckpointExtension$AmdCheckpointStorage");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/checkpoints/CheckpointExtension",
                "com/mojang/renderpearl/backend/vulkan/checkpoints/CheckpointExtension");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/checkpoints/CheckpointExtension$CheckpointStorage",
                "com/mojang/renderpearl/backend/vulkan/checkpoints/CheckpointExtension$CheckpointStorage");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/checkpoints/CheckpointExtension$CheckpointType",
                "com/mojang/renderpearl/backend/vulkan/checkpoints/CheckpointExtension$CheckpointType");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/checkpoints/CheckpointExtension$QueueCheckpoints",
                "com/mojang/renderpearl/backend/vulkan/checkpoints/CheckpointExtension$QueueCheckpoints");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/checkpoints/CheckpointExtension$StageCheckpoint",
                "com/mojang/renderpearl/backend/vulkan/checkpoints/CheckpointExtension$StageCheckpoint");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/checkpoints/NoopCheckpointExtension",
                "com/mojang/renderpearl/backend/vulkan/checkpoints/NoopCheckpointExtension");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/checkpoints/NoopCheckpointExtension$NoopCheckpointStorage",
                "com/mojang/renderpearl/backend/vulkan/checkpoints/NoopCheckpointExtension$NoopCheckpointStorage");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/checkpoints/NvidiaCheckpointExtension",
                "com/mojang/renderpearl/backend/vulkan/checkpoints/NvidiaCheckpointExtension");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/checkpoints/NvidiaCheckpointExtension$NvidiaCheckpointStorage",
                "com/mojang/renderpearl/backend/vulkan/checkpoints/NvidiaCheckpointExtension$NvidiaCheckpointStorage");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/glsl/GlslCompiler",
                "com/mojang/renderpearl/frontend/shaders/GlslCompiler");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/glsl/ShaderCompileException",
                "com/mojang/renderpearl/util/ShaderCompileException");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/init/VulkanFeature",
                "com/mojang/renderpearl/backend/vulkan/init/VulkanFeature");
        t.registerClassRedirect("com/mojang/blaze3d/vulkan/init/VulkanPNextStruct",
                "com/mojang/renderpearl/backend/vulkan/init/VulkanPNextStruct");
    }

    /** Moves and renames outside the rendering library (45 classes). */
    /**
     * 26.3 ships authlib 10, which renamed the session service and moved the profile types from
     * {@code yggdrasil} to {@code services}. Each pair was checked member by member against
     * authlib 9.0.75 and 10.0.77 and is identical apart from the package, and 26.3's
     * {@code Services.sessionService()} returns the new type. Found on Head Index (#292), whose
     * {@code /head player} command looks profiles up through it. The Yggdrasil implementation
     * classes are gone with no same-name successor and are left unmapped.
     */
    /**
     * 26.3 moved input from GLFW to SDL. Every key and mouse button was renumbered, and a mod
     * built earlier inlined the GLFW numbers, so its keybinds landed on unrelated keys. Two changes
     * also crash outright: {@code InputConstants.Type} lost {@code KEYSYM} and {@code SCANCODE}
     * for {@code KEYBOARD}, and {@code isKeyDown} lost its {@code Window} parameter. Keybind
     * constructors and literal codes passed to {@code isKeyDown} and {@code getOrCreate} are
     * translated by constant name through {@code RetroKeyMapping}; a GLFW host is left alone.
     * Not covered: {@code ToggleKeyMapping}, a {@code KeyMapping} subclass's {@code super(...)},
     * and Forge's own conflict-context constructors that already take a {@code Category} (mods
     * built for 1.21.9 to 26.2), which keep their GLFW defaults.
     */
    private static void registerSdlInputBridges(RetromodTransformer t) {
        String poly = "com/retromod/polyfill/minecraft/RetroKeyMapping";
        Common_1_21_11_to_26_1_ClassMoves.ensureSyntheticRegistered(t, poly);
        String constants = "com/mojang/blaze3d/platform/InputConstants";
        String type = constants + "$Type";
        String typeDesc = "L" + type + ";";
        // KEYSYM only. SCANCODE is left alone: a switch over Type compiles to a $SwitchMap whose
        // initializer already ignores a missing constant, while mapping both onto KEYBOARD would
        // send every keyboard key down the SCANCODE branch.
        t.registerFieldRedirect(type, "KEYSYM", typeDesc, type, "KEYBOARD", typeDesc);

        // The window parameter is gone. This form passes the code through; LegacyKeyCodeAdapter
        // switches a call with a literal GLFW code to the translating one, because a code read at
        // runtime is already numbered by the host. getOrCreate(int) still exists, so only its
        // literal calls are rerouted, by the same adapter.
        t.registerMethodRedirect(constants, "isKeyDown",
                "(Lcom/mojang/blaze3d/platform/Window;I)Z", poly, "isKeyDownUntranslated",
                "(Ljava/lang/Object;I)Z");

        // 1.21.9 to 26.2 mods already pass a Category; route them through the translation too.
        String category = "Lnet/minecraft/client/KeyMapping$Category;";
        String context = "Lnet/neoforged/neoforge/client/settings/IKeyConflictContext;";
        String modifier = "Lnet/neoforged/neoforge/client/settings/KeyModifier;";
        String name = "Ljava/lang/String;";
        String obj = "Ljava/lang/Object;";
        String[][] categoryForms = {
            {"(" + name + "I" + category + ")V", "createWithCategory", "(" + name + "I" + obj + ")"},
            {"(" + name + typeDesc + "I" + category + ")V", "createTypedWithCategory",
                "(" + name + obj + "I" + obj + ")"},
            {"(" + name + typeDesc + "I" + category + "I)V", "createTypedWithCategoryOrder",
                "(" + name + obj + "I" + obj + "I)"},
            {"(" + name + context + typeDesc + "I" + category + ")V", "createConflictWithCategory",
                "(" + name + obj + obj + "I" + obj + ")"},
            {"(" + name + context + modifier + typeDesc + "I" + category + ")V",
                "createConflictModifierWithCategory", "(" + name + obj + obj + obj + "I" + obj + ")"},
        };
        for (String[] form : categoryForms) {
            t.registerConstructorRedirect("net/minecraft/client/KeyMapping", form[0], poly, form[1],
                    form[2] + obj);
        }
    }

    /** Answers a mod's own GLFW polls on 26.3, whose libraries replace LWJGL's GLFW with SDL. */
    private static void registerGlfwPolls(RetromodTransformer t) {
        // Without this the first GLFW call fails with NoClassDefFoundError: org/lwjgl/glfw/GLFW,
        // often in a per-frame render hook that takes the game down before the title screen.
        String glfw = "org/lwjgl/glfw/GLFW";
        String poly = LegacyKeyCodeAdapter.POLY;
        Common_1_21_11_to_26_1_ClassMoves.ensureSyntheticRegistered(t, poly);
        // Answer from what replaced GLFW: time from Blaze3D's SDL clock, keys and buttons from
        // Minecraft's input state, and the cursor from the mouse handler. Like isKeyDown, a literal
        // key or button is translated from GLFW numbering by LegacyKeyCodeAdapter; a code read at
        // runtime is already the host's.
        t.registerMethodRedirect(glfw, "glfwGetTime", "()D",
                "com/mojang/blaze3d/Blaze3D", "getTime", "()D");
        t.registerMethodRedirect(glfw, "glfwGetKey", "(JI)I", poly, "glfwGetKeyUntranslated", "(JI)I");
        t.registerMethodRedirect(glfw, "glfwGetMouseButton", "(JI)I",
                poly, "glfwGetMouseButtonUntranslated", "(JI)I");
        t.registerMethodRedirect(glfw, "glfwGetCursorPos", "(J[D[D)V",
                poly, "glfwGetCursorPos", "(J[D[D)V");
        // Key names, key scancodes, the current context and tinyfd's dialogs have no host form, so they are rebuilt on SDL.
        LegacyGlfwBridge.register(t);
    }

    private static void registerAuthlibMoves(RetromodTransformer t) {
        String authlib = "com/mojang/authlib/";
        t.registerClassRedirect(authlib + "minecraft/MinecraftSessionService",
                authlib + "minecraft/SessionService");
        for (String moved : new String[]{"ProfileResult", "ProfileActionType",
                "ProfileNotFoundException"}) {
            t.registerClassRedirect(authlib + "yggdrasil/" + moved, authlib + "services/" + moved);
        }
    }

    /** Tag constants 26.3 renamed, each tag holding the same entries under its new name. */
    private static void registerTagRenames(RetromodTransformer t) {
        renameTag(t, "net/minecraft/tags/BlockTags", "CONVERTABLE_TO_MUD", "CONVERTIBLE_TO_MUD");
        // The explorer map tags are now named after the structure each map leads to.
        renameTag(t, "net/minecraft/tags/StructureTags", "ON_JUNGLE_EXPLORER_MAPS", "ON_JUNGLE_PYRAMID_MAPS");
        renameTag(t, "net/minecraft/tags/StructureTags", "ON_SWAMP_EXPLORER_MAPS", "ON_SWAMP_HUT_MAPS");
        renameTag(t, "net/minecraft/tags/StructureTags", "ON_WOODLAND_EXPLORER_MAPS", "ON_WOODLAND_MANSION_MAPS");
        renameTag(t, "net/minecraft/tags/StructureTags", "ON_OCEAN_EXPLORER_MAPS", "ON_OCEAN_MONUMENT_MAPS");
        renameTag(t, "net/minecraft/tags/StructureTags", "ON_TRIAL_CHAMBERS_MAPS", "ON_BURIED_TRIAL_CHAMBERS_MAPS");
    }

    private static void renameTag(RetromodTransformer t, String owner, String oldName, String newName) {
        t.registerFieldRedirect(owner, oldName, "Lnet/minecraft/tags/TagKey;", owner, newName, "Lnet/minecraft/tags/TagKey;");
    }

    /** The surface rule classes 26.3 renamed to material rules, and the old API rebuilt on them. */
    static void registerSurfaceRuleMoves(RetromodTransformer t) {
        // 26.3 renamed surface rules to material rules with the same factories and records, so
        // code that builds them, such as MCreator's overworld biome splice, keeps loading.
        String surface = "net/minecraft/world/level/levelgen/SurfaceRules";
        String material = "net/minecraft/world/level/levelgen/material/";
        String[][] surfaceRules = {
            {"", "MaterialRules"}, {"$RuleSource", "rule/MaterialRule"},
            {"$ConditionSource", "condition/MaterialCondition"}, {"$SequenceRuleSource", "rule/SequenceRule"},
            {"$TestRuleSource", "rule/ConditionRule"}, {"$BlockRuleSource", "rule/BlockRule"},
            {"$Bandlands", "rule/BandlandsRule"}, {"$NotConditionSource", "condition/NotCondition"},
            {"$BiomeConditionSource", "condition/BiomeCondition"}, {"$Hole", "condition/HoleCondition"},
            {"$Steep", "condition/SteepCondition"}, {"$Temperature", "condition/TemperatureCondition"},
            {"$AbovePreliminarySurface", "condition/AbovePreliminarySurfaceCondition"},
        };
        for (String[] rule : surfaceRules) {
            t.registerClassRedirect(surface + rule[0], material + rule[1]);
        }
        t.registerClassRedirect("net/minecraft/world/level/levelgen/SurfaceRules$NoiseThresholdConditionSource",
                "net/minecraft/world/level/levelgen/material/condition/NoiseThresholdCondition");
        t.registerClassRedirect("net/minecraft/world/level/levelgen/SurfaceRules$StoneDepthCheck",
                "net/minecraft/world/level/levelgen/material/condition/StoneDepthCondition");
        t.registerClassRedirect("net/minecraft/world/level/levelgen/SurfaceRules$VerticalGradientConditionSource",
                "net/minecraft/world/level/levelgen/material/condition/VerticalGradientCondition");
        t.registerClassRedirect("net/minecraft/world/level/levelgen/SurfaceRules$WaterConditionSource",
                "net/minecraft/world/level/levelgen/material/condition/WaterCondition");
        t.registerClassRedirect("net/minecraft/world/level/levelgen/SurfaceRules$YConditionSource",
                "net/minecraft/world/level/levelgen/material/condition/YCondition");
        // The rest of the old API (isBiome without a lookup, the evaluated rule and context, the old
        // constants) is rebuilt on top of these names.
        Legacy263SurfaceRuleBridge.register(t);
    }

    private static void registerVanillaMoves(RetromodTransformer t) {
        // Several only fix capitalization, such as EnderMan to Enderman and RedStoneWireBlock to
        // RedstoneWireBlock.
        t.registerClassRedirect("com/mojang/realmsclient/RealmsMainScreen$NotificationButton",
                "com/mojang/realmsclient/gui/RealmsHeader$NotificationButton");
        t.registerClassRedirect("net/minecraft/client/gui/screens/options/WorldOptionsScreen",
                "net/minecraft/client/gui/screens/WorldOptionsScreen");
        t.registerClassRedirect("net/minecraft/client/particle/SoulParticle",
                "net/minecraft/client/particle/EmissiveRisingParticle");
        t.registerClassRedirect("net/minecraft/client/particle/SoulParticle$EmissiveProvider",
                "net/minecraft/client/particle/EmissiveRisingParticle$EmissiveProvider");
        t.registerClassRedirect("net/minecraft/client/particle/SoulParticle$Provider",
                "net/minecraft/client/particle/EmissiveRisingParticle$Provider");
        t.registerClassRedirect("net/minecraft/client/renderer/DynamicUniforms$ChunkSectionInfo",
                "net/minecraft/client/renderer/DynamicGpuData$ChunkSectionInfo");
        t.registerClassRedirect("net/minecraft/client/renderer/DynamicUniforms$Transform",
                "net/minecraft/client/renderer/DynamicGpuData$Transform");
        t.registerClassRedirect("net/minecraft/client/renderer/ItemInHandRenderer$1",
                "net/minecraft/client/renderer/FirstPersonHandsAndItemsRenderer$1");
        // PoseStack.mulPose(Quaternionfc) became rotate(Quaternionfc); the Matrix4fc and
        // Transformation overloads kept the old name. The concrete Quaternionf spelling that
        // 1.21.x mods carry is mapped straight to the new name as well.
        String poseStack = "com/mojang/blaze3d/vertex/PoseStack";
        t.registerMethodRedirect(poseStack, "mulPose", "(Lorg/joml/Quaternionfc;)V",
                poseStack, "rotate", "(Lorg/joml/Quaternionfc;)V");
        t.registerMethodRedirect(poseStack, "mulPose", "(Lorg/joml/Quaternionf;)V",
                poseStack, "rotate", "(Lorg/joml/Quaternionfc;)V");
        // SignText.setColor(DyeColor) became withColor(DyeColor) with the same descriptor. The fuzzy
        // resolver does not read a swapped word as a rename, so this one is pinned here.
        String signText = "net/minecraft/world/level/block/entity/SignText";
        String withDye = "(Lnet/minecraft/world/item/DyeColor;)L" + signText + ";";
        t.registerMethodRedirect(signText, "setColor", withDye, signText, "withColor", withDye);
        // Axis.of(Vector3f) became Axis.of(Vector3fc), the JOML widening 26.2 applied elsewhere.
        // The value on the stack already implements Vector3fc, so only the descriptor changes.
        // The method dates from 1.19.3, so 1.20.1 mods call it too.
        t.registerConvertingRedirect("com/mojang/math/Axis", "of",
                "(Lorg/joml/Vector3f;)Lcom/mojang/math/Axis;",
                "com/mojang/math/Axis", "of", "(Lorg/joml/Vector3fc;)Lcom/mojang/math/Axis;", 0, 0);
        // RenderTypes.armorEntityGlint() is gone. trimmedArmorGlint() builds the same render type
        // under a new name: the glint pipeline, the armor glint texture and texturing, and the view
        // offset layering, plus a forced solid model phase. Custom armor layers draw their
        // enchantment shine with it.
        String renderTypes = "net/minecraft/client/renderer/rendertype/RenderTypes";
        String renderTypeGetter = "()Lnet/minecraft/client/renderer/rendertype/RenderType;";
        t.registerMethodRedirect(renderTypes, "armorEntityGlint", renderTypeGetter,
                renderTypes, "trimmedArmorGlint", renderTypeGetter);
        // entityGlint() went the same way: patternedShieldGlint() is its glint pipeline, item glint
        // texture and entity glint texturing with no layering, plus the forced solid model phase.
        // glint() and glintTranslucent() have no standalone successor and stay unbridged.
        t.registerMethodRedirect(renderTypes, "entityGlint", renderTypeGetter,
                renderTypes, "patternedShieldGlint", renderTypeGetter);
        // The hand-selection enum moved into the new first-person render state with the same
        // constants, renderMainHand/renderOffHand fields, and (boolean, boolean) constructor.
        t.registerClassRedirect("net/minecraft/client/renderer/ItemInHandRenderer$HandRenderSelection",
                "net/minecraft/client/renderer/state/level/FirstPersonHandsAndItemsRenderState$HandRenderSelection");
        t.registerClassRedirect("net/minecraft/client/renderer/ShaderManager$CompilationCache",
                "net/minecraft/client/renderer/ShaderManager$PostChainCache");
        // The shader manager's field for that cache was renamed with it.
        t.registerFieldRedirect("net/minecraft/client/renderer/ShaderManager", "compilationCache",
                "net/minecraft/client/renderer/ShaderManager", "postChains");
        // Overlay.isPauseScreen became isPausing. Screen keeps isPauseScreen, so only calls that reach an overlay follow.
        String overlay = "net/minecraft/client/gui/screens/Overlay";
        t.registerInheritedMethodRedirect(overlay, "isPauseScreen", "()Z", overlay, "isPausing", "()Z");
        t.registerMethodRename(overlay, "isPauseScreen", "isPausing");
        t.registerClassRedirect("net/minecraft/core/RegistryCodecs",
                "net/minecraft/core/registries/codec/RegistryCodecs");
        t.registerClassRedirect("net/minecraft/core/RegistrySetBuilder$LazyHolder",
                "net/minecraft/core/registries/PatchedRegistry$LazyHolder");
        t.registerClassRedirect("net/minecraft/resources/HolderSetCodec",
                "net/minecraft/core/registries/codec/HolderSetCodec");
        t.registerClassRedirect("net/minecraft/resources/RegistryFileCodec",
                "net/minecraft/core/registries/codec/RegistryFileCodec");
        t.registerClassRedirect("net/minecraft/resources/RegistryFixedCodec",
                "net/minecraft/core/registries/codec/RegistryFixedCodec");
        registerRegistryCodecFactories(t);
        t.registerClassRedirect("net/minecraft/server/commands/ItemCommands",
                "net/minecraft/server/commands/item/ItemCommands");
        t.registerClassRedirect("net/minecraft/server/packs/AbstractPackResources",
                "net/minecraft/server/packs/AbstractPackMetadataResources");
        // The new base reads only metadata, so an old pack it now extends also has to stay a PackResources.
        LegacyPackResourcesBaseAdapter.register(t);
        t.registerClassRedirect("net/minecraft/server/packs/CompositePackResources",
                "net/minecraft/server/packs/OverlayedPackResources");
        t.registerClassRedirect("net/minecraft/util/datafix/fixes/AbstractBlockPropertyFix",
                "net/minecraft/util/datafix/fixes/LegacyAbstractBlockPropertyFix");
        t.registerClassRedirect("net/minecraft/util/datafix/fixes/BlockPropertyRenameAndFix",
                "net/minecraft/util/datafix/fixes/LegacyBlockPropertyRenameAndFix");
        t.registerClassRedirect("net/minecraft/util/datafix/fixes/BlockRenameFix",
                "net/minecraft/util/datafix/fixes/LegacyBlockRenameFix");
        t.registerClassRedirect("net/minecraft/util/datafix/fixes/BlockRenameFix$1",
                "net/minecraft/util/datafix/fixes/LegacyBlockRenameFix$1");
        t.registerClassRedirect("net/minecraft/world/clock/ServerClockManager$ClockInstance",
                "net/minecraft/world/clock/ServerClockManager$ServerClockInstance");
        t.registerClassRedirect("net/minecraft/client/ClientClockManager$ClockInstance",
                "net/minecraft/client/ClientClockManager$ClientClockInstance");
        t.registerClassRedirect("net/minecraft/client/resources/sounds/UnderwaterAmbientSoundInstances$SubSound",
                "net/minecraft/client/resources/sounds/UnderLiquidSubSound");
        t.registerClassRedirect("net/minecraft/world/level/storage/loot/predicates/LootItemConditions",
                "net/minecraft/world/level/storage/loot/predicates/LootItemConditionTypes");
        t.registerClassRedirect("net/minecraft/world/entity/ai/goal/CatLieOnBedGoal",
                "net/minecraft/world/entity/ai/goal/CatLieOnBlockGoal");
        t.registerClassRedirect("net/minecraft/world/entity/monster/EnderMan",
                "net/minecraft/world/entity/monster/Enderman");
        t.registerClassRedirect("net/minecraft/world/entity/monster/EnderMan$EndermanFreezeWhenLookedAt",
                "net/minecraft/world/entity/monster/Enderman$EndermanFreezeWhenLookedAt");
        t.registerClassRedirect("net/minecraft/world/entity/monster/EnderMan$EndermanLookForPlayerGoal",
                "net/minecraft/world/entity/monster/Enderman$EndermanLookForPlayerGoal");
        t.registerClassRedirect("net/minecraft/world/entity/monster/EnderMan$EndermanTakeBlockGoal",
                "net/minecraft/world/entity/monster/Enderman$EndermanTakeBlockGoal");
        t.registerClassRedirect("net/minecraft/world/entity/monster/EnderMan$EndermanLeaveBlockGoal",
                "net/minecraft/world/entity/monster/Enderman$EndermanLeaveBlockGoal");
        t.registerClassRedirect("net/minecraft/world/level/biome/Climate$SpawnFinder$Result",
                "net/minecraft/world/level/levelgen/NoiseSpawnFinder$Result");
        t.registerClassRedirect("net/minecraft/world/level/block/RedStoneWireBlock",
                "net/minecraft/world/level/block/RedstoneWireBlock");
        t.registerClassRedirect("net/minecraft/world/level/block/RedStoneWireBlock$1",
                "net/minecraft/world/level/block/RedstoneWireBlock$1");
        t.registerClassRedirect("net/minecraft/world/level/levelgen/DensityFunction",
                "net/minecraft/world/level/levelgen/densityfunction/DensityFunction");
        t.registerClassRedirect("net/minecraft/world/level/levelgen/DensityFunctions",
                "net/minecraft/world/level/levelgen/densityfunction/DensityFunctions");
        t.registerClassRedirect("net/minecraft/world/level/levelgen/DensityFunctions$HolderHolder",
                "net/minecraft/world/level/levelgen/densityfunction/DensityFunctions$HolderHolder");
        t.registerClassRedirect("net/minecraft/world/level/levelgen/DensityFunctions$Spline$Coordinate",
                "net/minecraft/world/level/levelgen/densityfunction/op/SplineFunction$Coordinate");
        registerSurfaceRuleMoves(t);
        t.registerClassRedirect("net/minecraft/world/level/levelgen/SurfaceSystem$1",
                "net/minecraft/world/level/levelgen/material/MaterialSystem$1");
        t.registerClassRedirect("net/minecraft/world/level/levelgen/feature/configurations/BlockColumnConfiguration$Layer",
                "net/minecraft/world/level/levelgen/feature/BlockColumnFeature$Layer");
        t.registerClassRedirect("net/minecraft/world/level/levelgen/feature/configurations/TemplateFeatureConfiguration$TemplateEntry",
                "net/minecraft/world/level/levelgen/feature/TemplateFeature$TemplateEntry");
        t.registerClassRedirect("net/minecraft/world/level/levelgen/structure/placement/StructurePlacement$ExclusionZone",
                "net/minecraft/world/level/levelgen/structure/placement/AbstractSpreadingStructurePlacement$ExclusionZone");
        t.registerClassRedirect("net/minecraft/world/level/levelgen/structure/placement/StructurePlacement$FrequencyReducer",
                "net/minecraft/world/level/levelgen/structure/placement/AbstractSpreadingStructurePlacement$FrequencyReducer");
        t.registerClassRedirect("net/minecraft/world/level/levelgen/structure/placement/StructurePlacement$FrequencyReductionMethod",
                "net/minecraft/world/level/levelgen/structure/placement/AbstractSpreadingStructurePlacement$FrequencyReductionMethod");
        t.registerClassRedirect("net/minecraft/world/level/storage/loot/ValidationContext$MissingReferenceProblem",
                "net/minecraft/world/level/storage/loot/ValidationContext$RecursiveElementReferenceProblem");

        // Loot number providers split into an int-valued and a float-valued family in 26.3-pre-1.
        // Only the three names that exist in exactly one of the two move. ConstantValue,
        // EnvironmentAttributeValue, StorageValue, Sum and UniformGenerator each exist under BOTH
        // ints and floats, so nothing in the old name says which a mod meant. NumberProvider,
        // ConstantValue and UniformGenerator go to a stand-in that converts at each consumer
        // instead (LegacyNumberProviderBridge); the other three are declined. A mod that implements
        // the interface needs a real port either way (verified against the 26.3-pre-2 client).
        String loot = "net/minecraft/world/level/storage/loot/providers/number/";
        t.registerClassRedirect(loot + "BinomialDistributionGenerator",
                loot + "ints/BinomialDistributionGenerator");
        t.registerClassRedirect(loot + "ScoreboardValue", loot + "ints/ScoreboardValue");
        t.registerClassRedirect(loot + "EnchantmentLevelProvider",
                loot + "floats/EnchantmentLevelProvider");
        LegacyNumberProviderBridge.register(t);
        // The loot entry builders were rebuilt in the same release.
        LegacyLootBuilderBridge.register(t);
        // A conditional loot function now holds one optional condition instead of a list.
        LegacyLootConditionListBridge.register(t);
        // LootPoolSingletonContainer is gone; old single entries get it back, rebuilt over the new base.
        LegacyLootSingletonBridge.register(t);
    }

    /**
     * The registry codec factories that moved with their classes. 26.3 declares them to return a plain
     * {@code Codec}, still building the same codec class, so an old call reaches the new factory and casts
     * back; {@code homogeneousList} became {@code holderSet}. Bookshelf builds a codec for every registry
     * this way in one static block, which failed whole on the first missing factory.
     */
    static void registerRegistryCodecFactories(RetromodTransformer t) {
        String codecs = "net/minecraft/core/registries/codec/";
        String key = "Lnet/minecraft/resources/ResourceKey;";
        String codec = "Lcom/mojang/serialization/Codec;";
        t.registerMethodRedirect(codecs + "RegistryFixedCodec", "create", "(" + key + ")L" + codecs + "RegistryFixedCodec;",
                codecs + "RegistryFixedCodec", "create", "(" + key + ")" + codec);
        t.registerMethodRedirect(codecs + "RegistryFileCodec", "create", "(" + key + codec + "Z)L" + codecs + "RegistryFileCodec;",
                codecs + "RegistryFileCodec", "create", "(" + key + codec + "Z)" + codec);
        // The two-argument factory allowed inline values, as the registry codecs' holder(key, codec) does.
        t.registerMethodRedirect(codecs + "RegistryFileCodec", "create", "(" + key + codec + ")L" + codecs + "RegistryFileCodec;",
                codecs + "RegistryCodecs", "holder", "(" + key + codec + ")" + codec);
        for (String args : new String[] {key, key + "Z", key + codec, key + codec + "Z"}) {
            t.registerMethodRedirect(codecs + "RegistryCodecs", "homogeneousList", "(" + args + ")" + codec,
                    codecs + "RegistryCodecs", "holderSet", "(" + args + ")" + codec);
        }
    }

    /**
     * Tool classes 26.3 removed, rebased onto {@code Item}.
     *
     * <p>{@code AxeItem}, {@code ShovelItem} and {@code HoeItem} outlived the rest of the tool
     * hierarchy: they are still present on 26.1 and 26.2 and go at 26.3. That is why they sit here
     * rather than with the bases {@link com.retromod.shim.common.RemovedItemBaseBridge} handles.
     * A rebase does not check whether the host still has the class, so registering these from the
     * 26.1 bridge would take a mod off a class that works on the host it is running on.
     *
     * <p>Their material and mining arguments are components now. {@link LegacyEquipmentBridge} turns
     * them back into the axe, shovel, or hoe component.
     */
    private static void registerRemovedToolBases(RetromodTransformer t) {
        for (String removed : new String[]{"AxeItem", "ShovelItem", "HoeItem"}) {
            t.registerGeneratedLegacyBase(
                    "net/minecraft/world/item/" + removed,
                    "com/retromod/generated/Legacy" + removed,
                    "net/minecraft/world/item/Item",
                    "(Lnet/minecraft/world/item/Item$Properties;)V");
        }
        LegacyEquipmentBridge.register(t);
        // Their stripping, path and tilling tables went with them; old reads and puts reach the block transformers.
        LegacyToolTablesBridge.register(t);
    }

    /**
     * 26.3 renamed every {@code PushReaction} constant. Vanilla's own blocks map one to one (201
     * {@code DESTROY} uses became {@code POPPED}, {@code BLOCK} became {@code IMMOVEABLE}, and the
     * entity default {@code NORMAL} became {@code PUSH_PULL}), so a block mod that sets its piston
     * behavior failed with {@code NoSuchFieldError} on 26.3.
     */
    static void registerPushReactionRenames(RetromodTransformer t) {
        String owner = "net/minecraft/world/level/material/PushReaction";
        String[][] renames = {
            {"NORMAL", "PUSH_PULL"}, {"DESTROY", "POPPED"}, {"BLOCK", "IMMOVEABLE"},
            {"IGNORE", "IGNORE_ENTITY"}, {"PUSH_ONLY", "PUSH"},
        };
        for (String[] rename : renames) {
            t.registerFieldRedirect(owner, rename[0], owner, rename[1]);
        }
    }
}
