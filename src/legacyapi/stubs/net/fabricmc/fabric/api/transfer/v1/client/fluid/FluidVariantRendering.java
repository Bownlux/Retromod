// Compile-only stub of a Fabric API 26.1 to 26.4 host type for src/legacyapi; never packaged.
package net.fabricmc.fabric.api.transfer.v1.client.fluid;

import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.minecraft.world.level.material.Fluid;

public final class FluidVariantRendering {
    private FluidVariantRendering() {}

    public static FluidVariantRenderHandler getHandlerOrDefault(Fluid fluid) { throw new UnsupportedOperationException(); }
    public static int getColor(FluidVariant variant) { throw new UnsupportedOperationException(); }
}
