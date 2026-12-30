// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.world.level.material;

public final class FluidState {
    public boolean canBeReplacedWith(net.minecraft.world.level.BlockGetter level, net.minecraft.core.BlockPos pos, FluidState fluid, net.minecraft.core.Direction direction) { throw new UnsupportedOperationException(); }
    // A default method of TypedInstance on the host.
    public boolean is(net.minecraft.tags.TagKey<Fluid> tag) { throw new UnsupportedOperationException(); }
    public Fluid getType() { throw new UnsupportedOperationException(); }
    public net.minecraft.world.level.block.state.BlockState createLegacyBlock() { throw new UnsupportedOperationException(); }
    public boolean isEmpty() { throw new UnsupportedOperationException(); }
    // 26.4's falling flag, which replaced the FALLING property.
    public boolean isFalling() { throw new UnsupportedOperationException(); }
    public boolean isSource() { throw new UnsupportedOperationException(); }
    // Declared on StateHolder on the host.
    public boolean hasProperty(net.minecraft.world.level.block.state.properties.Property<?> property) { throw new UnsupportedOperationException(); }
    // Returns the generic S of StateHolder, erased to Object on the host.
    public <T extends Comparable<T>, V extends T> Object setValue(net.minecraft.world.level.block.state.properties.Property<T> property, V value) { throw new UnsupportedOperationException(); }
}
