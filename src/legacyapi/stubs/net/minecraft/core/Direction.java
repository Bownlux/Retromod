// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.core;

public enum Direction {
    DOWN, UP, NORTH, SOUTH, WEST, EAST;

    public enum Axis { X, Y, Z }
    public int getStepX() { throw new UnsupportedOperationException(); }
    public int getStepY() { throw new UnsupportedOperationException(); }
    public int getStepZ() { throw new UnsupportedOperationException(); }
    public static Direction getApproximateNearest(float x, float y, float z) { throw new UnsupportedOperationException(); }
}
