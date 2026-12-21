// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.world.level.material;

public abstract class FlowingFluid extends Fluid {
    public static final net.minecraft.world.level.block.state.properties.IntegerProperty LEVEL = null;

    // 26.4's constructor; 26.3's took nothing.
    protected FlowingFluid(Fluid.Properties properties) { super(properties); }

    // 26.4's form; on 26.3 it returned the source Fluid.
    public FluidState getSource() { throw new UnsupportedOperationException(); }
}
