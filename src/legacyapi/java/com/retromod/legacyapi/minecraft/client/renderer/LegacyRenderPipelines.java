/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.retromod.legacyapi.minecraft.client.renderer.oit.LegacyOitPipelineSet;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.pipeline.variant.BlockRenderPipelineVariant;
import net.minecraft.client.renderer.pipeline.variant.DebugPrimitiveRenderPipelineVariant;
import net.minecraft.client.renderer.pipeline.variant.EntityRenderPipelineVariant;
import net.minecraft.client.renderer.pipeline.variant.ItemRenderPipelineVariant;
import net.minecraft.client.renderer.pipeline.variant.LineRenderPipelineVariant;
import net.minecraft.client.renderer.pipeline.variant.ParticleRenderPipelineVariant;
import net.minecraft.client.renderer.pipeline.variant.TerrainRenderPipelineVariant;
import net.minecraft.client.renderer.pipeline.variant.TextRenderPipelineVariant;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.function.Function;

/** 26.3's RenderPipelines statics on 26.4, which builds most pipelines on request from a variant and a transparency stage. */
public final class LegacyRenderPipelines {

    // 26.4's color target states leave the format to the pass layout; the format a 26.3 call gave is kept for reads.
    private static final FormatsByInstance TARGET_FORMATS = new FormatsByInstance();
    // 26.3 numbered pipelines in creation order to sort draws; 26.4 dropped it, so each gets a number on first read.
    private static final Map<RenderPipeline, Integer> SORT_KEYS = Collections.synchronizedMap(new WeakHashMap<>());
    private static Field renderTypePipeline;

    private LegacyRenderPipelines() {}

    /** 26.3 listed pipelines to compile at startup; 26.4 compiles each one the first time a pass uses it. */
    public static RenderPipeline register(RenderPipeline pipeline) {
        return pipeline;
    }

    public static RenderPipeline registerOptional(RenderPipeline pipeline) {
        return pipeline;
    }

    public static LegacyOitPipelineSet register(LegacyOitPipelineSet set) {
        return set;
    }

    /** 26.3's {@code new ColorTargetState(blend, format, writeMask)}. */
    public static ColorTargetState colorTargetState(Optional<BlendFunction> blend, GpuFormat format, int writeMask) {
        ColorTargetState state = new ColorTargetState(blend, writeMask);
        TARGET_FORMATS.put(state, format);
        return state;
    }

    /** The format a 26.3 call gave the state, else the main target's color format. */
    public static GpuFormat format(ColorTargetState state) {
        GpuFormat format = TARGET_FORMATS.get(state);
        return format != null ? format : GpuFormat.RGBA8_UNORM;
    }

    /** 26.3's {@code pipeline.toBuilder()}: a builder holding every setting of the pipeline, under its location. */
    public static RenderPipeline.Builder toBuilder(RenderPipeline pipeline) {
        List<ColorTargetState> targets = pipeline.getColorTargetStates();
        List<VertexFormat> formats = pipeline.getVertexFormatBindings();
        RenderPipeline.Snippet settings = new RenderPipeline.Snippet(pipeline.getShaders(), Optional.of(pipeline.getShaderDefines()),
                Optional.of(pipeline.getBindGroupLayouts()), targets.toArray(new ColorTargetState[0]), targets.size(),
                Optional.ofNullable(pipeline.getDepthStencilState()), Optional.of(pipeline.getPolygonMode()),
                Optional.of(pipeline.isCull()), formats.toArray(new VertexFormat[0]), Optional.of(pipeline.getPrimitiveTopology()),
                pipeline.pushConstantSize());
        return RenderPipeline.builder(settings).withLocation(pipeline.getLocation());
    }

    public static int getSortKey(RenderPipeline pipeline) {
        synchronized (SORT_KEYS) {
            return SORT_KEYS.computeIfAbsent(pipeline, unused -> SORT_KEYS.size());
        }
    }

    /** 26.3's {@code RenderType.pipeline()}: the pipeline the type draws with outside transparency passes. */
    public static RenderPipeline pipeline(RenderType type) {
        try {
            Field field = renderTypePipeline;
            if (field == null) renderTypePipeline = field = accessible(RenderType.class, "nonOitPipeline");
            return (RenderPipeline) field.get(type);
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException("Retromod could not read the pipeline of render type " + type, e);
        }
    }

