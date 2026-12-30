// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.world.level.levelgen.feature.stateproviders;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;

public interface BlockStateProvider {
    static SimpleStateProvider of(net.minecraft.world.level.block.Block block) { throw new UnsupportedOperationException(); }
    com.mojang.serialization.Codec<BlockStateProvider> DIRECT_CODEC = null;
    MapCodec<? extends BlockStateProvider> codec();
    BlockState getState(LevelAccessor level, RandomSource random, BlockPos pos);
}
