// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.world.level.chunk;

public record PalettedContainerFactory(Object blockStatesStrategy) {
    public static PalettedContainerFactory create(net.minecraft.core.RegistryAccess registries) { throw new UnsupportedOperationException(); }
    // Record accessors both 26.3 and 26.4 have; 26.4 gave the biome ones to its per-block storage.
    public net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> defaultBiome() { throw new UnsupportedOperationException(); }
    public Strategy<net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome>> biomeStrategy() { throw new UnsupportedOperationException(); }
    public com.mojang.serialization.Codec<PalettedContainerRO<net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome>>> biomeContainerCodec() { throw new UnsupportedOperationException(); }
    // 26.4 only: the 4x4x4 form 26.3 called biomeContainerCodec.
    public com.mojang.serialization.Codec<PalettedContainerRO<net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome>>> noiseBiomeContainerCodec() { throw new UnsupportedOperationException(); }
}
