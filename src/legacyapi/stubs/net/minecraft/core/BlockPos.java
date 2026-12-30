// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.core;

public class BlockPos extends Vec3i {
    public static final BlockPos ZERO = null;
    public BlockPos offset(int x, int y, int z) { throw new UnsupportedOperationException(); }
    public BlockPos above() { throw new UnsupportedOperationException(); }
    public BlockPos immutable() { throw new UnsupportedOperationException(); }
    public BlockPos relative(Direction direction) { throw new UnsupportedOperationException(); }
    public BlockPos(int x, int y, int z) { throw new UnsupportedOperationException(); }
    public static Iterable<BlockPos> withinBoxByManhattanDistance(BlockPos origin, int reachX, int reachY, int reachZ) { throw new UnsupportedOperationException(); }
}
