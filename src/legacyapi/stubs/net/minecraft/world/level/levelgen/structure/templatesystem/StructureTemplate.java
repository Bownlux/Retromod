// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.world.level.levelgen.structure.templatesystem;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.state.BlockState;

public class StructureTemplate {
    // 26.4 and newer: the shared template a missing id answers with.
    public static final StructureTemplate EMPTY = null;
    public static final class StructureBlockInfo {
        public StructureBlockInfo(BlockPos pos, BlockState state, CompoundTag nbt) { throw new UnsupportedOperationException(); }
        public BlockPos pos() { throw new UnsupportedOperationException(); }
        public BlockState state() { throw new UnsupportedOperationException(); }
        public CompoundTag nbt() { throw new UnsupportedOperationException(); }
    }
    public void fillFromWorld(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos origin, net.minecraft.core.Vec3i size,
            boolean inludeEntities, java.util.List<net.minecraft.world.level.block.Block> ignoreBlocks) { throw new UnsupportedOperationException(); }
}
