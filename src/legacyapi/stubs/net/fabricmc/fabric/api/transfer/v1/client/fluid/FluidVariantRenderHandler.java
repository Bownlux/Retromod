// Compile-only stub of a Fabric API 26.1 to 26.4 host type for src/legacyapi; never packaged.
package net.fabricmc.fabric.api.transfer.v1.client.fluid;

import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;

public interface FluidVariantRenderHandler {
    default int getColor(FluidVariant variant, BlockAndTintGetter level, BlockPos pos) { throw new UnsupportedOperationException(); }
}
