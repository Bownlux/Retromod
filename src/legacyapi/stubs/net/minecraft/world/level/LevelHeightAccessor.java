// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.world.level;

public interface LevelHeightAccessor {
    default int getMinY() { throw new UnsupportedOperationException(); }
}
