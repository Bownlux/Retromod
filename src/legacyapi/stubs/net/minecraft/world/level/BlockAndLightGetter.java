// Compile-only stub of a 26.2 host type for src/legacyapi; never packaged.
package net.minecraft.world.level;

public interface BlockAndLightGetter extends BlockGetter {
    int getRawBrightness(net.minecraft.core.BlockPos pos, int skyDarken);
}