    /** 26.3's {@code RenderSetup.pipeline} field. */
    public static RenderPipeline pipeline(RenderSetup setup) {
        return provider(setup).apply(null);
    }

    /** 26.3's {@code builder.setOitPipelines(set)}: transparency stages draw with the set, every other draw as before. */
    public static RenderSetup.RenderSetupBuilder setOitPipelines(RenderSetup.RenderSetupBuilder builder, LegacyOitPipelineSet set) {
        Function<OitStage, RenderPipeline> plain = provider(builder);
        Function<OitStage, RenderPipeline> staged = stage -> stage == null ? plain.apply(null) : set.getPipeline(stage);
        try {
            accessible(RenderSetup.RenderSetupBuilder.class, "pipelineProvider").set(builder, staged);
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException("Retromod could not give render setup " + builder + " its transparency pipelines", e);
        }
        return builder;
    }

    /** 26.3's {@code new SingleQuadParticle.Layer(translucent, atlas, pipeline, set)}: transparency stages draw with the set. */
    public static SingleQuadParticle.Layer particleLayer(boolean translucent, Identifier atlas, RenderPipeline pipeline,
            LegacyOitPipelineSet set) {
        return new SingleQuadParticle.Layer(translucent, atlas, stage -> stage == null || set == null ? pipeline : set.getPipeline(stage));
    }

    // RenderSetup and its builder keep the pipeline for each transparency stage, and null for plain draws, in this field.
    @SuppressWarnings("unchecked")
    private static Function<OitStage, RenderPipeline> provider(Object setupOrBuilder) {
        try {
            return (Function<OitStage, RenderPipeline>) accessible(setupOrBuilder.getClass(), "pipelineProvider").get(setupOrBuilder);
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException("Retromod could not read the pipelines of render setup " + setupOrBuilder, e);
        }
    }

    private static Field accessible(Class<?> owner, String name) throws NoSuchFieldException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    /** Formats by color target instance, held weakly, because 26.4's states are records equal by blend and mask alone. */
    private static final class FormatsByInstance {
        private final Map<Key, GpuFormat> formats = new HashMap<>();
        private final ReferenceQueue<ColorTargetState> cleared = new ReferenceQueue<>();

        synchronized void put(ColorTargetState state, GpuFormat format) {
            expunge();
            formats.put(new Key(state, cleared), format);
        }

        synchronized GpuFormat get(ColorTargetState state) {
            expunge();
            return formats.get(new Key(state, null));
        }

        // A collected state's entry drops out of the map.
        private void expunge() {
            for (Object key; (key = cleared.poll()) != null; ) formats.remove(key);
        }

        private static final class Key extends WeakReference<ColorTargetState> {
            private final int hash;

            Key(ColorTargetState state, ReferenceQueue<ColorTargetState> queue) {
                super(state, queue);
                hash = System.identityHashCode(state);
            }

            @Override
            public boolean equals(Object other) {
                if (other == this) return true;
                ColorTargetState state = get();
                return other instanceof Key key && state != null && state == key.get();
            }

            @Override
            public int hashCode() {
                return hash;
            }
        }
    }

    // GUI pipelines that 26.4 keeps on GuiPipeline.
    public static RenderPipeline vignette() { return GuiPipeline.VIGNETTE.pipeline(); }
    public static RenderPipeline crosshair() { return GuiPipeline.CROSSHAIR.pipeline(); }
    public static RenderPipeline mojangLogo() { return GuiPipeline.MOJANG_LOGO.pipeline(); }

