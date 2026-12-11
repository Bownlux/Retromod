// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.world.level.material;

public final class FluidState {
    // A default method of TypedInstance on the host.
    public boolean is(net.minecraft.tags.TagKey<Fluid> tag) { throw new UnsupportedOperationException(); }
    public Fluid getType() { throw new UnsupportedOperationException(); }
    public net.minecraft.world.level.block.state.BlockState createLegacyBlock() { throw new UnsupportedOperationException(); }
    public boolean isEmpty() { throw new UnsupportedOperationException(); }
    // 26.4's falling flag, which replaced the FALLING property.
    public boolean isFalling() { throw new UnsupportedOperationException(); }
}
