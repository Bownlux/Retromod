// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.world.level;

public interface LevelReader {
    net.minecraft.world.attribute.EnvironmentAttributeReader environmentAttributes();
    net.minecraft.core.RegistryAccess registryAccess();
    // 26.4's block-level biome reads; the second one is abstract on the host.
    default net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> getBiome(int x, int y, int z) { throw new UnsupportedOperationException(); }
    default net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> getUncachedBiome(int x, int y, int z) { throw new UnsupportedOperationException(); }
}