    // Entity pipelines, each 26.3 constant the variant of the same name.
    public static RenderPipeline entitySolid() { return entity(EntityRenderPipelineVariant.SOLID, null); }
    public static RenderPipeline entityCutout() { return entity(EntityRenderPipelineVariant.CUTOUT, null); }
    public static RenderPipeline entityCutoutCull() { return entity(EntityRenderPipelineVariant.CUTOUT_CULL, null); }
    public static RenderPipeline entityCutoutDissolve() { return entity(EntityRenderPipelineVariant.CUTOUT_DISSOLVE, null); }
    public static RenderPipeline armorCutoutNoCull() { return entity(EntityRenderPipelineVariant.ARMOR_CUTOUT_NO_CULL, null); }
    public static RenderPipeline armorDecalCutoutNoCull() { return entity(EntityRenderPipelineVariant.ARMOR_DECAL_CUTOUT_NO_CULL, null); }
    public static RenderPipeline wolfArmorCracks() { return entity(EntityRenderPipelineVariant.WOLF_ARMOR_CRACKS, null); }
    public static RenderPipeline endCrystalBeam() { return entity(EntityRenderPipelineVariant.END_CRYSTAL_BEAM, null); }
    public static RenderPipeline bannerPattern() { return entity(EntityRenderPipelineVariant.BANNER_PATTERN, null); }
    public static RenderPipeline entityTranslucent() { return entity(EntityRenderPipelineVariant.TRANSLUCENT, null); }
    public static RenderPipeline entityTranslucentCull() { return entity(EntityRenderPipelineVariant.TRANSLUCENT_CULL, null); }
    public static RenderPipeline entityTranslucentEmissive() { return entity(EntityRenderPipelineVariant.TRANSLUCENT_EMISSIVE, null); }
    public static RenderPipeline breezeWind() { return entity(EntityRenderPipelineVariant.BREEZE_WIND, null); }
    public static RenderPipeline eyes() { return entity(EntityRenderPipelineVariant.EYES, null); }
    public static RenderPipeline energySwirl() { return entity(EntityRenderPipelineVariant.ENERGY_SWIRL, null); }
    public static RenderPipeline entityShadow() { return RenderPipelines.entityShadow(null); }

    // Terrain, block and item pipelines, with 26.4's optional fog and draw features off as 26.3's had them.
    public static RenderPipeline solidTerrain() { return terrain(TerrainRenderPipelineVariant.SOLID); }
    public static RenderPipeline cutoutTerrain() { return terrain(TerrainRenderPipelineVariant.CUTOUT); }
    public static RenderPipeline translucentTerrain() { return terrain(TerrainRenderPipelineVariant.TRANSLUCENT); }
    public static RenderPipeline solidBlock() { return RenderPipelines.block(new RenderPipelines.BlockParameters(BlockRenderPipelineVariant.SOLID, null)); }
    public static RenderPipeline cutoutBlock() { return RenderPipelines.block(new RenderPipelines.BlockParameters(BlockRenderPipelineVariant.CUTOUT, null)); }
    public static RenderPipeline translucentBlock() {
        return RenderPipelines.block(new RenderPipelines.BlockParameters(BlockRenderPipelineVariant.TRANSLUCENT, null));
    }
    public static RenderPipeline itemCutout() { return RenderPipelines.item(new RenderPipelines.ItemParameters(ItemRenderPipelineVariant.CUTOUT, null)); }
    public static RenderPipeline itemTranslucent() {
        return RenderPipelines.item(new RenderPipelines.ItemParameters(ItemRenderPipelineVariant.TRANSLUCENT, null));
    }

    // Text, lines, particles and debug primitives.
    public static RenderPipeline text() { return text(TextRenderPipelineVariant.WORLD, null); }
    public static RenderPipeline textGrayscale() { return text(TextRenderPipelineVariant.WORLD_GRAYSCALE, null); }
    public static RenderPipeline textPolygonOffset() { return text(TextRenderPipelineVariant.WORLD_POLYGON_OFFSET, null); }
    public static RenderPipeline textGrayscalePolygonOffset() { return text(TextRenderPipelineVariant.WORLD_GRAYSCALE_POLYGON_OFFSET, null); }
    public static RenderPipeline textSeeThrough() { return text(TextRenderPipelineVariant.WORLD_SEE_THROUGH, null); }
    public static RenderPipeline textGrayscaleSeeThrough() { return text(TextRenderPipelineVariant.WORLD_GRAYSCALE_SEE_THROUGH, null); }
    public static RenderPipeline lines() { return lines(LineRenderPipelineVariant.SOLID, null); }
    public static RenderPipeline linesTranslucent() { return lines(LineRenderPipelineVariant.TRANSLUCENT, null); }
    public static RenderPipeline linesTranslucentNoDepthWrite() { return lines(LineRenderPipelineVariant.TRANSLUCENT_NO_DEPTH_WRITE, null); }
    public static RenderPipeline linesDepthBias() { return lines(LineRenderPipelineVariant.SOLID_WITH_DEPTH_BIAS, null); }
    public static RenderPipeline opaqueParticle() { return particle(ParticleRenderPipelineVariant.OPAQUE, null); }
    public static RenderPipeline translucentParticle() { return particle(ParticleRenderPipelineVariant.TRANSLUCENT, null); }
    public static RenderPipeline weather() { return particle(ParticleRenderPipelineVariant.WEATHER, null); }
    public static RenderPipeline debugQuads() { return debug(DebugPrimitiveRenderPipelineVariant.QUADS, null); }
    public static RenderPipeline debugFilledBox() { return debug(DebugPrimitiveRenderPipelineVariant.QUADS, null); }
    public static RenderPipeline debugTriangleFan() { return debug(DebugPrimitiveRenderPipelineVariant.TRIANGLE_FAN, null); }
    public static RenderPipeline debugPoints() { return debug(DebugPrimitiveRenderPipelineVariant.POINTS, null); }

