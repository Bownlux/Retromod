// Compile-only stub of a NeoForge 26.4 host type for src/legacyapi; never packaged.
// On the host it is a FlowingFluid and so a Fluid. The stub leaves that out, so a subclass can declare 26.4's
// getBucket() beside the 26.3 Fluid stub's.
package net.neoforged.neoforge.fluids;

import java.util.function.Supplier;
import net.minecraft.world.level.material.Fluid;

public class BaseFlowingFluid {
    public BaseFlowingFluid(Fluid.Properties properties, Supplier<?> block) { throw new UnsupportedOperationException(); }
}
