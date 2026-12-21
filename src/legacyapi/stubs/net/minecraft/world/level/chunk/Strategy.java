// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.world.level.chunk;

public abstract class Strategy<T> {
    // On 26.4 the 4x4x4 form is createForNoiseBiomes and createForBiomes is one entry per block.
    public static <T> Strategy<T> createForNoiseBiomes(net.minecraft.core.IdMap<T> ids) { throw new UnsupportedOperationException(); }
    public static <T> Strategy<T> createForBiomes(net.minecraft.core.IdMap<T> ids) { throw new UnsupportedOperationException(); }
    public net.minecraft.core.IdMap<T> globalMap() { throw new UnsupportedOperationException(); }
}
