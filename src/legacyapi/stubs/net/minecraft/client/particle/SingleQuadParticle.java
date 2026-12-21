// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.client.particle;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.resources.Identifier;

import java.util.function.Function;

public abstract class SingleQuadParticle {
    private SingleQuadParticle() {}

    public static final class Layer {
        public Layer(boolean translucent, Identifier atlas, Function<OitStage, RenderPipeline> pipelines) {
            throw new UnsupportedOperationException();
        }
    }
}