    // Sky, clouds and world effects.
    public static RenderPipeline endSky() { return sky(SkyRenderer.SkyElement.END_SKY); }
    public static RenderPipeline stars() { return sky(SkyRenderer.SkyElement.STARS); }
    public static RenderPipeline celestial() { return sky(SkyRenderer.SkyElement.CELESTIAL); }
    public static RenderPipeline sunriseSunset() { return sky(SkyRenderer.SkyElement.SUNRISE_SUNSET); }
    public static RenderPipeline clouds() { return RenderPipelines.clouds(new RenderPipelines.CloudParameters(true)); }
    public static RenderPipeline flatClouds() { return RenderPipelines.clouds(new RenderPipelines.CloudParameters(false)); }
    public static RenderPipeline lightning() { return additive(PrimitiveTopology.QUADS, null); }
    public static RenderPipeline dragonRays() { return additive(PrimitiveTopology.TRIANGLES, null); }
    public static RenderPipeline crumbling() { return RenderPipelines.crumbling(null); }
    public static RenderPipeline worldBorder() { return RenderPipelines.worldBorder(null); }
    public static RenderPipeline beaconBeamOpaque() { return RenderPipelines.beaconBeam(new RenderPipelines.BeaconBeamParameters(false, null)); }
    public static RenderPipeline beaconBeamTranslucent() { return RenderPipelines.beaconBeam(new RenderPipelines.BeaconBeamParameters(true, null)); }
    public static RenderPipeline endPortal() { return RenderPipelines.endPortal(new RenderPipelines.EndPortalParameters(false, false)); }
    public static RenderPipeline endGateway() { return RenderPipelines.endPortal(new RenderPipelines.EndPortalParameters(true, false)); }

