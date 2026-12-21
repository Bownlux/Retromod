// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.world.level.biome;

import net.minecraft.core.Holder;

public interface NoiseBiomeResolver {
    Holder<Biome> getNoiseBiome(int x, int y, int z);
}
