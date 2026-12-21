// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.world.level.chunk;

public class PalettedContainer<T> implements PalettedContainerRO<T> {
    public PalettedContainer(T defaultValue, Strategy<T> strategy) { throw new UnsupportedOperationException(); }
    public static <T> com.mojang.serialization.Codec<PalettedContainer<T>> codecRW(com.mojang.serialization.Codec<T> values, Strategy<T> strategy, T defaultValue) { throw new UnsupportedOperationException(); }
    public static <T> com.mojang.serialization.Codec<PalettedContainerRO<T>> codecRO(com.mojang.serialization.Codec<T> values, Strategy<T> strategy, T defaultValue) { throw new UnsupportedOperationException(); }
    public void acquire() { throw new UnsupportedOperationException(); }
    public void release() { throw new UnsupportedOperationException(); }
    public T get(int x, int y, int z) { throw new UnsupportedOperationException(); }
    // 26.4 fills a box, both corners included.
    public void fillUnchecked(int x0, int y0, int z0, int x1, int y1, int z1, T value) { throw new UnsupportedOperationException(); }
}
