// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.world.level.block;

// A record on the host, with one value per dye color.
public final class ColorCollection<T> {
    public T white() { throw new UnsupportedOperationException(); }
    // 26.4 and newer.
    public T pick(net.minecraft.world.item.DyeColor color) { throw new UnsupportedOperationException(); }
    public static final ColorCollection<net.minecraft.world.item.DyeColor> VALUES = null;
    public <U> ColorCollection<U> map(java.util.function.Function<T, U> mapper) { throw new UnsupportedOperationException(); }
}
