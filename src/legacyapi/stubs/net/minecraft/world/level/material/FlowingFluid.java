// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.world.level.material;

public abstract class FlowingFluid extends Fluid {
    // 26.4's form; on 26.3 it returned the source Fluid.
    public FluidState getSource() { throw new UnsupportedOperationException(); }
}
