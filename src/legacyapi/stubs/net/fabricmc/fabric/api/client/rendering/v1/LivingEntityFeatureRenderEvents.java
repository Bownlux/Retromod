// Compile-only stub of a Fabric API 26.1 to 26.4 host type for src/legacyapi; never packaged.
package net.fabricmc.fabric.api.client.rendering.v1;

import net.minecraft.client.renderer.entity.state.AvatarRenderState;

public final class LivingEntityFeatureRenderEvents {
    private LivingEntityFeatureRenderEvents() {}

    @FunctionalInterface
    public interface AllowCapeRender {
        boolean allowCapeRender(AvatarRenderState state);
    }
}
