// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.world.level.chunk;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

public abstract class ChunkAccess {
    public void markPosForPostProcessing(BlockPos pos) { throw new UnsupportedOperationException(); }
    public abstract BlockState setBlockState(BlockPos pos, BlockState state, int flags);
    // 26.4's block-level biome read.
    public net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> getBiome(int x, int y, int z) { throw new UnsupportedOperationException(); }
    public record PackedTicks(java.util.List<?> blocks, java.util.List<?> fluids) {}
}