    // 26.3's transparency sets: each stage is the same variant built for that stage.
    public static LegacyOitPipelineSet oitEntity() { return LegacyOitPipelineSet.of(stage -> entity(EntityRenderPipelineVariant.TRANSLUCENT, stage)); }
    public static LegacyOitPipelineSet oitEntityCull() {
        return LegacyOitPipelineSet.of(stage -> entity(EntityRenderPipelineVariant.TRANSLUCENT_CULL, stage));
    }
    public static LegacyOitPipelineSet oitEntityEmissive() {
        return LegacyOitPipelineSet.of(stage -> entity(EntityRenderPipelineVariant.TRANSLUCENT_EMISSIVE, stage));
    }
    public static LegacyOitPipelineSet oitEyes() { return LegacyOitPipelineSet.of(stage -> entity(EntityRenderPipelineVariant.EYES, stage)); }
    public static LegacyOitPipelineSet oitParticle() { return LegacyOitPipelineSet.of(stage -> particle(ParticleRenderPipelineVariant.TRANSLUCENT, stage)); }
    public static LegacyOitPipelineSet oitWeather() { return LegacyOitPipelineSet.of(stage -> particle(ParticleRenderPipelineVariant.WEATHER, stage)); }
    public static LegacyOitPipelineSet oitText() { return LegacyOitPipelineSet.of(stage -> text(TextRenderPipelineVariant.WORLD, stage)); }
    public static LegacyOitPipelineSet oitTextPolygonOffset() {
        return LegacyOitPipelineSet.of(stage -> text(TextRenderPipelineVariant.WORLD_POLYGON_OFFSET, stage));
    }
    public static LegacyOitPipelineSet oitLinesTranslucent() {
        return LegacyOitPipelineSet.of(stage -> lines(LineRenderPipelineVariant.TRANSLUCENT, stage));
    }
    public static LegacyOitPipelineSet oitLightning() { return LegacyOitPipelineSet.of(stage -> additive(PrimitiveTopology.QUADS, stage)); }
    public static LegacyOitPipelineSet oitDebugQuads() { return LegacyOitPipelineSet.of(stage -> debug(DebugPrimitiveRenderPipelineVariant.QUADS, stage)); }
    public static LegacyOitPipelineSet oitBeaconBeam() {
        return LegacyOitPipelineSet.of(stage -> RenderPipelines.beaconBeam(new RenderPipelines.BeaconBeamParameters(true, stage)));
    }
    public static LegacyOitPipelineSet oitItem() {
        return LegacyOitPipelineSet.of(stage -> RenderPipelines.item(new RenderPipelines.ItemParameters(ItemRenderPipelineVariant.TRANSLUCENT, stage)));
    }
    public static LegacyOitPipelineSet oitTranslucentBlock() {
        return LegacyOitPipelineSet.of(stage -> RenderPipelines.block(new RenderPipelines.BlockParameters(BlockRenderPipelineVariant.TRANSLUCENT, stage)));
    }
    public static LegacyOitPipelineSet oitDebugPoints() { return LegacyOitPipelineSet.of(stage -> debug(DebugPrimitiveRenderPipelineVariant.POINTS, stage)); }
    public static LegacyOitPipelineSet oitDebugTriangleFan() {
        return LegacyOitPipelineSet.of(stage -> debug(DebugPrimitiveRenderPipelineVariant.TRIANGLE_FAN, stage));
    }
    public static LegacyOitPipelineSet oitTextGrayscale() { return LegacyOitPipelineSet.of(stage -> text(TextRenderPipelineVariant.WORLD_GRAYSCALE, stage)); }
    public static LegacyOitPipelineSet oitTextGrayscalePolygonOffset() {
        return LegacyOitPipelineSet.of(stage -> text(TextRenderPipelineVariant.WORLD_GRAYSCALE_POLYGON_OFFSET, stage));
    }
    public static LegacyOitPipelineSet oitBreezeWind() { return LegacyOitPipelineSet.of(stage -> entity(EntityRenderPipelineVariant.BREEZE_WIND, stage)); }
    public static LegacyOitPipelineSet oitEnergySwirl() { return LegacyOitPipelineSet.of(stage -> entity(EntityRenderPipelineVariant.ENERGY_SWIRL, stage)); }
    public static LegacyOitPipelineSet oitEntityShadow() { return LegacyOitPipelineSet.of(RenderPipelines::entityShadow); }
    public static LegacyOitPipelineSet oitCrumbling() { return LegacyOitPipelineSet.of(RenderPipelines::crumbling); }
    public static LegacyOitPipelineSet oitWorldBorder() { return LegacyOitPipelineSet.of(RenderPipelines::worldBorder); }
    public static LegacyOitPipelineSet oitDragonRays() { return LegacyOitPipelineSet.of(stage -> additive(PrimitiveTopology.TRIANGLES, stage)); }

    private static RenderPipeline entity(EntityRenderPipelineVariant variant, OitStage stage) {
        return RenderPipelines.entity(new RenderPipelines.EntityParameters(variant, stage));
    }

    private static RenderPipeline terrain(TerrainRenderPipelineVariant variant) {
        return RenderPipelines.terrain(new RenderPipelines.TerrainParameters(variant, false, false, false, false, null, false));
    }

    private static RenderPipeline text(TextRenderPipelineVariant variant, OitStage stage) {
        return RenderPipelines.text(new RenderPipelines.TextParameters(variant, stage));
    }

    private static RenderPipeline lines(LineRenderPipelineVariant variant, OitStage stage) {
        return RenderPipelines.lines(new RenderPipelines.LinesParameters(variant, stage));
    }

    private static RenderPipeline particle(ParticleRenderPipelineVariant variant, OitStage stage) {
        return RenderPipelines.particle(new RenderPipelines.ParticleParameters(variant, stage));
    }

    private static RenderPipeline debug(DebugPrimitiveRenderPipelineVariant variant, OitStage stage) {
        return RenderPipelines.debugPrimitive(new RenderPipelines.DebugPrimitiveParameters(variant, stage));
    }

    private static RenderPipeline additive(PrimitiveTopology topology, OitStage stage) {
        return RenderPipelines.additiveVisualEffect(new RenderPipelines.AdditiveVisualEffectParameters(topology, stage));
    }

    private static RenderPipeline sky(SkyRenderer.SkyElement element) {
        return RenderPipelines.sky(new RenderPipelines.SkyParameters(element));
    }
}
