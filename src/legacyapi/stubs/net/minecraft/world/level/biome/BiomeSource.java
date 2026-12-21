// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.world.level.biome;

public abstract class BiomeSource {
    // 26.4 shape.
    public void addDebugInfo(java.util.function.BiConsumer<String, String> output, net.minecraft.core.BlockPos pos, Climate.Sampler sampler) { throw new UnsupportedOperationException(); }
    public abstract BiomeResolver createResolver(Climate.Sampler sampler);
}
