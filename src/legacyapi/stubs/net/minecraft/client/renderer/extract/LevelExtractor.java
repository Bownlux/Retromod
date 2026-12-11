// Compile-only stub of a 26.2 host type for src/legacyapi; never packaged.
package net.minecraft.client.renderer.extract;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

public class LevelExtractor {
    private LevelExtractor() {}
    public void allChanged() { throw new UnsupportedOperationException(); }
    public void blockChanged(BlockPos pos, int flags) { throw new UnsupportedOperationException(); }
    public void setBlocksDirty(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) { throw new UnsupportedOperationException(); }
    public void setBlockDirty(BlockPos pos, BlockState oldState, BlockState newState) { throw new UnsupportedOperationException(); }
    public void setSectionDirtyWithNeighbors(int x, int y, int z) { throw new UnsupportedOperationException(); }
    public void setSectionRangeDirty(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) { throw new UnsupportedOperationException(); }
    public void setSectionDirty(int x, int y, int z) { throw new UnsupportedOperationException(); }
    // 26.4.
    public void sectionStatistics(
            java.util.function.BiConsumer<String, java.util.function.Consumer<net.minecraft.client.gui.components.debug.DebugFact>> facts) {
        throw new UnsupportedOperationException();
    }
}
