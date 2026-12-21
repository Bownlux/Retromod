// Compile-only stub of a Forge 26.4 host type for src/legacyapi; never packaged.
package net.minecraftforge.common.extensions;

import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.sounds.BlockSoundSet;
import net.minecraft.world.level.block.state.BlockState;

public interface IForgeBlock {
    default Optional<net.minecraft.core.Holder<BlockSoundSet>> getSoundsAsHolder(BlockState state, LevelReader level, BlockPos pos,
            Entity entity) { throw new UnsupportedOperationException(); }
}
