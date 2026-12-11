// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.world.level.block.state.properties;

public final class EnumProperty<T extends Enum<T>> extends Property<T> {
    private EnumProperty() {}
    @Override public String getName(T value) { throw new UnsupportedOperationException(); }
}
