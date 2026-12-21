// Compile-only stub of a Forge 26.4 host type for src/legacyapi; never packaged.
package net.minecraftforge.common.extensions;

import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.sounds.BlockSoundSet;

public interface IForgeBlockState {
    default Optional<net.minecraft.core.Holder<BlockSoundSet>> getSoundsAsHolder(LevelReader level, BlockPos pos, Entity entity) {
        throw new UnsupportedOperationException();
    }
}
