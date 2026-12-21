// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.client.renderer.pipeline;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.client.renderer.pipeline.variant.BlockRenderPipelineVariant;
import net.minecraft.client.renderer.pipeline.variant.DebugPrimitiveRenderPipelineVariant;
import net.minecraft.client.renderer.pipeline.variant.EntityRenderPipelineVariant;
import net.minecraft.client.renderer.pipeline.variant.ItemRenderPipelineVariant;
import net.minecraft.client.renderer.pipeline.variant.LineRenderPipelineVariant;
import net.minecraft.client.renderer.pipeline.variant.ParticleRenderPipelineVariant;
import net.minecraft.client.renderer.pipeline.variant.TerrainRenderPipelineVariant;
import net.minecraft.client.renderer.pipeline.variant.TextRenderPipelineVariant;

public class RenderPipelines {
    public static final RenderPipeline.Snippet GLOBALS_SNIPPET = null;
    public static final RenderPipeline.Snippet OIT_DEPTH_BOUNDS_SNIPPET = null;
    public static final RenderPipeline.Snippet OIT_TRANSMITTANCE_SNIPPET = null;
    public static final RenderPipeline.Snippet OIT_ACCUMULATE_SNIPPET = null;

    private RenderPipelines() {}

    public static RenderPipeline terrain(TerrainParameters parameters) { throw new UnsupportedOperationException(); }
    public static RenderPipeline block(BlockParameters parameters) { throw new UnsupportedOperationException(); }
    public static RenderPipeline entity(EntityParameters parameters) { throw new UnsupportedOperationException(); }
    public static RenderPipeline entityShadow(OitStage stage) { throw new UnsupportedOperationException(); }
    public static RenderPipeline item(ItemParameters parameters) { throw new UnsupportedOperationException(); }
    public static RenderPipeline beaconBeam(BeaconBeamParameters parameters) { throw new UnsupportedOperationException(); }
    public static RenderPipeline crumbling(OitStage stage) { throw new UnsupportedOperationException(); }
    public static RenderPipeline text(TextParameters parameters) { throw new UnsupportedOperationException(); }
    public static RenderPipeline additiveVisualEffect(AdditiveVisualEffectParameters parameters) { throw new UnsupportedOperationException(); }
    public static RenderPipeline endPortal(EndPortalParameters parameters) { throw new UnsupportedOperationException(); }
    public static RenderPipeline clouds(CloudParameters parameters) { throw new UnsupportedOperationException(); }
    public static RenderPipeline lines(LinesParameters parameters) { throw new UnsupportedOperationException(); }
    public static RenderPipeline debugPrimitive(DebugPrimitiveParameters parameters) { throw new UnsupportedOperationException(); }
    public static RenderPipeline worldBorder(OitStage stage) { throw new UnsupportedOperationException(); }
    public static RenderPipeline particle(ParticleParameters parameters) { throw new UnsupportedOperationException(); }
    public static RenderPipeline sky(SkyParameters parameters) { throw new UnsupportedOperationException(); }

    public static final class TerrainParameters {
        public TerrainParameters(TerrainRenderPipelineVariant variant, boolean improvedFog, boolean cloudsInFog, boolean multiDraw,
                boolean wireframe, OitStage stage, boolean checkWaterMask) { throw new UnsupportedOperationException(); }
    }

    public static final class BlockParameters {
        public BlockParameters(BlockRenderPipelineVariant variant, OitStage stage) { throw new UnsupportedOperationException(); }
    }

    public static final class EntityParameters {
        public EntityParameters(EntityRenderPipelineVariant variant, OitStage stage) { throw new UnsupportedOperationException(); }
    }

    public static final class ItemParameters {
        public ItemParameters(ItemRenderPipelineVariant variant, OitStage stage) { throw new UnsupportedOperationException(); }
    }

    public static final class BeaconBeamParameters {
        public BeaconBeamParameters(boolean translucent, OitStage stage) { throw new UnsupportedOperationException(); }
    }

    public static final class TextParameters {
        public TextParameters(TextRenderPipelineVariant variant, OitStage stage) { throw new UnsupportedOperationException(); }
    }

    public static final class AdditiveVisualEffectParameters {
        public AdditiveVisualEffectParameters(PrimitiveTopology topology, OitStage stage) { throw new UnsupportedOperationException(); }
    }

    public static final class EndPortalParameters {
        public EndPortalParameters(boolean isGateway, boolean isInGui) { throw new UnsupportedOperationException(); }
    }

    public static final class CloudParameters {
        public CloudParameters(boolean hasBackFaceCulling) { throw new UnsupportedOperationException(); }
    }

    public static final class LinesParameters {
        public LinesParameters(LineRenderPipelineVariant variant, OitStage stage) { throw new UnsupportedOperationException(); }
    }

    public static final class DebugPrimitiveParameters {
        public DebugPrimitiveParameters(DebugPrimitiveRenderPipelineVariant variant, OitStage stage) { throw new UnsupportedOperationException(); }
    }

    public static final class ParticleParameters {
        public ParticleParameters(ParticleRenderPipelineVariant variant, OitStage stage) { throw new UnsupportedOperationException(); }
    }

    public static final class SkyParameters {
        public SkyParameters(SkyRenderer.SkyElement element) { throw new UnsupportedOperationException(); }
    }
}
