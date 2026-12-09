// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.world.level.levelgen.structure;

public abstract class Structure {
    public static final class GenerationContext {
        // 26.4 and newer; 26.3 returns RegistryAccess.
        public net.minecraft.core.HolderGetter.Provider registryAccess() { throw new UnsupportedOperationException(); }
        public net.minecraft.world.level.LevelHeightAccessor heightAccessor() { throw new UnsupportedOperationException(); }
    }
    public static final class GenerationStub {
    }
}
